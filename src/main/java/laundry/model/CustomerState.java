package laundry.model;

/** Lifecycle of one customer. Each state is set only by that customer's own thread. */
public enum CustomerState {
    ARRIVING("Arriving", Category.NEUTRAL),
    WAITING_FOR_WASHER("Waiting for washer", Category.WAITING),
    WASHING("Washing", Category.ACTIVE),
    WASHER_FAILURE("Washer failed, retrying", Category.FAILURE),
    WAITING_FOR_DRYER("Waiting for dryer", Category.WAITING),
    DRYING("Drying", Category.ACTIVE),
    WAITING_FOR_PAYMENT("Waiting to pay", Category.WAITING),
    PAYING("Paying", Category.ACTIVE),
    PAYMENT_FAILURE("Kiosk failed, retrying", Category.FAILURE),
    COMPLETED("Completed", Category.DONE),
    /** Only reached when the user stops the simulation (or an unexpected error ends the thread). */
    ABORTED("Stopped", Category.INACTIVE);

    /** Groups states by meaning so the UI can colour them consistently. */
    public enum Category { NEUTRAL, WAITING, ACTIVE, FAILURE, DONE, INACTIVE }

    private final String label;
    private final Category category;

    CustomerState(String label, Category category) {
        this.label = label;
        this.category = category;
    }

    public String label() {
        return label;
    }

    public Category category() {
        return category;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == ABORTED;
    }
}
