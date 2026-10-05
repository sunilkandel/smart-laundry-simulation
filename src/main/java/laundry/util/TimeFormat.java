package laundry.util;

/** Formats durations for logs and the UI. */
public final class TimeFormat {

    private TimeFormat() {
    }

    /** {@code mm:ss.SSS}, used for the simulation clock in log lines. */
    public static String clock(long millis) {
        long minutes = millis / 60_000;
        long seconds = (millis / 1_000) % 60;
        return String.format("%02d:%02d.%03d", minutes, seconds, millis % 1_000);
    }

    /** {@code mm:ss.t}, used for the elapsed-time display. */
    public static String shortClock(long millis) {
        long minutes = millis / 60_000;
        long seconds = (millis / 1_000) % 60;
        return String.format("%02d:%02d.%d", minutes, seconds, (millis % 1_000) / 100);
    }

    /** Long durations for all-time totals: {@code 45.2 s}, {@code 52 min 10 s}, {@code 3 h 05 min}. */
    public static String duration(long millis) {
        if (millis < 60_000) {
            return seconds(millis);
        }
        long totalSeconds = millis / 1_000;
        long hours = totalSeconds / 3_600;
        long minutes = (totalSeconds % 3_600) / 60;
        return hours > 0 ? String.format("%d h %02d min", hours, minutes)
                : String.format("%d min %02d s", minutes, totalSeconds % 60);
    }

    /** {@code 4.2 s}. */
    public static String seconds(double millis) {
        return String.format("%.1f s", millis / 1_000.0);
    }
}
