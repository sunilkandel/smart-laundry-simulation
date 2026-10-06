package laundry.history;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;

import laundry.model.MachineSnapshot;

/**
 * Keeps every machine's all-time totals in a small text file ({@code data/machine-history.properties}),
 * so they survive closing the program.
 *
 * <p>Several programs can share the file (the GUI and the console runner), so a save never just
 * overwrites it: it re-reads the file under a file lock, adds only the runs this program has not
 * saved yet, and writes the result through a temporary file and an atomic move.
 *
 * <p>Thread safety: the UI thread reads totals and adds finished runs while a background thread
 * saves. In-memory state is guarded by the store's monitor and only held for quick updates; the slow
 * disk work runs under a separate {@code saveLock}, so a save never blocks the UI thread's reads.
 */
public final class MachineHistoryStore {

    public static final Path DEFAULT_FILE = Path.of("data", "machine-history.properties");
    private static final Logger LOGGER = Logger.getLogger(MachineHistoryStore.class.getName());

    /** A set of totals: per machine, plus run and customer counts. Immutable once built. */
    private record Totals(Map<String, MachineLifetime> machines, int runs, long customers) {
        static final Totals EMPTY = new Totals(Map.of(), 0, 0);

        Totals plus(Totals other) {
            Map<String, MachineLifetime> merged = new HashMap<>(machines);
            other.machines.forEach((name, t) -> merged.merge(name, t, MachineLifetime::plus));
            return new Totals(Map.copyOf(merged), runs + other.runs, customers + other.customers);
        }
    }

    private final Path file;
    private final ReentrantLock saveLock = new ReentrantLock();
    private Totals saved;     // guarded by this: what is on disk, as far as this program knows
    private Totals unsaved;   // guarded by this: runs added here but not yet written

    private MachineHistoryStore(Path file, Totals saved) {
        this.file = file;
        this.saved = saved;
        this.unsaved = Totals.EMPTY;
    }

    /** Loads the history; a missing file means no history yet, and unreadable entries are skipped. */
    public static MachineHistoryStore load(Path file) {
        return new MachineHistoryStore(file, read(file));
    }

    public synchronized MachineLifetime lifetime(String machine) {
        MachineLifetime onDisk = saved.machines().getOrDefault(machine, MachineLifetime.NONE);
        MachineLifetime pending = unsaved.machines().get(machine);
        return pending == null ? onDisk : onDisk.plus(pending);
    }

    public synchronized int runs() {
        return saved.runs() + unsaved.runs();
    }

    public synchronized long customersServed() {
        return saved.customers() + unsaved.customers();
    }

    /** Adds one finished run in memory (fast; call {@link #save()} to write it to the file). */
    public synchronized void addRun(List<MachineSnapshot> machines, int customersServedThisRun, LocalDate day) {
        Map<String, MachineLifetime> run = new HashMap<>();
        for (MachineSnapshot machine : machines) {
            run.put(machine.name(), MachineLifetime.NONE.plus(machine, day));
        }
        unsaved = unsaved.plus(new Totals(Map.copyOf(run), 1, customersServedThisRun));
    }

    /**
     * Merges the unsaved runs into the file. Slow (disk), so the UI calls it off the JavaFX thread.
     * If writing fails, the runs stay unsaved and the next save tries again.
     */
    public void save() throws IOException {
        saveLock.lock();
        try {
            Totals pending;
            synchronized (this) {
                pending = unsaved;
                unsaved = Totals.EMPTY;
            }
            if (pending.runs() == 0) {
                return;
            }
            Totals merged;
            try {
                merged = mergeIntoFile(pending);
            } catch (IOException | RuntimeException e) {
                synchronized (this) {
                    unsaved = pending.plus(unsaved);   // keep them for the next attempt
                }
                throw e;
            }
            synchronized (this) {
                saved = merged;
            }
        } finally {
            saveLock.unlock();
        }
    }

    /** Re-reads the file under an OS file lock, adds {@code pending} and writes it back. */
    private Totals mergeIntoFile(Totals pending) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path lockFile = parent.resolve(file.getFileName() + ".lock");
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            Totals merged = read(file).plus(pending);
            write(merged, parent);
            return merged;
        }
    }

    private void write(Totals totals, Path parent) throws IOException {
        Properties props = new Properties();
        props.setProperty("runs", String.valueOf(totals.runs()));
        props.setProperty("customers.served", String.valueOf(totals.customers()));
        totals.machines().forEach((name, t) -> {
            String prefix = "machine." + name + ".";
            props.setProperty(prefix + "served", String.valueOf(t.customersServed()));
            props.setProperty(prefix + "failures", String.valueOf(t.failedCycles()));
            props.setProperty(prefix + "breakdowns", String.valueOf(t.breakdowns()));
            props.setProperty(prefix + "busyMs", String.valueOf(t.busyMs()));
            props.setProperty(prefix + "runs", String.valueOf(t.runs()));
            if (t.firstUsed() != null) {
                props.setProperty(prefix + "firstUsed", t.firstUsed().toString());
            }
        });
        Path temp = Files.createTempFile(parent, "machine-history", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                props.store(out, "Smart Laundry Facility - all-time machine totals (written by the program)");
            }
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);   // only left behind if the move failed
        }
    }

    private static Totals read(Path file) {
        if (!Files.exists(file)) {
            return Totals.EMPTY;
        }
        Properties props = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(in);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not read machine history " + file + "; treating it as empty", e);
            return Totals.EMPTY;
        }
        Map<String, MachineLifetime> machines = new HashMap<>();
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("machine.") && key.endsWith(".served")) {
                String name = key.substring("machine.".length(), key.length() - ".served".length());
                String prefix = "machine." + name + ".";
                machines.put(name, new MachineLifetime(
                        intValue(props, prefix + "served"), intValue(props, prefix + "failures"),
                        intValue(props, prefix + "breakdowns"), longValue(props, prefix + "busyMs"),
                        intValue(props, prefix + "runs"), dateValue(props, prefix + "firstUsed")));
            }
        }
        return new Totals(Map.copyOf(machines), intValue(props, "runs"), longValue(props, "customers.served"));
    }

    private static int intValue(Properties props, String key) {
        return (int) longValue(props, key);
    }

    private static long longValue(Properties props, String key) {
        try {
            return Long.parseLong(props.getProperty(key, "0").trim());
        } catch (NumberFormatException e) {
            LOGGER.warning("Ignoring bad value for " + key + " in machine history");
            return 0;
        }
    }

    private static LocalDate dateValue(Properties props, String key) {
        String text = props.getProperty(key);
        try {
            return text == null ? null : LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
