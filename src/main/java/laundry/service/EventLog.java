package laundry.service;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import laundry.model.Customer;
import laundry.model.EventType;
import laundry.model.SimulationEvent;

/**
 * Central event log: every significant action is published here instead of scattered println calls.
 *
 * <p>Events are published synchronously on the thread doing the work, so the recorded thread name
 * is the one that really acted. Listeners must be quick and thread-safe. The console listener
 * prints a line; the JavaFX listener only adds to a concurrent queue and never touches controls
 * from a simulation thread.
 */
public final class EventLog {

    private static final Logger LOGGER = Logger.getLogger(EventLog.class.getName());

    // Copy-on-write: listeners are rarely added, but every customer thread iterates over them.
    private final List<Consumer<SimulationEvent>> listeners = new CopyOnWriteArrayList<>();
    private volatile long startNanos = System.nanoTime();
    // Every event of the run, in publication order, for the exported report (a few hundred entries).
    private final List<SimulationEvent> history = new ArrayList<>();   // guarded by itself

    /** A copy of every event published so far, oldest first. */
    public List<SimulationEvent> history() {
        synchronized (history) {
            return List.copyOf(history);
        }
    }

    public void addListener(Consumer<SimulationEvent> listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    /** Sets the zero point of the simulation clock. */
    void markStart(long nanos) {
        startNanos = nanos;
    }

    public void customer(Customer customer, EventType type, String resource, String message) {
        publish(customer.id(), type, resource, message);
    }

    public void publish(String subject, EventType type, String resource, String message) {
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        SimulationEvent event = new SimulationEvent(elapsedMs, LocalTime.now(), subject,
                Thread.currentThread().getName(), type, resource, message);
        synchronized (history) {
            history.add(event);
        }
        for (Consumer<SimulationEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException e) {
                // A broken display must not kill a customer thread in the middle of a cycle.
                LOGGER.log(Level.WARNING, "Event listener failed for: " + event.toLogLine(), e);
            }
        }
    }
}
