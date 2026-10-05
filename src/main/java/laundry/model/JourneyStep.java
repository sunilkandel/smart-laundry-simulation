package laundry.model;

/**
 * One step of a customer's journey, e.g. "waited 0.4 s for a washer" or "used Washer-03 for 4.9 s".
 *
 * @param startNanos monotonic time the step began (System.nanoTime)
 * @param durationMs how long the step lasted; for the current step, how long it has lasted so far
 * @param ongoing    true for the step the customer is in right now
 */
public record JourneyStep(CustomerState state, String resource, long startNanos, long durationMs, boolean ongoing) {
}
