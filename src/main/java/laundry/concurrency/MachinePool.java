package laundry.concurrency;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import laundry.model.Customer;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;
import laundry.model.ServedCycle;

/**
 * A group of identical machines (the washers, the dryers or the payment points).
 *
 * <p>Two mechanisms work together:
 * <ul>
 *   <li>A <b>fair Semaphore</b> counts machines that can take a customer. Customers block on it
 *       while every machine is busy, and fairness gives them the machines in arrival order (FIFO),
 *       so nobody starves.</li>
 *   <li>A <b>ReentrantLock</b> guards the per-machine state. Holding a permit means some machine
 *       is free, but not which one. "Find a free machine, mark it busy, record the customer" must
 *       be one atomic step, or two customers could pick the same washer.</li>
 * </ul>
 * The lock is only held for these short bookkeeping steps, never during a 4–6 second wash.
 * Customers sleep through their cycle with no lock held, so machines really run in parallel.
 *
 * <p>Invariant: permits never exceed the number of AVAILABLE machines. A permit is released only
 * after a machine has become AVAILABLE, so a customer holding a permit always finds one. The only
 * exception is a breakdown of an idle machine while all permits are in flight; that is tracked as
 * a permit debt and settled by the next customer who finds no machine.
 */
public final class MachinePool {

    /** Handle to one physical machine. Mutable fields are guarded by the owning pool's lock. */
    public static final class Machine {
        private final String name;
        private MachineStatus status = MachineStatus.AVAILABLE;
        private Customer occupant;
        private String lastCustomerId;
        private long timerStartNanos;
        private long timerLengthNanos;
        private int completedCycles;
        private int failures;
        private long busyNanos;   // finished cycles only; the running cycle is added in snapshot()
        private long completedCycleNanos;
        private final Deque<ServedCycle> recent = new ArrayDeque<>();   // newest first
        private boolean breakdownPending;
        private long brokenAtNanos;

        private Machine(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }
    }

    /** How many recent cycles each machine remembers for its detail panel. */
    private static final int RECENT_CYCLES_KEPT = 6;

    private final MachineType type;
    private final List<Machine> machines;
    private final ReentrantLock lock = new ReentrantLock();
    private final Semaphore freeMachines;
    private final ScheduledExecutorService resetTimer;

    private int busy;          // guarded by lock
    private int peakBusy;      // guarded by lock
    /**
     * Permits that still need to be withdrawn because an idle machine broke down while every permit
     * was held by customers about to claim a machine (guarded by lock). The first customer who then
     * finds no machine gives up their permit to pay this off and queues again.
     */
    private int permitDebt;

    // Queue length is only for statistics and display, so an atomic counter is enough here.
    private final AtomicInteger waiting = new AtomicInteger();
    private final AtomicInteger peakWaiting = new AtomicInteger();

    private volatile IntConsumer queueObserver = length -> { };
    private volatile Consumer<String> resetListener = name -> { };
    private volatile BiConsumer<String, String> breakdownListener = (name, lastCustomer) -> { };

    public MachinePool(MachineType type, List<String> names, ScheduledExecutorService resetTimer) {
        if (names.isEmpty()) {
            throw new IllegalArgumentException("A pool needs at least one machine");
        }
        this.type = type;
        this.resetTimer = Objects.requireNonNull(resetTimer);
        List<Machine> created = new ArrayList<>();
        for (String name : names) {
            created.add(new Machine(name));
        }
        this.machines = List.copyOf(created);
        this.freeMachines = new Semaphore(machines.size(), true);
    }

    public MachineType type() {
        return type;
    }

    /** Called with the new queue length each time a customer joins the queue (used to call the owner). */
    public void setQueueObserver(IntConsumer observer) {
        queueObserver = Objects.requireNonNull(observer);
    }

    /** Called (on the reset timer thread) when a failed machine is usable again. */
    public void setResetListener(Consumer<String> listener) {
        resetListener = Objects.requireNonNull(listener);
    }

    /** Called when a machine goes out of order for good, with the customer who used it last (may be null). */
    public void setBreakdownListener(BiConsumer<String, String> listener) {
        breakdownListener = Objects.requireNonNull(listener);
    }

    /**
     * Blocks until a machine is free, then allocates it to {@code customer}.
     *
     * @param cycleNanos expected cycle length, used only to show progress in the UI
     */
    public Machine acquire(Customer customer, long cycleNanos) throws InterruptedException {
        int queued = waiting.incrementAndGet();
        peakWaiting.accumulateAndGet(queued, Math::max);
        queueObserver.accept(queued);
        try {
            while (true) {
                // Blocking here holds no lock, so other customers can still release machines.
                freeMachines.acquire();
                lock.lock();
                try {
                    Machine machine = firstAvailable();
                    if (machine != null) {
                        machine.status = MachineStatus.BUSY;
                        machine.occupant = customer;
                        machine.timerStartNanos = System.nanoTime();
                        machine.timerLengthNanos = cycleNanos;
                        busy++;
                        peakBusy = Math.max(peakBusy, busy);
                        return machine;
                    }
                    if (permitDebt > 0) {
                        // This permit belonged to a machine that broke down: give it up and queue again.
                        permitDebt--;
                        continue;
                    }
                    // Unreachable while the invariant holds; return the permit and fail loudly rather than lose it.
                    freeMachines.release();
                    throw new IllegalStateException(type.label() + " permit granted but no machine is available");
                } finally {
                    lock.unlock();
                }
            }
        } finally {
            waiting.decrementAndGet();
        }
    }

