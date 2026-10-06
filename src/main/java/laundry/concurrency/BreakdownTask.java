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

    /**
     * Picks one random kiosk and one or two random washers, each at a random time in the window.
     * At least one washer and one kiosk always survive, otherwise the remaining customers could
     * never finish and the run would never end.
     */
    public static List<Plan> randomPlans(SimulationConfig config, MachinePool washers, List<String> washerNames,
                                         MachinePool payments, List<String> kioskNames) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<String> shuffledWashers = new ArrayList<>(washerNames);
        java.util.Collections.shuffle(shuffledWashers, random);
        int washerBreakdowns = Math.min(random.nextInt(1, 3), washerNames.size() - 1);   // one or two washers
        List<Plan> plans = new ArrayList<>();
        for (int i = 0; i < washerBreakdowns; i++) {
            plans.add(new Plan(washers, shuffledWashers.get(i), config.breakdownWindow().pick()));
        }
        if (kioskNames.size() > 1) {
            plans.add(new Plan(payments, kioskNames.get(random.nextInt(kioskNames.size())),
                    config.breakdownWindow().pick()));
        }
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
                // The pool logs the "faulty" notice under its lock, so it always comes before the breakdown;
                // the breakdown itself is logged by the pool's breakdown listener.
                plan.pool().breakDown(plan.machine(), machine -> log.publish(SUBJECT, EventType.SYSTEM, null,
                        machine + " is faulty and will go out of order when its current cycle ends"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // run finished or stopped before every breakdown happened
        }
    }
}
