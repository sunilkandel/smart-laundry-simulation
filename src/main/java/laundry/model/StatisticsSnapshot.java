package laundry.model;

/**
 * Point-in-time statistics. The first block holds the figures the assignment asks for; the rest
 * are diagnostics that help check the run.
 */
public record StatisticsSnapshot(
        int customersServed,
        double averageTotalTimeMs,
        int maxWashersInUse,
        int maxDryersInUse,
        // diagnostics
        int customersArrived,
        int customerCount,
        int maxPaymentPointsInUse,
        int washerFailures,
        int paymentFailures,
        int retries,
        int unexpectedErrors,
        int washersInUse,
        int dryersInUse,
        int paymentPointsInUse,
        int washerQueue,
        int dryerQueue,
        int paymentQueue,
        int maxWasherQueue,
        int maxDryerQueue,
        int maxPaymentQueue,
        double averageWasherWaitMs,
        double averageDryerWaitMs,
        double averagePaymentWaitMs,
        long elapsedMs) {
}
