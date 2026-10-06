package laundry.history;

import java.time.LocalDate;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;

/**
 * All-time totals for one machine, over every run ever recorded on this computer.
 *
 * @param firstUsed day the machine was first recorded, or null if it never has been
 */
public record MachineLifetime(int customersServed, int failedCycles, int breakdowns, long busyMs, int runs,
                              LocalDate firstUsed) {

    public static final MachineLifetime NONE = new MachineLifetime(0, 0, 0, 0, 0, null);

    /** These totals plus one more run, as described by the machine's state at the end of that run. */
    public MachineLifetime plus(MachineSnapshot run, LocalDate day) {
        return plus(new MachineLifetime(run.completedCycles(), run.failures(),
                run.status() == MachineStatus.BROKEN_DOWN ? 1 : 0, run.busyMs(), 1, day));
    }

    /** Both sets of totals added together (used to merge unsaved runs into what is on disk). */
    public MachineLifetime plus(MachineLifetime other) {
        LocalDate first = firstUsed == null ? other.firstUsed
                : other.firstUsed == null || firstUsed.isBefore(other.firstUsed) ? firstUsed : other.firstUsed;
        return new MachineLifetime(customersServed + other.customersServed, failedCycles + other.failedCycles,
                breakdowns + other.breakdowns, busyMs + other.busyMs, runs + other.runs, first);
    }
}
