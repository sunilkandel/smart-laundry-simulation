package laundry.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import laundry.config.Scenario;

/**
 * Where exported run reports go. All reports are kept together in a {@code reports/} folder next
 * to where the program is started, named by date, time and scenario, e.g.
 * {@code reports/laundry-report-2026-10-05_231502-normal.txt}.
 */
public final class ReportExporter {

    public static final Path REPORTS_DIRECTORY = Path.of("reports");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");

    private ReportExporter() {
    }

    /** The reports folder, created if it does not exist yet. */
    public static Path reportsDirectory() throws IOException {
        return Files.createDirectories(REPORTS_DIRECTORY.toAbsolutePath());
    }

    public static String defaultFileName(Scenario scenario) {
        return "laundry-report-" + LocalDateTime.now().format(STAMP) + "-" + scenario.name().toLowerCase() + ".txt";
    }

    /** Writes the report, creating parent folders if needed, and returns the written file. */
    public static Path write(Path file, String report) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        return Files.writeString(file, report, StandardCharsets.UTF_8);
    }
}
