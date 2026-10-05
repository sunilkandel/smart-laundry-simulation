package laundry.report;

import laundry.service.LaundrySimulation;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;
import laundry.model.JourneyStep;
import laundry.model.MachineSnapshot;
import laundry.model.MachineType;
import laundry.model.SimulationEvent;
import laundry.model.StatisticsSnapshot;
import laundry.util.TimeFormat;

/**
 * Plain-text report of one run: settings, final statistics, per-machine usage, per-customer
 * summary and the full event log. Built only from the simulation's own snapshots and events.
 */
public final class RunReport {

    private RunReport() {
    }

    public static String build(LaundrySimulation sim) {
        List<SimulationEvent> events = sim.events().history();
        SimulationConfig c = sim.config();
        StatisticsSnapshot s = sim.statistics();
        StringBuilder out = new StringBuilder();
        line(out, "SMART LAUNDRY FACILITY SIMULATION - RUN REPORT");
        line(out, "Generated " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        line(out, "");
        line(out, "Scenario            : " + c.scenario().label());
        line(out, "Outcome             : " + sim.phase() + " after " + TimeFormat.shortClock(s.elapsedMs()));
        line(out, String.format("Facility            : %d washers, %d dryers, %d kiosks, %d customers",
                c.washerCount(), c.dryerCount(), c.kioskCount(), c.customerCount()));
        line(out, "Timings             : arrival gap 0-" + c.maxArrivalGapMs() / 1000 + " s, wash " + c.washTime()
                + ", dry " + c.dryTime() + ", pay " + c.paymentTime());
        line(out, String.format("Failures            : washer %.0f%% (reset %s, customer retries after %s), kiosk %.0f%%"
                        + " (reset %s, customer retries after %s)",
                c.washerFailureChance() * 100, sec(c.washerResetMs()), sec(c.washerRetryDelayMs()),
                c.kioskFailureChance() * 100, sec(c.kioskResetMs()), sec(c.paymentRetryDelayMs())));
        line(out, "");
        line(out, "REQUIRED STATISTICS");
        line(out, String.format("  Total customers served        : %d / %d", s.customersServed(), s.customerCount()));
        line(out, String.format("  Average total time / customer : %.2f s", s.averageTotalTimeMs() / 1000));
        line(out, String.format("  Max concurrent washers in use : %d / %d", s.maxWashersInUse(), c.washerCount()));
        line(out, String.format("  Max concurrent dryers in use  : %d / %d", s.maxDryersInUse(), c.dryerCount()));
        line(out, "");
        line(out, "OTHER STATISTICS");
        line(out, String.format("  Washer failures / kiosk failures / retries : %d / %d / %d",
                s.washerFailures(), s.paymentFailures(), s.retries()));
        line(out, String.format("  Average queue wait (washer / dryer / pay)  : %.2f s / %.2f s / %.2f s",
                s.averageWasherWaitMs() / 1000, s.averageDryerWaitMs() / 1000, s.averagePaymentWaitMs() / 1000));
        line(out, String.format("  Longest queue (washer / dryer / pay)       : %d / %d / %d",
                s.maxWasherQueue(), s.maxDryerQueue(), s.maxPaymentQueue()));
        if (c.kiosksOutOfService()) {
            line(out, "  Owner called at payment queue length       : " + sim.ownerCalledAtQueueLength());
        }
        line(out, "  All machines idle at the end               : " + (sim.allResourcesIdle() ? "yes" : "NO"));
        line(out, "  Unexpected errors                          : " + s.unexpectedErrors());
        line(out, "");
        line(out, "MACHINES");
        line(out, String.format("  %-14s %8s %9s %10s %7s", "Machine", "Cycles", "Failures", "Busy time", "Busy %"));
        for (MachineType type : MachineType.values()) {
            for (MachineSnapshot m : sim.machines(type)) {
                long percent = s.elapsedMs() == 0 ? 0 : Math.round(100.0 * m.busyMs() / s.elapsedMs());
                line(out, String.format("  %-14s %8d %9d %10s %6d%%", m.name(), m.completedCycles(), m.failures(),
                        TimeFormat.seconds(m.busyMs()), percent));
            }
        }
        line(out, "");
        line(out, "CUSTOMERS");
        line(out, String.format("  %-12s %-20s %-10s %9s %9s %8s", "Customer", "Thread", "Final", "Arrived",
                "Total", "Retries"));
        for (CustomerSnapshot cs : sim.customers()) {
            List<JourneyStep> journey = sim.journey(cs.number());
            long retries = journey.stream().filter(st -> st.state().name().endsWith("_FAILURE")).count();
            long arrivedAt = journey.isEmpty() ? 0 : sim.simulationMillisAt(journey.get(0).startNanos());
            line(out, String.format("  %-12s %-20s %-10s %9s %9s %8d", cs.id(), cs.threadName(), cs.state().label(),
                    TimeFormat.clock(arrivedAt), TimeFormat.seconds(cs.totalTimeMs()), retries));
        }
        line(out, "");
        line(out, "EVENT LOG (" + events.size() + " events)");
        for (SimulationEvent event : events) {
            line(out, event.toLogLine());
        }
        return out.toString();
    }

    private static String sec(long ms) {
        return TimeFormat.seconds(ms);
    }

    private static void line(StringBuilder out, String text) {
        out.append(text).append(System.lineSeparator());
    }
}