    /** Returns a machine after a normal cycle. */
    public void release(Machine machine, Customer customer) {
        release(machine, customer, true);
    }

    /**
     * Returns a machine.
     *
     * @param cycleCompleted false when the cycle was cut short (simulation stopped); the time used
     *                       still counts as busy time, but not as a completed cycle
     */
    public void release(Machine machine, Customer customer, boolean cycleCompleted) {
        boolean brokeDown;
        lock.lock();
        try {
            requireOccupant(machine, customer);
            long cycleNanos = System.nanoTime() - machine.timerStartNanos;
            machine.busyNanos += cycleNanos;
            if (cycleCompleted) {
                machine.completedCycles++;
                machine.completedCycleNanos += cycleNanos;
                remember(machine, new ServedCycle(customer.id(), cycleNanos / 1_000_000, false));
            }
            machine.occupant = null;
            machine.lastCustomerId = customer.id();
            busy--;
            brokeDown = machine.breakdownPending;
            if (brokeDown) {
                markBroken(machine);   // its permit is simply not returned: capacity drops by one
            } else {
                machine.status = MachineStatus.AVAILABLE;
            }
        } finally {
            lock.unlock();
        }
        if (brokeDown) {
            breakdownListener.accept(machine.name(), customer.id());
            return;
        }
        // Released only after the machine is marked AVAILABLE (keeps the invariant above).
        freeMachines.release();
    }

    /**
     * Returns a machine that broke mid-cycle. The customer gives it up immediately, so it is not
     * held while they wait to retry. The machine stays FAILED (no permit) until the reset timer
     * makes it available again.
     */
    public void releaseAfterFailure(Machine machine, Customer customer, long resetNanos) {
        lock.lock();
        try {
            requireOccupant(machine, customer);
            long cycleNanos = System.nanoTime() - machine.timerStartNanos;
            machine.busyNanos += cycleNanos;
            machine.failures++;
            remember(machine, new ServedCycle(customer.id(), cycleNanos / 1_000_000, true));
            machine.status = MachineStatus.FAILED;
            machine.occupant = null;
            machine.lastCustomerId = customer.id();
            machine.timerStartNanos = System.nanoTime();
            machine.timerLengthNanos = resetNanos;
            busy--;
        } finally {
            lock.unlock();
        }
        try {
            resetTimer.schedule(() -> finishReset(machine), resetNanos, TimeUnit.NANOSECONDS);
        } catch (RejectedExecutionException shuttingDown) {
            // The simulation is stopping; reset now so no machine is left FAILED.
            finishReset(machine);
        }
    }

    /** Puts every FAILED machine back into service (used when the simulation is stopped early). */
    public void resetAllFailedMachines() {
        for (Machine machine : machines) {
            finishReset(machine);
        }
    }

    private void finishReset(Machine machine) {
        boolean brokeDown;
        lock.lock();
        try {
            if (machine.status != MachineStatus.FAILED) {
                return;   // already reset (the timer and a stop request can race)
            }
            machine.timerLengthNanos = 0;
            brokeDown = machine.breakdownPending;
            if (brokeDown) {
                markBroken(machine);
            } else {
                machine.status = MachineStatus.AVAILABLE;
            }
        } finally {
            lock.unlock();
        }
        if (brokeDown) {
            breakdownListener.accept(machine.name(), null);
            return;
        }
        // Logged before the permit is released, so the log can never show the machine taken before it was reset.
        resetListener.accept(machine.name());
        freeMachines.release();
    }

    /** What happened when a breakdown was requested. */
    public enum Breakdown {
        /** The machine was idle and is out of order now. */
        NOW,
        /** The machine is in use (or resetting); it goes out of order as soon as that finishes. */
        AFTER_CURRENT_CYCLE,
        /** It was already out of order or out of service; nothing changed. */
        NOT_NEEDED
    }

    /**
     * Breakdown scenario: puts a machine out of order for the rest of the run. A machine in use is
     * never taken from its customer; it breaks down when the current cycle (or reset) ends.
     */
    public Breakdown breakDown(String name) {
        return breakDown(name, machineName -> { });
    }

