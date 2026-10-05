package laundry.model;

/**
 * Immutable copy of one machine's state, taken under the pool's lock so the fields are consistent.
 *
 * @param customerId   current user, or for a FAILED machine the customer whose cycle failed
 * @param progress     0..1 progress of the current cycle or reset, 0 when idle
 * @param remainingMs  real milliseconds left in the current cycle or reset
 */
public record MachineSnapshot(
        String name,
        MachineType type,
        MachineStatus status,
        String customerId,
        double progress,
        long remainingMs) {
}
