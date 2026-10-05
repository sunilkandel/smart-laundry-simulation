package laundry;

import java.util.concurrent.CountDownLatch;

import laundry.config.SimulationConfig;
import laundry.model.StatisticsSnapshot;
import laundry.service.LaundrySimulation;
import laundry.util.TimeFormat;

/**
 * Runs the simulation without the GUI and prints every event to the console.
 *
 * <pre>
 *   java -cp target/classes laundry.ConsoleRunner            (normal day)
 *   java -cp target/classes laundry.ConsoleRunner congested  (bonus scenario)
 * </pre>
 */
public final class ConsoleRunner {

    private ConsoleRunner() {
    }

    public static void main(String[] args) throws InterruptedException {
        boolean congested = args.length > 0 && args[0].equalsIgnoreCase("congested");
        SimulationConfig config = congested ? SimulationConfig.congested() : SimulationConfig.standard();

        LaundrySimulation simulation = new LaundrySimulation(config);
        CountDownLatch finished = new CountDownLatch(1);
        simulation.events().addListener(event -> System.out.println(event.toLogLine()));
        // The report is printed by whichever thread ends the run. On Ctrl+C that is the shutdown hook,
        // and the JVM may halt as soon as the hook returns, before main could print anything.
        simulation.onFinished(phase -> {
            printReport(simulation);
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
