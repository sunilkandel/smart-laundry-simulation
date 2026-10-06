package laundry.app;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import laundry.config.Scenario;
import laundry.config.SimulationConfig;
import laundry.history.MachineHistoryStore;
import laundry.model.MachineSnapshot;
import laundry.model.MachineType;
import laundry.model.StatisticsSnapshot;
import laundry.report.ReportExporter;
import laundry.report.RunReport;
import laundry.service.LaundrySimulation;
import laundry.util.TimeFormat;

/**
 * Runs the simulation without the GUI and prints every event to the console.
 *
 * <pre>
 *   java -cp target/classes laundry.app.ConsoleRunner                          (normal day)
 *   java -cp target/classes laundry.app.ConsoleRunner congested                (bonus scenario)
 *   java -cp target/classes laundry.app.ConsoleRunner congested --save-report  (also writes reports/...)
 * </pre>
 */
public final class ConsoleRunner {

    private ConsoleRunner() {
    }

    private static final String USAGE =
            "Usage: ConsoleRunner [normal|congested|breakdown] [--save-report]";
    /** How long the shutdown hook waits for the final report to be printed and saved. */
    private static final long REPORT_GRACE_SECONDS = 10;

    public static void main(String[] args) throws InterruptedException {
        Scenario scenario = Scenario.NORMAL;
        boolean saveReport = false;
        for (String arg : args) {
            switch (arg.toLowerCase()) {
                case "normal" -> scenario = Scenario.NORMAL;
                case "congested" -> scenario = Scenario.CONGESTED;
                case "breakdown" -> scenario = Scenario.BREAKDOWN;
                case "--save-report" -> saveReport = true;
                default -> {
                    // Reject typos instead of silently running something else.
                    System.err.println("Unknown argument: " + arg);
                    System.err.println(USAGE);
                    System.exit(2);
                }
            }
        }
        SimulationConfig config = SimulationConfig.of(scenario);
        boolean save = saveReport;

        LaundrySimulation simulation = new LaundrySimulation(config);
        CountDownLatch finished = new CountDownLatch(1);
        simulation.events().addListener(event -> System.out.println(event.toLogLine()));
        // The report is produced by whichever thread ends the run (the monitor, or the shutdown hook on Ctrl+C).
        simulation.onFinished(phase -> {
            printReport(simulation);
            recordHistory(simulation);
            if (save) {
                saveReport(simulation);
            }
            finished.countDown();
        });
        // Ctrl+C stops the threads cleanly. The hook then waits for the report, because the JVM halts as
        // soon as the hook returns, which could otherwise cut off a report that is still being written.
        Thread shutdownHook = new Thread(() -> {
            simulation.stop();
            try {
                finished.await(REPORT_GRACE_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "Shutdown-Hook");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        simulation.start();
        finished.await();
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException shutdownInProgress) {
            // Ctrl+C: the hook is already running and waits for the report.
        }
    }

    /** Adds this run to the all-time machine history shared with the GUI (data/machine-history.properties). */
    private static void recordHistory(LaundrySimulation simulation) {
        MachineHistoryStore history = MachineHistoryStore.load(MachineHistoryStore.DEFAULT_FILE);
        List<MachineSnapshot> machines = new ArrayList<>();
        for (MachineType type : MachineType.values()) {
            machines.addAll(simulation.machines(type));
        }
        history.addRun(machines, simulation.statistics().customersServed(), LocalDate.now());
        try {
            history.save();
        } catch (IOException e) {
            System.err.println("Could not save the machine history: " + e.getMessage());
        }
    }

    private static void saveReport(LaundrySimulation simulation) {
        try {
            Path file = ReportExporter.reportsDirectory()
                    .resolve(ReportExporter.defaultFileName(simulation.config().scenario()));
            System.out.println("Report saved to " + ReportExporter.write(file, RunReport.build(simulation)));
        } catch (IOException e) {
            System.err.println("Could not save the report: " + e.getMessage());
        }
    }

    private static void printReport(LaundrySimulation simulation) {
        StatisticsSnapshot s = simulation.statistics();
        System.out.println();
        System.out.println("================ FINAL STATISTICS ================");
        System.out.printf("Scenario                     : %s%n", simulation.config().scenario().label());
        System.out.printf("Outcome                      : %s after %s%n", simulation.phase(),
                TimeFormat.shortClock(s.elapsedMs()));
        System.out.printf("Total customers served       : %d / %d%n", s.customersServed(), s.customerCount());
        System.out.printf("Average total time / customer: %.2f s%n", s.averageTotalTimeMs() / 1000);
        System.out.printf("Max concurrent washers in use: %d / %d%n", s.maxWashersInUse(),
                simulation.config().washerCount());
        System.out.printf("Max concurrent dryers in use : %d / %d%n", s.maxDryersInUse(),
                simulation.config().dryerCount());
        System.out.println("--------------------------------------------------");
        System.out.printf("Max payment points in use    : %d%n", s.maxPaymentPointsInUse());
        System.out.printf("Washer failures              : %d%n", s.washerFailures());
        System.out.printf("Payment kiosk failures       : %d%n", s.paymentFailures());
        System.out.printf("Retries                      : %d%n", s.retries());
        System.out.printf("Longest queues (W / D / P)   : %d / %d / %d%n", s.maxWasherQueue(), s.maxDryerQueue(),
                s.maxPaymentQueue());
        if (simulation.config().kiosksOutOfService()) {
            System.out.printf("Owner called at queue length : %d%n", simulation.ownerCalledAtQueueLength());
        }
        System.out.printf("Unexpected errors            : %d%n", s.unexpectedErrors());
        System.out.printf("All machines idle at the end : %s%n", simulation.allResourcesIdle() ? "yes" : "NO");
        System.out.println("==================================================");
    }
}
