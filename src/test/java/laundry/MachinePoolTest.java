package laundry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import laundry.concurrency.MachinePool;
import laundry.concurrency.MachinePool.Machine;
import laundry.model.Customer;
import laundry.model.MachineStatus;
import laundry.model.MachineType;

/** Stress tests for the resource manager on its own, without the full simulation. */
class MachinePoolTest {

    private final ScheduledExecutorService resetTimer = Executors.newSingleThreadScheduledExecutor();

    @AfterEach
    void shutDown() {
        resetTimer.shutdownNow();
    }

    @Test
    void neverAllocatesOneMachineTwiceOrExceedsCapacity() throws Exception {
        MachinePool pool = new MachinePool(MachineType.WASHER, List.of("W1", "W2", "W3"), resetTimer);
        Map<String, AtomicInteger> occupancy = new ConcurrentHashMap<>();
        AtomicInteger concurrentUsers = new AtomicInteger();
        AtomicInteger maxConcurrentUsers = new AtomicInteger();
        AtomicInteger violations = new AtomicInteger();

        ExecutorService workers = Executors.newFixedThreadPool(24);
        try {
            List<Future<?>> results = new java.util.ArrayList<>();
            for (int t = 0; t < 24; t++) {
                int threadNo = t;
                results.add(workers.submit(() -> {
                    Customer customer = new Customer(threadNo + 1);
                    for (int i = 0; i < 300; i++) {
                        Machine machine = pool.acquire(customer, 0);
                        int users = concurrentUsers.incrementAndGet();
                        maxConcurrentUsers.accumulateAndGet(users, Math::max);
                        if (occupancy.computeIfAbsent(machine.name(), k -> new AtomicInteger()).incrementAndGet() != 1) {
                            violations.incrementAndGet();
                        }
                        Thread.onSpinWait();
                        occupancy.get(machine.name()).decrementAndGet();
                        concurrentUsers.decrementAndGet();
                        if (ThreadLocalRandom.current().nextInt(20) == 0) {
                            pool.releaseAfterFailure(machine, customer, TimeUnit.MICROSECONDS.toNanos(200));
                        } else {
                            pool.release(machine, customer);
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> result : results) {
                result.get(60, TimeUnit.SECONDS);   // rethrows any IllegalStateException from the pool
            }
        } finally {
            workers.shutdownNow();
        }

        assertEquals(0, violations.get(), "a machine was held by two threads at once");
        assertTrue(maxConcurrentUsers.get() <= 3, "more users than machines: " + maxConcurrentUsers.get());
        assertTrue(pool.peakBusy() <= 3);
        assertEquals(0, pool.busyCount());

        // Failed machines come back once their reset timers fire.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!pool.isIdle() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(pool.isIdle(), "machines left busy or failed: " + pool.snapshot());
    }

    @Test
    void failedMachineIsNotAllocatedUntilReset() throws Exception {
        MachinePool pool = new MachinePool(MachineType.PAYMENT, List.of("K1"), resetTimer);
        Customer first = new Customer(1);
        Machine machine = pool.acquire(first, 0);
        pool.releaseAfterFailure(machine, first, TimeUnit.MILLISECONDS.toNanos(300));
        assertEquals(MachineStatus.FAILED, pool.snapshot().get(0).status());

        long start = System.nanoTime();
        Machine again = pool.acquire(new Customer(2), 0);
        long waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals("K1", again.name());
        assertTrue(waitedMs >= 250, "machine was reused before its reset finished (" + waitedMs + " ms)");
    }

    @Test
    void idleMachineBreakdownRemovesItsCapacity() throws Exception {
        MachinePool pool = new MachinePool(MachineType.WASHER, List.of("W1", "W2"), resetTimer);
        assertEquals(MachinePool.Breakdown.NOW, pool.breakDown("W1"));
        Machine only = pool.acquire(new Customer(1), 0);
        assertEquals("W2", only.name(), "a broken machine was allocated");
        Thread second = new Thread(() -> {
            try {
                pool.acquire(new Customer(2), 0);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        second.start();
        Thread.sleep(200);
        assertTrue(second.isAlive(), "capacity should be one machine after the breakdown");
        second.interrupt();
        second.join(1_000);
    }

    @Test
    void busyMachineBreaksDownOnlyAfterItsCustomerFinishes() throws Exception {
        MachinePool pool = new MachinePool(MachineType.PAYMENT, List.of("K1", "K2"), resetTimer);
        Customer customer = new Customer(1);
        Machine machine = pool.acquire(customer, 0);
        assertEquals(MachinePool.Breakdown.AFTER_CURRENT_CYCLE, pool.breakDown(machine.name()));
        assertEquals(MachineStatus.BUSY, pool.snapshot().stream()
                .filter(m -> m.name().equals(machine.name())).findFirst().orElseThrow().status());
        pool.release(machine, customer);
        assertEquals(MachineStatus.BROKEN_DOWN, pool.snapshot().stream()
                .filter(m -> m.name().equals(machine.name())).findFirst().orElseThrow().status());
        assertEquals(1, pool.snapshot().stream().filter(m -> m.name().equals(machine.name()))
                .findFirst().orElseThrow().completedCycles(), "the customer's cycle still counts");
        assertTrue(pool.isIdle());
    }

    @Test
    void breakdownsDuringHeavyUseNeverDoubleAllocateOrLosePermits() throws Exception {
        MachinePool pool = new MachinePool(MachineType.WASHER, List.of("W1", "W2", "W3", "W4"), resetTimer);
        Map<String, AtomicInteger> occupancy = new ConcurrentHashMap<>();
        AtomicInteger violations = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(16);
        try {
            List<Future<?>> results = new java.util.ArrayList<>();
            for (int t = 0; t < 16; t++) {
                int threadNo = t;
                results.add(workers.submit(() -> {
                    Customer customer = new Customer(threadNo + 1);
                    for (int i = 0; i < 300; i++) {
                        Machine machine = pool.acquire(customer, 0);
                        if (occupancy.computeIfAbsent(machine.name(), k -> new AtomicInteger()).incrementAndGet() != 1) {
                            violations.incrementAndGet();
                        }
                        Thread.onSpinWait();
                        occupancy.get(machine.name()).decrementAndGet();
                        pool.release(machine, customer);
                    }
                    return null;
                }));
            }
            Thread.sleep(5);
            pool.breakDown("W1");
            pool.breakDown("W2");
            for (Future<?> result : results) {
                result.get(60, TimeUnit.SECONDS);   // an IllegalStateException here would mean lost permits
            }
        } finally {
            workers.shutdownNow();
        }
        assertEquals(0, violations.get());
        assertEquals(2, pool.snapshot().stream().filter(m -> m.status() == MachineStatus.BROKEN_DOWN).count());
        assertTrue(pool.isIdle());
        // Exactly the two working machines remain usable: two acquires succeed without blocking.
        Customer a = new Customer(90);
        Customer b = new Customer(91);
        Machine first = pool.acquire(a, 0);
        Machine second = pool.acquire(b, 0);
        assertTrue(!first.name().equals("W1") && !first.name().equals("W2"));
        assertTrue(!second.name().equals("W1") && !second.name().equals("W2"));
    }

    @Test
    void releasingSomeoneElsesMachineFailsLoudly() throws Exception {
        MachinePool pool = new MachinePool(MachineType.DRYER, List.of("D1"), resetTimer);
        Machine machine = pool.acquire(new Customer(1), 0);
        assertThrows(IllegalStateException.class, () -> pool.release(machine, new Customer(2)));
    }

    @Test
    void outOfServiceMachineIsUsableOnlyAfterReturningToService() throws Exception {
        MachinePool pool = new MachinePool(MachineType.PAYMENT, List.of("K1"), resetTimer);
        pool.takeOutOfService("K1");
        Thread customer = new Thread(() -> {
            try {
                pool.acquire(new Customer(1), 0);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        customer.start();
        Thread.sleep(200);
        assertTrue(customer.isAlive(), "customer got an out-of-service machine");
        assertEquals(1, pool.waitingCount());
        pool.returnToService("K1");
        customer.join(2_000);
        assertTrue(!customer.isAlive());
        assertEquals(1, pool.busyCount());
    }
}
