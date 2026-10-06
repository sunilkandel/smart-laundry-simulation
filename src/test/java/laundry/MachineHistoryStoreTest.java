package laundry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import laundry.history.MachineHistoryStore;
import laundry.history.MachineLifetime;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;

class MachineHistoryStoreTest {

    private static MachineSnapshot washer(int served, int failures, long busyMs, MachineStatus status) {
        return new MachineSnapshot("Washer-01", MachineType.WASHER, status, null, 0, 0, served, failures, busyMs,
                null, 0, List.of(), false, 0);
    }

    @Test
    void totalsAddUpAcrossRunsAndSurviveReloading(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("data/machine-history.properties");
        MachineHistoryStore store = MachineHistoryStore.load(file);
        LocalDate day = LocalDate.of(2026, 10, 6);
        store.addRun(List.of(washer(10, 1, 50_000, MachineStatus.AVAILABLE)), 50, day);
        store.addRun(List.of(washer(7, 0, 40_000, MachineStatus.BROKEN_DOWN)), 50, day.plusDays(1));
        store.save();

        MachineHistoryStore reloaded = MachineHistoryStore.load(file);
        MachineLifetime washer = reloaded.lifetime("Washer-01");
        assertEquals(new MachineLifetime(17, 1, 1, 90_000, 2, day), washer);
        assertEquals(2, reloaded.runs());
        assertEquals(100, reloaded.customersServed());
        assertEquals(MachineLifetime.NONE, reloaded.lifetime("Dryer-01"));
    }

    @Test
    void twoProgramsSharingTheFileNeverLoseEachOthersRuns(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("machine-history.properties");
        LocalDate day = LocalDate.of(2026, 10, 6);
        MachineHistoryStore gui = MachineHistoryStore.load(file);       // opened first
        MachineHistoryStore console = MachineHistoryStore.load(file);
        console.addRun(List.of(washer(5, 0, 10_000, MachineStatus.AVAILABLE)), 50, day);
        console.save();
        gui.addRun(List.of(washer(3, 1, 8_000, MachineStatus.AVAILABLE)), 50, day);
        gui.save();                                                      // must merge, not overwrite

        MachineHistoryStore reloaded = MachineHistoryStore.load(file);
        assertEquals(2, reloaded.runs());
        assertEquals(8, reloaded.lifetime("Washer-01").customersServed());
        assertEquals(8, gui.lifetime("Washer-01").customersServed(), "the GUI should now see both runs");
    }

    @Test
    void damagedFileDoesNotStopTheProgram(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("machine-history.properties");
        Files.writeString(file, "runs=abc\nmachine.Washer-01.served=xyz\nmachine.Washer-01.firstUsed=not-a-date\n");
        MachineHistoryStore store = MachineHistoryStore.load(file);
        assertEquals(0, store.runs());
        assertEquals(0, store.lifetime("Washer-01").customersServed());
    }
}
