package laundry.service;

import java.util.concurrent.atomic.AtomicInteger;

import laundry.model.MachineType;

/**
 * Shared counters updated by all customer threads.
 *
 * <p>Independent counters use AtomicInteger, since each update is one atomic read-modify-write.
 * Served customers and their total time are different: the average needs both values from the
 * same moment, and two separate atomics could be read between one customer's two updates. They are
 * therefore updated and read together under one lock.
 */
public final class StatisticsService {

    /** A consistent pair of served count and summed processing time. */
    public record ServedTotals(int served, long totalNanos) {
        public double averageMillis() {
            return served == 0 ? 0 : totalNanos / 1_000_000.0 / served;
        }
    }

    private final AtomicInteger arrived = new AtomicInteger();
    private final AtomicInteger washerFailures = new AtomicInteger();
    private final AtomicInteger paymentFailures = new AtomicInteger();
    private final AtomicInteger retries = new AtomicInteger();
    private final AtomicInteger unexpectedErrors = new AtomicInteger();

    private final Object servedLock = new Object();
    private int served;              // guarded by servedLock
    private long totalServiceNanos;  // guarded by servedLock

    // Queue waits per machine type (index = MachineType.ordinal()). Count and total must match, so
    // like the served pair they are updated and read together under one lock.
    private final Object waitLock = new Object();
    private final int[] waitCounts = new int[MachineType.values().length];      // guarded by waitLock
    private final long[] waitNanos = new long[MachineType.values().length];     // guarded by waitLock

    public void recordArrival() {
        arrived.incrementAndGet();
    }

    /** Called once per customer, only after their payment has succeeded. */
    public void recordServed(long totalNanos) {
        synchronized (servedLock) {
            served++;
            totalServiceNanos += totalNanos;
        }
    }

    /** Time one customer spent queuing for a machine of this type (recorded for every attempt). */
    public void recordWait(MachineType type, long nanos) {
        synchronized (waitLock) {
            waitCounts[type.ordinal()]++;
            waitNanos[type.ordinal()] += nanos;
        }
    }

    public double averageWaitMillis(MachineType type) {
        synchronized (waitLock) {
            int count = waitCounts[type.ordinal()];
            return count == 0 ? 0 : waitNanos[type.ordinal()] / 1_000_000.0 / count;
        }
    }

    public void recordWasherFailure() {
        washerFailures.incrementAndGet();
        retries.incrementAndGet();
    }

    public void recordPaymentFailure() {
        paymentFailures.incrementAndGet();
        retries.incrementAndGet();
    }

    public void recordUnexpectedError() {
        unexpectedErrors.incrementAndGet();
    }

    public ServedTotals servedTotals() {
        synchronized (servedLock) {
            return new ServedTotals(served, totalServiceNanos);
        }
    }

    public int arrived() {
        return arrived.get();
    }

    public int washerFailures() {
        return washerFailures.get();
    }

    public int paymentFailures() {
        return paymentFailures.get();
    }

    public int retries() {
        return retries.get();
    }

    public int unexpectedErrors() {
        return unexpectedErrors.get();
    }
}
