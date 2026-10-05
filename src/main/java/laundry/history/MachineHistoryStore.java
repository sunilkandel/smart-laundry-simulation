package laundry.history;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

import laundry.model.MachineSnapshot;

/**
 * Keeps every machine's all-time totals in a small text file ({@code data/machine-history.properties}),
 * so they survive closing the program.
 *
 * <p>Thread safety: the UI thread reads totals and adds finished runs, and a background thread writes
 * the file, so every method is {@code synchronized} on the store. The file is written to a temporary
 * file first and then moved over the old one, so a crash mid-write never leaves a half-written history.
 */
public final class MachineHistoryStore {

    public static final Path DEFAULT_FILE = Path.of("data", "machine-history.properties");
    private static final Logger LOGGER = Logger.getLogger(MachineHistoryStore.class.getName());

    private final Path file;
    private final Map<String, MachineLifetime> totals = new HashMap<>();   // guarded by this
    private int runs;                                                      // guarded by this
    private long customersServed;                                          // guarded by this

    private MachineHistoryStore(Path file) {
        this.file = file;
    }

    /** Loads the history; a missing file means no history yet, and unreadable entries are skipped. */
    public static MachineHistoryStore load(Path file) {
        MachineHistoryStore store = new MachineHistoryStore(file);
        if (!Files.exists(file)) {
            return store;
        }
        Properties props = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(in);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not read machine history " + file + "; starting a new one", e);
            return store;
        }
        store.runs = intValue(props, "runs");
        store.customersServed = longValue(props, "customers.served");
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("machine.") && key.endsWith(".served")) {
                String name = key.substring("machine.".length(), key.length() - ".served".length());
                String prefix = "machine." + name + ".";
                store.totals.put(name, new MachineLifetime(
                        intValue(props, prefix + "served"), intValue(props, prefix + "failures"),
                        intValue(props, prefix + "breakdowns"), longValue(props, prefix + "busyMs"),
                        intValue(props, prefix + "runs"), dateValue(props, prefix + "firstUsed")));
            }
        }
        return store;
    }

    public synchronized MachineLifetime lifetime(String machine) {
        return totals.getOrDefault(machine, MachineLifetime.NONE);
    }

    public synchronized int runs() {
        return runs;
    }

    public synchronized long customersServed() {
        return customersServed;
    }

    /** Adds one finished run to the totals in memory (fast; call {@link #save()} to write the file). */
    public synchronized void addRun(List<MachineSnapshot> machines, int customersServedThisRun, LocalDate day) {
        for (MachineSnapshot machine : machines) {
            totals.put(machine.name(), lifetime(machine.name()).plus(machine, day));
        }
        runs++;
        customersServed += customersServedThisRun;
    }

    /** Writes the totals to the file. Slow (disk), so the UI calls it off the JavaFX thread. */
    public synchronized void save() throws IOException {
        Properties props = new Properties();
        props.setProperty("runs", String.valueOf(runs));
        props.setProperty("customers.served", String.valueOf(customersServed));
        totals.forEach((name, t) -> {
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
        Path parent = file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, "machine-history", ".tmp");
        try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            props.store(out, "Smart Laundry Facility - all-time machine totals (written by the program)");
        }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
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
