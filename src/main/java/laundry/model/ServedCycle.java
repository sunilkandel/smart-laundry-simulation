package laundry.model;

/** One cycle a machine ran for a customer, kept for the machine's recent history. */
public record ServedCycle(String customerId, long durationMs, boolean failed) {
}
