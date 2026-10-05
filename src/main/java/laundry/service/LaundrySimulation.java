package laundry.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import laundry.concurrency.BreakdownTask;
import laundry.concurrency.CustomerTask;
import laundry.concurrency.MachinePool;
import laundry.concurrency.OwnerTask;
import laundry.config.SimulationConfig;
import laundry.model.Customer;
import laundry.model.CustomerSnapshot;
import laundry.model.EventType;
import laundry.model.JourneyStep;
import laundry.model.MachineSnapshot;
import laundry.model.MachineType;
import laundry.model.OwnerStatus;
import laundry.model.StatisticsSnapshot;

/**
 * One run of the laundry. It is single-use: after it completes or is stopped, the UI creates a
 * new instance for the next run, so no state carries over between runs.
 *
 * <p>Threads per run (all named, so they are easy to find in logs and thread dumps):
 * <ul>
 *   <li>{@code Arrival-Generator}: creates the customers at random 0–3 s intervals;</li>
 *   <li>{@code Customer-NN-Thread}: one per customer (50);</li>
 *   <li>{@code Owner-Thread}: congested scenario only;</li>
 *   <li>{@code Machine-Reset-Timer}: brings failed machines back after their reset time;</li>
 *   <li>{@code Simulation-Monitor}: waits for all customers to finish, then wraps up.</li>
 * </ul>
 */
public final class LaundrySimulation {

    public enum Phase { READY, RUNNING, COMPLETED, STOPPED }

    private static final Logger LOGGER = Logger.getLogger(LaundrySimulation.class.getName());
    private static final String SYSTEM = "System";
    private static final long THREAD_JOIN_TIMEOUT_MS = 3_000;

    private final SimulationConfig config;
    private final EventLog log = new EventLog();
    private final StatisticsService stats = new StatisticsService();
    private final ScheduledThreadPoolExecutor resetTimer;
    private final MachinePool washers;
    private final MachinePool dryers;
    private final MachinePool payments;
    private final OwnerTask owner;   // null unless the congested scenario is running
    private final BreakdownTask breakdowns;   // null unless the breakdown scenario is running

    // The UI thread reads these lists while the arrival thread appends to them.
    private final List<Customer> customers = new CopyOnWriteArrayList<>();
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final List<Consumer<Phase>> finishListeners = new CopyOnWriteArrayList<>();

    private final CountDownLatch customersFinished;
    // compareAndSet on the phase decides who wins when Start, Stop and completion race.
    private final AtomicReference<Phase> phase = new AtomicReference<>(Phase.READY);
    private volatile Thread arrivalThread;
    private volatile long startNanos;
    private volatile long endNanos;

