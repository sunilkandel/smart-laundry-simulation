package laundry.concurrency;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import laundry.config.SimulationConfig;
import laundry.model.EventType;
import laundry.service.EventLog;

/**
 * Breakdown scenario (an extra beyond the brief): one kiosk and one or two washers break down for
 * good at random times during the day. The planner only asks the pool to break a machine; the pool
 * decides safely when that happens, so a customer never loses a machine in the middle of a cycle.
 */
public final class BreakdownTask implements Runnable {

    private static final String SUBJECT = "Maintenance";

    /** One planned breakdown: which machine, and when (simulated ms after the start). */
    public record Plan(MachinePool pool, String machine, long atMs) {
    }

    private final SimulationConfig config;
    private final EventLog log;
    private final List<Plan> plans;

    public BreakdownTask(SimulationConfig config, EventLog log, List<Plan> plans) {
        this.config = config;
        this.log = log;
        this.plans = plans.stream().sorted(Comparator.comparingLong(Plan::atMs)).toList();
    }

    /** Picks one random kiosk and one or two random washers, each at a random time in the window. */
    public static List<Plan> randomPlans(SimulationConfig config, MachinePool washers, List<String> washerNames,
                                         MachinePool payments, List<String> kioskNames) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<String> shuffledWashers = new ArrayList<>(washerNames);
        java.util.Collections.shuffle(shuffledWashers, random);
        int washerBreakdowns = random.nextInt(1, 3);   // one or two washers
        List<Plan> plans = new ArrayList<>();
        for (int i = 0; i < washerBreakdowns; i++) {
            plans.add(new Plan(washers, shuffledWashers.get(i), config.breakdownWindow().pick()));
        }
        plans.add(new Plan(payments, kioskNames.get(random.nextInt(kioskNames.size())),
                config.breakdownWindow().pick()));
        return plans;
    }

    public List<Plan> plans() {
        return plans;
    }

    @Override
    public void run() {
        long start = System.nanoTime();
        try {
            for (Plan plan : plans) {
                long dueNanos = start + config.realNanos(plan.atMs());
                long waitNanos = dueNanos - System.nanoTime();
                if (waitNanos > 0) {
                    TimeUnit.NANOSECONDS.sleep(waitNanos);
                }
                MachinePool.Breakdown result = plan.pool().breakDown(plan.machine());
                if (result == MachinePool.Breakdown.AFTER_CURRENT_CYCLE) {
                    log.publish(SUBJECT, EventType.SYSTEM, null, plan.machine()
                            + " is faulty and will go out of order when its current cycle ends");
                }
                // NOW and the later "out of order" moment are logged by the pool's breakdown listener.
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // run finished or stopped before every breakdown happened
        }
    }
}
