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

    /** {@code 4.2 s}. */
    public static String seconds(double millis) {
        return String.format("%.1f s", millis / 1_000.0);
    }
}
