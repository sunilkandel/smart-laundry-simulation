package laundry.concurrency;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;
import java.util.logging.Level;
import java.util.logging.Logger;

import laundry.concurrency.MachinePool.Machine;
import laundry.config.DurationRange;
import laundry.config.SimulationConfig;
import laundry.model.Customer;
import laundry.model.CustomerState;
import laundry.model.EventType;
import laundry.service.EventLog;
import laundry.service.StatisticsService;

/**
 * What one customer does, run on that customer's own thread:
 * wash → dry → pay → leave, retrying after machine failures.
 *
 * <p>The customer thread does all of its own work (acquiring, using and releasing machines), so no
 * thread ever acts for another customer, and every log line names the customer's real thread.
 */
public final class CustomerTask implements Runnable {

    private static final Logger LOGGER = Logger.getLogger(CustomerTask.class.getName());

    /** A failure happens somewhere between 10% and 90% of the cycle, so it is genuinely "mid-cycle". */
    private static final double EARLIEST_FAILURE_POINT = 0.1;
    private static final double LATEST_FAILURE_POINT = 0.9;

    private final Customer customer;
    private final SimulationConfig config;
    private final MachinePool washers;
    private final MachinePool dryers;
    private final MachinePool payments;
    private final StatisticsService stats;
    private final EventLog log;
    private final CountDownLatch customersFinished;

    public CustomerTask(Customer customer, SimulationConfig config, MachinePool washers, MachinePool dryers,
                        MachinePool payments, StatisticsService stats, EventLog log,
                        CountDownLatch customersFinished) {
        this.customer = customer;
        this.config = config;
        this.washers = washers;
        this.dryers = dryers;
        this.payments = payments;
        this.stats = stats;
        this.log = log;
        this.customersFinished = customersFinished;
    }

    @Override
    public void run() {
        try {
            log.customer(customer, EventType.ARRIVAL, null, "Arrived at the laundry");
            wash();
            dry();
            pay();
            leave();
        } catch (InterruptedException e) {
            // Only happens when the user stops the simulation. Keep the interrupt flag set and end the thread.
            // Any machine held was already returned by the finally block in useMachine().
            Thread.currentThread().interrupt();
            customer.moveTo(CustomerState.ABORTED, null);
            log.customer(customer, EventType.SYSTEM, null, "Stopped before finishing (simulation stopped)");
        } catch (RuntimeException e) {
            // A bug, not an expected condition: record it clearly instead of hiding it.
            customer.moveTo(CustomerState.ABORTED, null);
            stats.recordUnexpectedError();
            log.customer(customer, EventType.ERROR, null, "Unexpected error: " + e);
            LOGGER.log(Level.SEVERE, customer.id() + " ended with an unexpected error", e);
        } finally {
            customersFinished.countDown();
        }
    }

    private void wash() throws InterruptedException {
        while (!useMachine(washers, CustomerState.WAITING_FOR_WASHER, CustomerState.WASHING, "Washing",
                config.washTime(), machine -> config.washerFailureChance(), config.washerResetMs())) {
            // The failed cycle is not counted as washed; the customer queues again for any washer.
            stats.recordWasherFailure();
            customer.moveTo(CustomerState.WASHER_FAILURE, null);
            log.customer(customer, EventType.RETRY, null, "Will retry washing in "
                    + seconds(config.washerRetryDelayMs()));
            sleepSimulated(config.washerRetryDelayMs());
        }
    }

    private void dry() throws InterruptedException {
        // The brief only lists failures for washers and kiosks, so dryers never fail.
        useMachine(dryers, CustomerState.WAITING_FOR_DRYER, CustomerState.DRYING, "Drying",
                config.dryTime(), machine -> 0.0, 0);
    }

    private void pay() throws InterruptedException {
        // The owner's manual counter does not fail; only the kiosks do.
        ToDoubleFunction<Machine> failureChance = machine ->
                SimulationConfig.OWNER_COUNTER.equals(machine.name()) ? 0.0 : config.kioskFailureChance();
        while (!useMachine(payments, CustomerState.WAITING_FOR_PAYMENT, CustomerState.PAYING, "Paying",
                config.paymentTime(), failureChance, config.kioskResetMs())) {
            // Not counted as paid. The kiosk was already released, so it is not held during the wait.
            stats.recordPaymentFailure();
            customer.moveTo(CustomerState.PAYMENT_FAILURE, null);
            log.customer(customer, EventType.RETRY, null, "Will retry payment in "
                    + seconds(config.paymentRetryDelayMs()));
            sleepSimulated(config.paymentRetryDelayMs());
        }
    }

    private void leave() {
        long totalNanos = System.nanoTime() - customer.arrivalNanos();
        customer.moveTo(CustomerState.COMPLETED, null);
        stats.recordServed(totalNanos);   // reached once per customer: every retry loop has ended successfully
        log.customer(customer, EventType.SERVED, null, String.format("Payment complete, left the laundry after %.1f s",
                totalNanos / 1e9));
    }

    /**
     * Waits for a machine, uses it for one cycle and returns it.
     *
     * @return true if the cycle completed, false if the machine failed part-way
     */
    private boolean useMachine(MachinePool pool, CustomerState waitingState, CustomerState usingState,
                               String activity, DurationRange duration, ToDoubleFunction<Machine> failureChance,
                               long resetMs) throws InterruptedException {
        customer.moveTo(waitingState, pool.type().label());
        int ahead = pool.waitingCount();
        log.customer(customer, EventType.WAITING, null, "Waiting for a " + pool.type().label().toLowerCase()
                + (ahead > 0 ? " (" + ahead + " already queued)" : ""));

        long cycleMs = duration.pick();
        long queuedAt = System.nanoTime();
        Machine machine = pool.acquire(customer, config.realNanos(cycleMs));
        stats.recordWait(pool.type(), System.nanoTime() - queuedAt);
        boolean failed = false;
        boolean finished = false;
        try {
            customer.moveTo(usingState, machine.name());
            log.customer(customer, EventType.ACQUIRED, machine.name(),
                    "Acquired " + machine.name() + ", " + activity.toLowerCase() + " for " + seconds(cycleMs));

            if (ThreadLocalRandom.current().nextDouble() < failureChance.applyAsDouble(machine)) {
                long failAfterMs = Math.round(cycleMs * ThreadLocalRandom.current()
                        .nextDouble(EARLIEST_FAILURE_POINT, LATEST_FAILURE_POINT));
                sleepSimulated(failAfterMs);
                failed = true;
                log.customer(customer, EventType.FAILURE, machine.name(), machine.name() + " FAILED after "
                        + seconds(failAfterMs) + " of " + activity.toLowerCase() + ", releasing it for reset");
            } else {
                sleepSimulated(cycleMs);
                finished = true;
                // Logged before the release so the log never shows the next customer taking the machine first.
                log.customer(customer, EventType.RELEASED, machine.name(),
                        activity + " finished, releasing " + machine.name());
            }
        } finally {
            // Always runs, including on interrupt, so a machine can never stay occupied forever.
            // A cycle cut short by Stop is released but not counted as completed.
            if (failed) {
                pool.releaseAfterFailure(machine, customer, config.realNanos(resetMs));
            } else {
                pool.release(machine, customer, finished);
            }
        }
        return !failed;
    }

    private void sleepSimulated(long simulatedMs) throws InterruptedException {
        TimeUnit.MILLISECONDS.sleep(config.realMillis(simulatedMs));
    }

    private static String seconds(long ms) {
        return String.format("%.1f s", ms / 1000.0);
    }
}
