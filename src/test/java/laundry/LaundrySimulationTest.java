package laundry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import laundry.config.Scenario;
import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;
import laundry.model.EventType;
import laundry.model.JourneyStep;
import laundry.model.MachineSnapshot;
import laundry.model.MachineType;
import laundry.model.SimulationEvent;
import laundry.model.StatisticsSnapshot;
import laundry.service.LaundrySimulation;

/**
 * End-to-end tests of the real concurrent simulation (no GUI). The tests use the same code as the
 * application. Only {@code timeScale} is reduced so 50-customer runs finish in a few seconds.
 */
class LaundrySimulationTest {

    private static final double FAST = 0.05;

    /** A finished run plus every event it published, in publication order. */
    private record Run(LaundrySimulation simulation, List<SimulationEvent> events) {
        StatisticsSnapshot stats() {
            return simulation.statistics();
        }

        long count(Predicate<SimulationEvent> filter) {
            return events.stream().filter(filter).count();
        }
    }

    private static Run runToEnd(SimulationConfig config) throws InterruptedException {
        LaundrySimulation simulation = new LaundrySimulation(config);
        List<SimulationEvent> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch finished = new CountDownLatch(1);
        simulation.events().addListener(events::add);
        simulation.onFinished(phase -> finished.countDown());
        simulation.start();
        assertTrue(finished.await(90, TimeUnit.SECONDS), "simulation did not finish");
        waitForThreadsToExit(simulation);
        return new Run(simulation, List.copyOf(events));
    }

