package laundry.model;

/** Immutable view of one customer for the UI table. */
public record CustomerSnapshot(
        int number,
        String id,
        String threadName,
        CustomerState state,
        String resource,
        long timeInStateMs,
        long totalTimeMs) {
}
