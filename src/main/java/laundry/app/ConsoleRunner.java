package laundry.app;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import laundry.config.SimulationConfig;
import laundry.model.SimulationEvent;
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

    public static void main(String[] args) throws InterruptedException {
        List<String> options = List.of(args);
        boolean congested = options.contains("congested");
        boolean saveReport = options.contains("--save-report");
        SimulationConfig config = congested ? SimulationConfig.congested() : SimulationConfig.standard();

        LaundrySimulation simulation = new LaundrySimulation(config);
        CountDownLatch finished = new CountDownLatch(1);
        List<SimulationEvent> events = Collections.synchronizedList(new ArrayList<>());
        simulation.events().addListener(event -> System.out.println(event.toLogLine()));
        simulation.events().addListener(events::add);
        // The report is printed by whichever thread ends the run. On Ctrl+C that is the shutdown hook,
        // and the JVM may halt as soon as the hook returns, before main could print anything.
        simulation.onFinished(phase -> {
            printReport(simulation);
            if (saveReport) {
                saveReport(simulation, events);
            }
            finished.countDown();
        });
        // Ctrl+C stops the threads cleanly instead of killing them in the middle of a cycle.
        Thread shutdownHook = new Thread(simulation::stop, "Shutdown-Hook");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        simulation.start();
        finished.await();
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException shutdownInProgress) {
            // Ctrl+C: the hook is already running and has printed the report.
        }
    }

    private static void saveReport(LaundrySimulation simulation, List<SimulationEvent> events) {
        try {
            Path file = ReportExporter.reportsDirectory()
                    .resolve(ReportExporter.defaultFileName(simulation.config().scenario()));
            List<SimulationEvent> copy;
            synchronized (events) {
                copy = List.copyOf(events);
            }
            System.out.println("Report saved to " + ReportExporter.write(file, RunReport.build(simulation, copy)));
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