    public LaundrySimulation(SimulationConfig config) {
        this.config = config;
        this.customersFinished = new CountDownLatch(config.customerCount());
        this.resetTimer = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "Machine-Reset-Timer");
            thread.setDaemon(true);   // only runs short delayed resets; never keep the JVM alive
            return thread;
        });
        // Pending resets still run after shutdown(), so every failed machine ends AVAILABLE.
        resetTimer.setExecuteExistingDelayedTasksAfterShutdownPolicy(true);

        washers = new MachinePool(MachineType.WASHER, names("Washer", config.washerCount()), resetTimer);
        dryers = new MachinePool(MachineType.DRYER, names("Dryer", config.dryerCount()), resetTimer);
        List<String> paymentPoints = names("Kiosk", config.kioskCount());
        if (config.kiosksOutOfService()) {
            paymentPoints.add(SimulationConfig.OWNER_COUNTER);
        }
        payments = new MachinePool(MachineType.PAYMENT, paymentPoints, resetTimer);
        for (MachinePool pool : List.of(washers, dryers, payments)) {
            pool.setResetListener(name -> log.publish(SYSTEM, EventType.MACHINE_RESET, name,
                    name + " has reset and is available again"));
            pool.setBreakdownListener((name, lastCustomer) -> log.publish("Maintenance", EventType.BREAKDOWN, name,
                    name + " broke down" + (lastCustomer == null ? "" : " after " + lastCustomer + "'s cycle")
                            + " and is out of order for the rest of the day"));
        }
        breakdowns = config.machinesBreakDown()
                ? new BreakdownTask(config, log, BreakdownTask.randomPlans(config, washers,
                        names("Washer", config.washerCount()), payments, names("Kiosk", config.kioskCount())))
                : null;

        if (config.kiosksOutOfService()) {
            for (String kiosk : names("Kiosk", config.kioskCount())) {
                payments.takeOutOfService(kiosk);
            }
            payments.takeOutOfService(SimulationConfig.OWNER_COUNTER);   // until the owner arrives
            owner = new OwnerTask(config, payments, log);
            payments.setQueueObserver(owner::onPaymentQueueChanged);
        } else {
            owner = null;
        }
    }

    /** Starts the run. Throws if this instance has already been started (prevents duplicate runs). */
    public void start() {
        if (!phase.compareAndSet(Phase.READY, Phase.RUNNING)) {
            throw new IllegalStateException("Simulation already started (phase " + phase.get() + ")");
        }
        startNanos = System.nanoTime();
        log.markStart(startNanos);
        log.publish(SYSTEM, EventType.SYSTEM, null, String.format(
                "Simulation started: %s, %d customers, %d washers, %d dryers, %d kiosks",
                config.scenario().label(), config.customerCount(), config.washerCount(),
                config.dryerCount(), config.kioskCount()));
        if (config.kiosksOutOfService()) {
            log.publish(SYSTEM, EventType.FAILURE, null,
                    "Both payment kiosks are out of service for the day, payments cannot be taken");
        }
        arrivalThread = startThread("Arrival-Generator", this::generateArrivals);
        if (owner != null) {
            startThread("Owner-Thread", owner);
        }
        if (breakdowns != null) {
            log.publish(SYSTEM, EventType.SYSTEM, null, "Breakdown day: " + breakdowns.plans().size()
                    + " machines will break down for good at random times");
            startThread("Breakdown-Planner", breakdowns);
        }
        startThread("Simulation-Monitor", this::awaitCompletion);
    }

    private void generateArrivals() {
        try {
            for (int number = 1; number <= config.customerCount(); number++) {
                long gapMs = ThreadLocalRandom.current().nextLong(0, config.maxArrivalGapMs() + 1);
                TimeUnit.MILLISECONDS.sleep(config.realMillis(gapMs));
                Customer customer = new Customer(number);
                customers.add(customer);
                stats.recordArrival();
                startThread(customer.threadName(), new CustomerTask(customer, config, washers, dryers, payments,
                        stats, log, customersFinished));
            }
            log.publish(SYSTEM, EventType.SYSTEM, null, "All " + config.customerCount() + " customers have arrived");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // stop requested: create no more customers
        }
    }

    private void awaitCompletion() {
        try {
            customersFinished.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // stop() has taken over the shutdown
            return;
        }
        long lastCustomerDone = System.nanoTime();
        stopThread("Breakdown-Planner");   // breakdowns planned after the last customer left no longer matter
        resetTimer.shutdown();
        // A machine that failed just before the end is still resetting; wait for the longest reset
        // (scaled to real time) so the run never ends with a machine left FAILED.
        long longestResetMs = config.realMillis(Math.max(config.washerResetMs(), config.kioskResetMs()));
        try {
            if (!resetTimer.awaitTermination(longestResetMs + THREAD_JOIN_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                LOGGER.warning("Machine resets still pending at the end of the run");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        if (!phase.compareAndSet(Phase.RUNNING, Phase.COMPLETED)) {
            return;   // a stop request won the race
        }
        endNanos = lastCustomerDone;
        StatisticsService.ServedTotals totals = stats.servedTotals();
        log.publish(SYSTEM, EventType.SYSTEM, null, String.format(
                "Simulation complete: %d customers served, average %.1f s per customer, resources idle: %s",
                totals.served(), totals.averageMillis() / 1000, allResourcesIdle() ? "yes" : "NO"));
        notifyFinished(Phase.COMPLETED);
    }

    /**
     * Stops a running simulation: interrupts every thread, waits for them to finish and puts failed
     * machines back. Blocks for up to a few seconds, so the UI calls it off the JavaFX thread.
     */
    public void stop() {
        if (!phase.compareAndSet(Phase.RUNNING, Phase.STOPPED)) {
            phase.compareAndSet(Phase.READY, Phase.STOPPED);
            return;
        }
        endNanos = System.nanoTime();
        log.publish(SYSTEM, EventType.SYSTEM, null, "Stop requested, interrupting all simulation threads");

        // Stop the generator first so no new customer thread can start while we interrupt the others.
        Thread generator = arrivalThread;
        if (generator != null) {
            generator.interrupt();
            joinQuietly(generator);
        }
        for (Thread thread : threads) {
            thread.interrupt();
        }
        for (Thread thread : threads) {
            joinQuietly(thread);
        }
        resetTimer.shutdownNow();
        for (MachinePool pool : List.of(washers, dryers, payments)) {
            pool.resetAllFailedMachines();
        }
        log.publish(SYSTEM, EventType.SYSTEM, null, String.format(
                "Simulation stopped: %d arrived, %d served, resources idle: %s",
                stats.arrived(), stats.servedTotals().served(), allResourcesIdle() ? "yes" : "NO"));
        notifyFinished(Phase.STOPPED);
    }

    private void stopThread(String name) {
        for (Thread thread : threads) {
            if (thread.getName().equals(name)) {
                thread.interrupt();
                joinQuietly(thread);
            }
        }
    }

    /** Breakdowns planned for this run (empty unless the breakdown scenario is running). */
    public List<BreakdownTask.Plan> plannedBreakdowns() {
        return breakdowns == null ? List.of() : breakdowns.plans();
    }

    private Thread startThread(String name, Runnable body) {
        Thread thread = new Thread(body, name);
        thread.setUncaughtExceptionHandler((t, e) -> {
            stats.recordUnexpectedError();
            LOGGER.log(Level.SEVERE, "Uncaught exception in " + t.getName(), e);
        });
        threads.add(thread);
        thread.start();
        return thread;
    }

    private void joinQuietly(Thread thread) {
        if (thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(THREAD_JOIN_TIMEOUT_MS);
            if (thread.isAlive()) {
                LOGGER.warning(thread.getName() + " did not stop within " + THREAD_JOIN_TIMEOUT_MS + " ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void notifyFinished(Phase finalPhase) {
        for (Consumer<Phase> listener : finishListeners) {
            try {
                listener.accept(finalPhase);
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Finish listener failed", e);
            }
        }
    }

    private static List<String> names(String prefix, int count) {
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            names.add(String.format("%s-%02d", prefix, i));
        }
        return names;
    }

    // --- read-only views for the UI, console and tests (safe from any thread) ---

    public SimulationConfig config() {
        return config;
    }

    public EventLog events() {
        return log;
    }

    /** Called once with COMPLETED or STOPPED, on a simulation thread or on the thread calling stop(). */
    public void onFinished(Consumer<Phase> listener) {
        finishListeners.add(listener);
    }

    public Phase phase() {
        return phase.get();
    }

    public long elapsedMillis() {
        if (startNanos == 0) {
            return 0;
        }
        long end = endNanos != 0 ? endNanos : System.nanoTime();
        return (end - startNanos) / 1_000_000;
    }

    public List<MachineSnapshot> machines(MachineType type) {
        return pool(type).snapshot();
    }

    public List<CustomerSnapshot> customers() {
        List<CustomerSnapshot> result = new ArrayList<>(customers.size());
        for (Customer customer : customers) {
            result.add(customer.snapshot());
        }
        return result;
    }

    /** Full journey of one customer (1-based number), or an empty list if they have not arrived. */
    public List<JourneyStep> journey(int customerNumber) {
        for (Customer customer : customers) {
            if (customer.number() == customerNumber) {
                return customer.journey();
            }
        }
        return List.of();
    }

    /** Converts a System.nanoTime() value into the simulation clock (ms since Start). */
    public long simulationMillisAt(long nanos) {
        return startNanos == 0 ? 0 : (nanos - startNanos) / 1_000_000;
    }

    public OwnerStatus ownerStatus() {
        return owner == null ? OwnerStatus.NOT_NEEDED : owner.status();
    }

    public int ownerCalledAtQueueLength() {
        return owner == null ? 0 : owner.queueLengthWhenCalled();
    }

    public boolean allResourcesIdle() {
        return washers.isIdle() && dryers.isIdle() && payments.isIdle();
    }

    /** Names of this run's threads that are still alive (used by the tests). */
    public List<String> liveThreadNames() {
        List<String> alive = new ArrayList<>();
        for (Thread thread : threads) {
            if (thread.isAlive()) {
                alive.add(thread.getName());
            }
        }
        return alive;
    }

    public StatisticsSnapshot statistics() {
        StatisticsService.ServedTotals totals = stats.servedTotals();
        return new StatisticsSnapshot(
                totals.served(), totals.averageMillis(), washers.peakBusy(), dryers.peakBusy(),
                stats.arrived(), config.customerCount(), payments.peakBusy(),
                stats.washerFailures(), stats.paymentFailures(), stats.retries(), stats.unexpectedErrors(),
                washers.busyCount(), dryers.busyCount(), payments.busyCount(),
                washers.waitingCount(), dryers.waitingCount(), payments.waitingCount(),
                washers.peakWaiting(), dryers.peakWaiting(), payments.peakWaiting(),
                stats.averageWaitMillis(MachineType.WASHER), stats.averageWaitMillis(MachineType.DRYER),
                stats.averageWaitMillis(MachineType.PAYMENT),
                elapsedMillis());
    }

    private MachinePool pool(MachineType type) {
        return switch (type) {
            case WASHER -> washers;
            case DRYER -> dryers;
            case PAYMENT -> payments;
        };
    }
}
