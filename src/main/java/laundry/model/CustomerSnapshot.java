package laundry.model;

/**
 * Immutable view of one customer for the UI.
 *
 * @param finishedNanos System.nanoTime() when the customer completed or was stopped, 0 while still inside
 */
public record CustomerSnapshot(
        int number,
        String id,
        String threadName,
        CustomerState state,
        String resource,
        long timeInStateMs,
        long totalTimeMs,
        long finishedNanos) {
}
