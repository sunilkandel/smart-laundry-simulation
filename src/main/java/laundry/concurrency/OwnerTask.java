package laundry.concurrency;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import laundry.config.SimulationConfig;
import laundry.model.EventType;
import laundry.model.OwnerStatus;
import laundry.service.EventLog;

/**
 * Bonus scenario: both kiosks are down, so the payment queue just grows. When it reaches the
 * threshold (30), the customer whose arrival made it 30 calls the owner. The owner thread then
 * travels in and opens a manual payment counter, which customers use one at a time on their own
 * threads.
 */
public final class OwnerTask implements Runnable {

    private static final String SUBJECT = "Owner";

    private final SimulationConfig config;
    private final MachinePool payments;
    private final EventLog log;
    // CountDownLatch is a one-time gate: the owner waits on it, and the call opens it exactly once.
    private final CountDownLatch called = new CountDownLatch(1);
    private final AtomicBoolean callPlaced = new AtomicBoolean();
    private volatile OwnerStatus status = OwnerStatus.NOT_CALLED;
    private volatile int queueLengthWhenCalled;
    private final int callThreshold;

    public OwnerTask(SimulationConfig config, MachinePool payments, EventLog log) {
        this.config = config;
        this.payments = payments;
        this.log = log;
        // With fewer customers than the threshold the queue could never reach it and everyone would
        // wait forever, so the owner is called once every customer is queuing.
        this.callThreshold = Math.min(config.ownerCallQueueLength(), config.customerCount());
    }

    /** Payment-pool queue observer; runs on the customer thread that just joined the queue. */
    public void onPaymentQueueChanged(int queueLength) {
        // compareAndSet makes sure the owner is called once, even if two customers reach 30 together.
        if (queueLength >= callThreshold && callPlaced.compareAndSet(false, true)) {
            queueLengthWhenCalled = queueLength;
            log.publish(SUBJECT, EventType.OWNER, null, queueLength
                    + " customers are waiting at the broken kiosks, calling the owner");
            called.countDown();
        }
    }

    @Override
    public void run() {
        try {
            called.await();
            status = OwnerStatus.ON_THE_WAY;
            log.publish(SUBJECT, EventType.OWNER, null, "Owner answered the call and is on the way");
            TimeUnit.MILLISECONDS.sleep(config.realMillis(config.ownerTravelMs()));
            status = OwnerStatus.AT_COUNTER;
            // Logged before the counter opens, so it appears before the first customer acquires it.
            log.publish(SUBJECT, EventType.OWNER, SimulationConfig.OWNER_COUNTER,
                    "Owner arrived and opened " + SimulationConfig.OWNER_COUNTER + " for manual payments");
            payments.returnToService(SimulationConfig.OWNER_COUNTER);
        } catch (InterruptedException e) {
            // Simulation stopped (or ended without the owner being needed).
            Thread.currentThread().interrupt();
        }
    }

    public OwnerStatus status() {
        return status;
    }

    public int queueLengthWhenCalled() {
        return queueLengthWhenCalled;
    }
}
