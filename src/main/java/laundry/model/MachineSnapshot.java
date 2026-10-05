package laundry.model;

/**
 * Immutable copy of one machine's state, taken under the pool's lock so the fields are consistent.
 *
 * @param customerId      current user, or for a FAILED machine the customer whose cycle failed
 * @param progress        0..1 progress of the current cycle or reset, 0 when idle
 * @param remainingMs     real milliseconds left in the current cycle or reset
 * @param completedCycles cycles this machine finished normally
 * @param failures        cycles that ended because this machine failed
 * @param busyMs          total time a customer has been using this machine, including the current cycle
 * @param lastCustomerId  the customer who used it most recently before now, or null
 */
public record MachineSnapshot(
        String name,
        MachineType type,
        MachineStatus status,
        String customerId,
        double progress,
        long remainingMs,
        int completedCycles,
        int failures,
        long busyMs,
        String lastCustomerId) {
}