    private static void waitForThreadsToExit(LaundrySimulation simulation) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!simulation.liveThreadNames().isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
    }

    // TEST 1, 9, 10, 15: normal run completes with correct statistics and nothing left occupied
    @Test
    void normalRunServesEveryCustomerExactlyOnce() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().timeScale(FAST).build());
        LaundrySimulation sim = run.simulation();
        StatisticsSnapshot stats = run.stats();

        assertEquals(LaundrySimulation.Phase.COMPLETED, sim.phase());
        assertEquals(50, stats.customersArrived());
        assertEquals(50, stats.customersServed());
        assertEquals(0, stats.unexpectedErrors());
        assertTrue(sim.customers().stream().allMatch(c -> c.state() == CustomerState.COMPLETED));

        // Served exactly once each, with no duplicate customers created by retries.
        Map<String, Long> servedEvents = new HashMap<>();
        run.events().stream().filter(e -> e.type() == EventType.SERVED)
                .forEach(e -> servedEvents.merge(e.subject(), 1L, Long::sum));
        assertEquals(50, servedEvents.size());
        assertTrue(servedEvents.values().stream().allMatch(n -> n == 1));
        Set<String> ids = new HashSet<>();
        sim.customers().forEach(c -> ids.add(c.id()));
        assertEquals(50, ids.size());

        assertCapacityRespected(stats);
        assertTrue(sim.allResourcesIdle(), "a machine is still occupied after completion");
        assertNoMachineSharedOrUsedWhileFailed(run.events());
        assertTrue(sim.liveThreadNames().isEmpty(), "threads still running: " + sim.liveThreadNames());
    }

    // TEST 10: the average is total time / served and matches the per-customer times
    @Test
    void averageTimeIsComputedFromRealCustomerTimes() throws Exception {
        SimulationConfig config = SimulationConfig.builder().timeScale(FAST).build();
        Run run = runToEnd(config);
        StatisticsSnapshot stats = run.stats();

        double meanOfCustomers = run.simulation().customers().stream()
                .mapToLong(CustomerSnapshot::totalTimeMs).average().orElseThrow();
        assertEquals(meanOfCustomers, stats.averageTotalTimeMs(), 5.0);

        long minimumPossibleMs = config.realMillis(config.washTime().minMs() + config.dryTime().minMs()
                + config.paymentTime().minMs());
        assertTrue(stats.averageTotalTimeMs() >= minimumPossibleMs,
                "average " + stats.averageTotalTimeMs() + " ms is below the minimum possible " + minimumPossibleMs);
        assertTrue(stats.averageTotalTimeMs() <= stats.elapsedMs());
    }

    // TEST 2, 3, 4, 14: everyone arrives at once, so every resource fills up but never overflows
    @Test
    void burstArrivalsSaturateEveryResourceWithoutExceedingCapacity() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().timeScale(FAST).maxArrivalGapMs(0)
                .washerFailureChance(0).kioskFailureChance(0).build());
        StatisticsSnapshot stats = run.stats();

        assertEquals(6, stats.maxWashersInUse(), "all 6 washers should have been busy at once");
        assertEquals(4, stats.maxDryersInUse(), "all 4 dryers should have been busy at once");
        assertEquals(2, stats.maxPaymentPointsInUse(), "both kiosks should have been busy at once");
        assertTrue(stats.maxWasherQueue() >= 40, "customers should have queued for washers");
        assertTrue(stats.averageWasherWaitMs() > 0, "everyone arrived at once, so washer waits must be > 0");
        assertEquals(50, stats.customersServed());
        assertNoMachineSharedOrUsedWhileFailed(run.events());
    }

    // TEST 5, 6, 7, 8: frequent failures are retried and never counted as successes
    @Test
    void failuresAreRetriedAndNeverCountedAsSuccess() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().timeScale(FAST)
                .washerFailureChance(0.3).kioskFailureChance(0.3).build());
        StatisticsSnapshot stats = run.stats();

        assertTrue(stats.washerFailures() > 0, "expected washer failures at a 30% failure rate");
        assertTrue(stats.paymentFailures() > 0, "expected kiosk failures at a 30% failure rate");
        assertEquals(stats.washerFailures() + stats.paymentFailures(), stats.retries());
        assertEquals(stats.washerFailures(), run.count(e -> e.type() == EventType.FAILURE && isWasher(e)));
        assertEquals(stats.paymentFailures(), run.count(e -> e.type() == EventType.FAILURE && isKiosk(e)));
        assertEquals(stats.retries(), run.count(e -> e.type() == EventType.RETRY));

        // Each customer completes exactly one wash and one payment, however many attempts failed.
        for (String id : customerIds(run)) {
            assertEquals(1, run.count(e -> e.subject().equals(id) && e.type() == EventType.RELEASED && isWasher(e)),
                    id + " completed washing more than once or never");
            assertEquals(1, run.count(e -> e.subject().equals(id) && e.type() == EventType.RELEASED && isKiosk(e)),
                    id + " paid more than once or never");
        }
        assertEquals(50, stats.customersServed());
        assertEquals(0, stats.unexpectedErrors());
        assertTrue(run.simulation().allResourcesIdle(), "a failed machine never came back");
        assertNoMachineSharedOrUsedWhileFailed(run.events());
    }

    // Per-machine counters, customer journeys and queue waits agree with the run's own statistics and log
    @Test
    void machineCountersJourneysAndWaitTimesMatchTheRun() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().timeScale(FAST)
                .washerFailureChance(0.3).kioskFailureChance(0.3).build());
        LaundrySimulation sim = run.simulation();
        StatisticsSnapshot stats = run.stats();

        List<MachineSnapshot> washers = sim.machines(MachineType.WASHER);
        List<MachineSnapshot> kiosks = sim.machines(MachineType.PAYMENT);
        assertEquals(50, washers.stream().mapToInt(MachineSnapshot::completedCycles).sum());
        assertEquals(50, sim.machines(MachineType.DRYER).stream().mapToInt(MachineSnapshot::completedCycles).sum());
        assertEquals(50, kiosks.stream().mapToInt(MachineSnapshot::completedCycles).sum());
        assertEquals(stats.washerFailures(), washers.stream().mapToInt(MachineSnapshot::failures).sum());
        assertEquals(stats.paymentFailures(), kiosks.stream().mapToInt(MachineSnapshot::failures).sum());
        assertTrue(washers.stream().allMatch(m -> m.busyMs() <= stats.elapsedMs()));

        for (int number = 1; number <= 50; number++) {
            String id = String.format("Customer-%02d", number);
            List<JourneyStep> journey = sim.journey(number);
            JourneyStep last = journey.get(journey.size() - 1);
            assertEquals(CustomerState.COMPLETED, last.state(), id + " did not finish");
            assertTrue(!last.ongoing());
            List<CustomerState> order = journey.stream().map(JourneyStep::state)
                    .filter(st -> st == CustomerState.WASHING || st == CustomerState.DRYING
                            || st == CustomerState.PAYING).distinct().toList();
            assertEquals(List.of(CustomerState.WASHING, CustomerState.DRYING, CustomerState.PAYING), order,
                    id + " visited the stages out of order");
            long washerFailureSteps = journey.stream().filter(st -> st.state() == CustomerState.WASHER_FAILURE).count();
            assertEquals(run.count(e -> e.subject().equals(id) && e.type() == EventType.FAILURE && isWasher(e)),
                    washerFailureSteps, id + " journey disagrees with the log");
        }

        assertTrue(stats.averageWasherWaitMs() >= 0 && stats.averageDryerWaitMs() >= 0
                && stats.averagePaymentWaitMs() >= 0);
    }

    @Test
    void reportContainsRequiredStatisticsEveryMachineAndEveryCustomer() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().timeScale(FAST).build());
        String report = laundry.report.RunReport.build(run.simulation());
        assertTrue(report.contains("Total customers served        : 50 / 50"));
        assertTrue(report.contains("Max concurrent washers in use"));
        for (String machine : List.of("Washer-06", "Dryer-04", "Kiosk-02")) {
            assertTrue(report.contains(machine), "report misses " + machine);
        }
        for (int number = 1; number <= 50; number++) {
            assertTrue(report.contains(String.format("Customer-%02d-Thread", number)));
        }
        assertTrue(report.contains("EVENT LOG (" + run.events().size() + " events)"));
    }

    // TEST 11: a simulation cannot be started twice
    @Test
    void startingTwiceIsRejected() {
        LaundrySimulation simulation = new LaundrySimulation(SimulationConfig.builder().timeScale(FAST).build());
        simulation.start();
        try {
            assertThrows(IllegalStateException.class, simulation::start);
        } finally {
            simulation.stop();
        }
    }

    // TEST 12: stop interrupts everything, releases every machine and leaves no thread behind
    @Test
    void stopReleasesResourcesAndLeavesNoThreads() throws Exception {
        LaundrySimulation simulation = new LaundrySimulation(SimulationConfig.builder().timeScale(0.2)
                .washerFailureChance(0.3).kioskFailureChance(0.3).build());
        simulation.start();
        Thread.sleep(3_000);
        assertTrue(simulation.statistics().washersInUse() > 0, "test should stop while washers are busy");

        simulation.stop();

        assertEquals(LaundrySimulation.Phase.STOPPED, simulation.phase());
        assertTrue(simulation.liveThreadNames().isEmpty(), "still alive: " + simulation.liveThreadNames());
        assertTrue(simulation.allResourcesIdle(), "machines left occupied: " + simulation.machines(MachineType.WASHER));
        assertTrue(simulation.customers().stream().allMatch(c -> c.state().isTerminal()));
        boolean customerThreadAlive = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> t.getName().startsWith("Customer-") && t.isAlive());
        assertTrue(!customerThreadAlive, "a customer thread survived stop()");
        assertTrue(simulation.customers().size() < 50, "stop should have prevented further arrivals");

        // Review finding: cycles cut short by Stop must not be counted as completed cycles.
        List<SimulationEvent> history = simulation.events().history();
        for (MachineType type : MachineType.values()) {
            for (MachineSnapshot machine : simulation.machines(type)) {
                long releasedInLog = history.stream().filter(e -> e.type() == EventType.RELEASED
                        && machine.name().equals(e.resource())).count();
                assertEquals(releasedInLog, machine.completedCycles(), machine.name() + " counted an interrupted cycle");
            }
        }
    }

    // TEST 16, 17, 18: bonus congested scenario
    @Test
    void congestedScenarioCallsOwnerWhenThirtyCustomersQueue() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().scenario(Scenario.CONGESTED).timeScale(FAST).build());
        StatisticsSnapshot stats = run.stats();
        List<SimulationEvent> events = run.events();

        assertEquals(0, run.count(e -> e.type() == EventType.ACQUIRED && isKiosk(e)), "a broken kiosk was used");
        assertEquals(30, run.simulation().ownerCalledAtQueueLength());
        assertTrue(stats.maxPaymentQueue() >= 30, "payment queue never reached 30");
        assertEquals(1, run.count(e -> e.type() == EventType.OWNER && e.message().contains("calling the owner")));

        int openedAt = indexOf(events, e -> e.type() == EventType.OWNER && e.message().contains("opened"));
        int firstCounterUse = indexOf(events, e -> e.type() == EventType.ACQUIRED
                && SimulationConfig.OWNER_COUNTER.equals(e.resource()));
        assertTrue(openedAt >= 0 && firstCounterUse > openedAt, "counter used before the owner opened it");

        assertEquals(50, stats.customersServed());
        assertEquals(1, stats.maxPaymentPointsInUse(), "only the owner's counter takes payments");
        assertEquals(0, stats.paymentFailures());
        assertTrue(run.simulation().allResourcesIdle());
        assertNoMachineSharedOrUsedWhileFailed(events);
    }

    // Review finding: with fewer customers than the call threshold the run used to hang at payment.
    @Test
    void smallCongestedRunStillCompletes() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().scenario(Scenario.CONGESTED).customerCount(10)
                .timeScale(FAST).build());
        assertEquals(LaundrySimulation.Phase.COMPLETED, run.simulation().phase());
        assertEquals(10, run.stats().customersServed());
        assertEquals(10, run.simulation().ownerCalledAtQueueLength());
    }

    // Extra scenario: machines break down for good; the run still serves everyone
    @Test
    void breakdownDayTakesPlannedMachinesOutOfOrderAndStillServesEveryone() throws Exception {
        Run run = runToEnd(SimulationConfig.builder().scenario(Scenario.BREAKDOWN).timeScale(FAST).build());
        LaundrySimulation sim = run.simulation();
        int planned = sim.plannedBreakdowns().size();
        assertTrue(planned == 2 || planned == 3, "one kiosk and one or two washers: " + planned);

        assertEquals(planned, run.count(e -> e.type() == EventType.BREAKDOWN));
        long broken = 0;
        for (MachineType type : MachineType.values()) {
            broken += sim.machines(type).stream().filter(m -> m.status() == laundry.model.MachineStatus.BROKEN_DOWN)
                    .count();
        }
        assertEquals(planned, broken);
        assertEquals(50, run.stats().customersServed());
        assertEquals(0, run.stats().unexpectedErrors());
        assertTrue(sim.allResourcesIdle());
        assertNoMachineSharedOrUsedWhileFailed(run.events());   // also checks nothing is used after breaking down
    }

    // Review finding: with very few machines a breakdown day must still leave one washer and one kiosk
    @Test
    void breakdownDayAlwaysLeavesAWasherAndAKioskWorking() throws Exception {
        SimulationConfig config = new SimulationConfig(Scenario.BREAKDOWN, 10, 1, 1, 1, 0,
                new laundry.config.DurationRange(400, 600), new laundry.config.DurationRange(300, 500),
                new laundry.config.DurationRange(100, 200), 0, 0, 100, 200, 600, 500, 30, 300,
                new laundry.config.DurationRange(0, 100), FAST);
        Run run = runToEnd(config);
        assertEquals(0, run.simulation().plannedBreakdowns().size(), "the only washer and kiosk must not break");
        assertEquals(10, run.stats().customersServed());
    }

    @Test
    void normalScenarioDoesNotInvolveTheOwner() throws Exception {
        LaundrySimulation simulation = new LaundrySimulation(SimulationConfig.standard());
        List<String> paymentPoints = simulation.machines(MachineType.PAYMENT).stream()
                .map(MachineSnapshot::name).toList();
        assertEquals(List.of("Kiosk-01", "Kiosk-02"), paymentPoints);
        assertEquals(laundry.model.OwnerStatus.NOT_NEEDED, simulation.ownerStatus());
    }

    @Test
    void invalidConfigurationIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder().customerCount(0).build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder().washerFailureChance(1.5).build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder().timeScale(0).build());
    }

    // --- helpers ---

    private static void assertCapacityRespected(StatisticsSnapshot stats) {
        assertTrue(stats.maxWashersInUse() <= 6, "washers over capacity: " + stats.maxWashersInUse());
        assertTrue(stats.maxDryersInUse() <= 4, "dryers over capacity: " + stats.maxDryersInUse());
        assertTrue(stats.maxPaymentPointsInUse() <= 2, "kiosks over capacity: " + stats.maxPaymentPointsInUse());
    }

    /**
     * Replays the log machine by machine. A machine must be free (and not failed) when acquired,
     * released only by its own occupant, and reset before it is used again.
     */
    private static void assertNoMachineSharedOrUsedWhileFailed(List<SimulationEvent> events) {
        Map<String, String> occupant = new HashMap<>();
        Set<String> failed = new HashSet<>();
        Set<String> brokenDown = new HashSet<>();
        for (SimulationEvent e : events) {
            String machine = e.resource();
            if (machine == null) {
                continue;
            }
            switch (e.type()) {
                case ACQUIRED -> {
                    assertNull(occupant.get(machine), e.subject() + " acquired " + machine
                            + " while " + occupant.get(machine) + " still had it");
                    assertTrue(!failed.contains(machine), e.subject() + " acquired " + machine + " while it was failed");
                    assertTrue(!brokenDown.contains(machine), e.subject() + " acquired " + machine + " after it broke down");
                    occupant.put(machine, e.subject());
                }
                case RELEASED -> assertEquals(e.subject(), occupant.remove(machine), "wrong customer released " + machine);
                case FAILURE -> {
                    assertEquals(e.subject(), occupant.remove(machine), "failure reported by non-occupant of " + machine);
                    failed.add(machine);
                }
                case MACHINE_RESET -> assertTrue(failed.remove(machine), machine + " reset without having failed");
                case BREAKDOWN -> {
                    assertNull(occupant.get(machine), machine + " broke down while " + occupant.get(machine) + " used it");
                    failed.remove(machine);
                    brokenDown.add(machine);
                }
                default -> { }
            }
        }
        if (!occupant.isEmpty()) {
            fail("machines never released: " + occupant);
        }
    }

    private static boolean isWasher(SimulationEvent e) {
        return e.resource() != null && e.resource().startsWith("Washer-");
    }

    private static boolean isKiosk(SimulationEvent e) {
        return e.resource() != null && e.resource().startsWith("Kiosk-");
    }

    private static Set<String> customerIds(Run run) {
        Set<String> ids = new HashSet<>();
        run.simulation().customers().forEach(c -> ids.add(c.id()));
        return ids;
    }

    private static int indexOf(List<SimulationEvent> events, Predicate<SimulationEvent> filter) {
        for (int i = 0; i < events.size(); i++) {
            if (filter.test(events.get(i))) {
                return i;
            }
        }
        return -1;
    }
}
