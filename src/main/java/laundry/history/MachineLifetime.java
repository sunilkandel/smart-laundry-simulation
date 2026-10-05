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
        return new MachineLifetime(
                customersServed + run.completedCycles(),
                failedCycles + run.failures(),
                breakdowns + (run.status() == MachineStatus.BROKEN_DOWN ? 1 : 0),
                busyMs + run.busyMs(),
                runs + 1,
                firstUsed == null ? day : firstUsed);
    }
}