    /**
     * @param pendingNotice called (while the pool lock is held, so it is logged before the machine
     *                      can actually break down) when the breakdown has to wait for a cycle to end
     */
    public Breakdown breakDown(String name, Consumer<String> pendingNotice) {
        Machine machine;
        lock.lock();
        try {
            machine = byName(name);
            switch (machine.status) {
                case BUSY, FAILED -> {
                    machine.breakdownPending = true;
                    pendingNotice.accept(machine.name);
                    return Breakdown.AFTER_CURRENT_CYCLE;
                }
                case AVAILABLE -> {
                    markBroken(machine);
                    // Withdraw the machine's permit. If every permit is held by a customer about to
                    // claim a machine, one of them will find none and pay this debt instead.
                    if (!freeMachines.tryAcquire()) {
                        permitDebt++;
                    }
                }
                default -> {
                    return Breakdown.NOT_NEEDED;
                }
            }
        } finally {
            lock.unlock();
        }
        breakdownListener.accept(machine.name(), machine.lastCustomerId);
        return Breakdown.NOW;
    }

    // caller holds the lock
    private void markBroken(Machine machine) {
        machine.status = MachineStatus.BROKEN_DOWN;
        machine.breakdownPending = false;
        machine.brokenAtNanos = System.nanoTime();
    }

    // caller holds the lock
    private static void remember(Machine machine, ServedCycle cycle) {
        machine.recent.addFirst(cycle);
        if (machine.recent.size() > RECENT_CYCLES_KEPT) {
            machine.recent.removeLast();
        }
    }

    /** Takes a machine out of service. Only valid before the simulation starts. */
    public void takeOutOfService(String name) {
        if (!freeMachines.tryAcquire()) {
            throw new IllegalStateException("No free " + type.label() + " to take out of service");
        }
        lock.lock();
        try {
            Machine machine = byName(name);
            if (machine.status != MachineStatus.AVAILABLE) {
                freeMachines.release();
                throw new IllegalStateException(name + " is not available");
            }
            machine.status = MachineStatus.OUT_OF_SERVICE;
        } finally {
            lock.unlock();
        }
    }

    /** Returns an out-of-service machine to use (the owner opening the counter). */
    public void returnToService(String name) {
        lock.lock();
        try {
            Machine machine = byName(name);
            if (machine.status != MachineStatus.OUT_OF_SERVICE) {
                return;
            }
            machine.status = MachineStatus.AVAILABLE;
        } finally {
            lock.unlock();
        }
        freeMachines.release();
    }

    public List<MachineSnapshot> snapshot() {
        long now = System.nanoTime();
        lock.lock();
        try {
            List<MachineSnapshot> result = new ArrayList<>(machines.size());
            for (Machine m : machines) {
                boolean timed = m.status == MachineStatus.BUSY || m.status == MachineStatus.FAILED;
                long elapsed = now - m.timerStartNanos;
                double progress = timed && m.timerLengthNanos > 0
                        ? Math.min(1.0, (double) elapsed / m.timerLengthNanos) : 0;
                long remainingMs = timed ? Math.max(0, (m.timerLengthNanos - elapsed) / 1_000_000) : 0;
                String customerId = switch (m.status) {
                    case BUSY -> m.occupant.id();
                    case FAILED -> m.lastCustomerId;
                    default -> null;
                };
                long busyNanos = m.busyNanos + (m.status == MachineStatus.BUSY ? elapsed : 0);
                result.add(new MachineSnapshot(m.name, type, m.status, customerId, progress, remainingMs,
                        m.completedCycles, m.failures, busyNanos / 1_000_000, m.lastCustomerId,
                        m.completedCycleNanos / 1_000_000, List.copyOf(m.recent), m.breakdownPending,
                        m.brokenAtNanos));
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    public int busyCount() {
        lock.lock();
        try {
            return busy;
        } finally {
            lock.unlock();
        }
    }

    public int peakBusy() {
        lock.lock();
        try {
            return peakBusy;
        } finally {
            lock.unlock();
        }
    }

    public int waitingCount() {
        return waiting.get();
    }

    public int peakWaiting() {
        return peakWaiting.get();
    }

    /** True when no customer holds a machine and none is FAILED (checked at the end of a run). */
    public boolean isIdle() {
        lock.lock();
        try {
            return busy == 0 && machines.stream().allMatch(m -> m.status == MachineStatus.AVAILABLE
                    || m.status == MachineStatus.OUT_OF_SERVICE || m.status == MachineStatus.BROKEN_DOWN);
        } finally {
            lock.unlock();
        }
    }

    // --- helpers; callers hold the lock ---

    private Machine firstAvailable() {
        for (Machine m : machines) {
            if (m.status == MachineStatus.AVAILABLE) {
                return m;
            }
        }
        return null;
    }

    private Machine byName(String name) {
        for (Machine m : machines) {
            if (m.name.equals(name)) {
                return m;
            }
        }
        throw new IllegalArgumentException("Unknown " + type.label() + ": " + name);
    }

    private void requireOccupant(Machine machine, Customer customer) {
        if (machine.status != MachineStatus.BUSY || machine.occupant != customer) {
            // A programming error, so fail loudly instead of quietly corrupting the pool.
            throw new IllegalStateException(customer.id() + " tried to release " + machine.name
                    + " but the occupant is " + (machine.occupant == null ? "nobody" : machine.occupant.id()));
        }
    }
}
