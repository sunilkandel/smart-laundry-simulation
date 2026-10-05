package laundry.model;

import java.util.ArrayList;
import java.util.List;

/**
 * A customer. Only the customer's own thread changes its state, but the UI thread reads it,
 * so the state, resource, timestamp and finished journey steps are published together through one
 * volatile reference to an immutable object. A reader never sees, say, the new state with the old
 * machine name, or a step listed twice.
 */
public final class Customer {

    private record Status(CustomerState state, String resource, long sinceNanos, List<JourneyStep> history) {
    }

    private final int number;
    private final String id;
    private final long arrivalNanos;
    private volatile Status status;
    private volatile long finishedNanos;

    public Customer(int number) {
        this.number = number;
        this.id = String.format("Customer-%02d", number);
        this.arrivalNanos = System.nanoTime();
        this.status = new Status(CustomerState.ARRIVING, null, arrivalNanos, List.of());
    }

    public int number() {
        return number;
    }

    public String id() {
        return id;
    }

    /** Required so the log shows which thread produced each event. */
    public String threadName() {
        return id + "-Thread";
    }

    /** Monotonic arrival time (System.nanoTime), used to measure total processing time. */
    public long arrivalNanos() {
        return arrivalNanos;
    }

    public void moveTo(CustomerState state, String resource) {
        long now = System.nanoTime();
        if (state.isTerminal()) {
            finishedNanos = now;
        }
        Status previous = status;
        List<JourneyStep> history = new ArrayList<>(previous.history());
        history.add(new JourneyStep(previous.state(), previous.resource(), previous.sinceNanos(),
                (now - previous.sinceNanos()) / 1_000_000, false));
        status = new Status(state, resource, now, List.copyOf(history));
    }

    /** Every step so far, oldest first; the last one is the current step (ongoing unless finished). */
    public List<JourneyStep> journey() {
        Status current = status;
        List<JourneyStep> steps = new ArrayList<>(current.history());
        boolean finished = current.state().isTerminal();
        long end = finished ? finishedNanos : System.nanoTime();
        steps.add(new JourneyStep(current.state(), current.resource(), current.sinceNanos(),
                (end - current.sinceNanos()) / 1_000_000, !finished));
        return steps;
    }

    public CustomerSnapshot snapshot() {
        Status current = status;
        long now = System.nanoTime();
        long end = current.state().isTerminal() ? finishedNanos : now;
        return new CustomerSnapshot(number, id, threadName(), current.state(), current.resource(),
                (end - current.sinceNanos()) / 1_000_000, (end - arrivalNanos) / 1_000_000,
                current.state().isTerminal() ? finishedNanos : 0);
    }
}
