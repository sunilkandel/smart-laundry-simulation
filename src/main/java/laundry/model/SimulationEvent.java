package laundry.model;

import java.time.LocalTime;

import laundry.util.TimeFormat;

/**
 * One immutable log entry. {@code elapsedMs} is the simulation clock (time since Start);
 * {@code wallTime} is the computer's clock and is kept only for display.
 *
 * @param subject  who the event is about, e.g. {@code Customer-03}, {@code Owner} or {@code System}
 * @param thread   name of the thread that actually produced the event
 * @param resource machine involved, or {@code null}
 */
public record SimulationEvent(
        long elapsedMs,
        LocalTime wallTime,
        String subject,
        String thread,
        EventType type,
        String resource,
        String message) {

    /** Console format: {@code [00:04.292] [Customer-03] [Customer-03-Thread] Acquired Washer-02 ...}. */
    public String toLogLine() {
        return "[" + TimeFormat.clock(elapsedMs) + "] [" + subject + "] [" + thread + "] " + message;
    }
}
