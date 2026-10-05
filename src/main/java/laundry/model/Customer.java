package laundry.model;

/**
 * A customer. Only the customer's own thread changes its state, but the UI thread reads it,
 * so the state, resource and timestamp are published together through one volatile reference.
 * A reader never sees, say, the new state with the old machine name.
 */
public final class Customer {

    private record Status(CustomerState state, String resource, long sinceNanos) {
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
        this.status = new Status(CustomerState.ARRIVING, null, arrivalNanos);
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

    public CustomerState state() {
        return status.state();
    }

    public void moveTo(CustomerState state, String resource) {
        long now = System.nanoTime();
        if (state.isTerminal()) {
            finishedNanos = now;
        }
        status = new Status(state, resource, now);
    }

    public CustomerSnapshot snapshot() {
        Status current = status;
        long now = System.nanoTime();
        long end = current.state().isTerminal() ? finishedNanos : now;
        return new CustomerSnapshot(number, id, threadName(), current.state(), current.resource(),
                (end - current.sinceNanos()) / 1_000_000, (end - arrivalNanos) / 1_000_000);
    }
}
