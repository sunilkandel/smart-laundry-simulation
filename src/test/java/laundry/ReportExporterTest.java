package laundry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import laundry.config.Scenario;
import laundry.report.ReportExporter;

class ReportExporterTest {

    @Test
    void writesIntoMissingFoldersAndNamesFilesByScenario(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("nested/reports").resolve(ReportExporter.defaultFileName(Scenario.CONGESTED));
        ReportExporter.write(file, "hello");
        assertEquals("hello", Files.readString(file));
        assertTrue(file.getFileName().toString().matches("laundry-report-\\d{4}-\\d{2}-\\d{2}_\\d{6}-congested\\.txt"));
    }
}
