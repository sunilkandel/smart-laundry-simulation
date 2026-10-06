package laundry.ui.view;

import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;

/**
 * Maps a customer's real state to the stage colour and short text used across the UI
 * (flow strip, customer board, queue chips), so every view uses the same visual language.
 */
public enum CustomerStage {
    NOT_ARRIVED("absent", "Not arrived"),
    WAITING("waiting", "Queuing"),
    WASHING("washing", "Washing"),
    DRYING("drying", "Drying"),
    PAYING("paying", "Paying"),
    RETRYING("failure", "Failed"),
    LEFT("left", "Left"),
    STOPPED("off", "Stopped");

    private final String styleClass;
    private final String label;

    CustomerStage(String styleClass, String label) {
        this.styleClass = styleClass;
        this.label = label;
    }

    /** CSS class, e.g. {@code stage-washing}. Each class has exactly one colour (see app.css). */
    public String styleClass() {
        return "stage-" + styleClass;
    }

    public String label() {
        return label;
    }

    public static CustomerStage of(CustomerSnapshot customer) {
        return switch (customer.state()) {
            // Arriving lasts only an instant before the customer joins the washer queue.
            case ARRIVING, WAITING_FOR_WASHER, WAITING_FOR_DRYER, WAITING_FOR_PAYMENT -> WAITING;
            case WASHING -> WASHING;
            case DRYING -> DRYING;
            case PAYING -> PAYING;
            case WASHER_FAILURE, PAYMENT_FAILURE -> RETRYING;
            case COMPLETED -> LEFT;
            case ABORTED -> STOPPED;
        };
    }

    /** Second line of a customer tile: where the customer is right now. */
    public static String whereabouts(CustomerSnapshot customer) {
        return switch (customer.state()) {
            case ARRIVING, WAITING_FOR_WASHER -> "→ wash";
            case WAITING_FOR_DRYER -> "→ dry";
            case WAITING_FOR_PAYMENT -> "→ pay";
            case WASHING, DRYING, PAYING -> machineCode(customer.resource());
            case WASHER_FAILURE, PAYMENT_FAILURE -> "retry";
            case COMPLETED -> "left";
            case ABORTED -> "stop";
        };
    }

    /** {@code Washer-04} becomes {@code Washer 4}; the owner's desk becomes {@code Owner}. */
    public static String shortMachineName(String machine) {
        if (machine == null) {
            return "";
        }
        if (machine.equals(SimulationConfig.OWNER_COUNTER)) {
            return "Owner";
        }
        int dash = machine.lastIndexOf('-');
        if (dash < 0) {
            return machine;
        }
        try {
            return machine.substring(0, dash) + " " + Integer.parseInt(machine.substring(dash + 1));
        } catch (NumberFormatException notNumbered) {
            return machine;
        }
    }

    /** Tile-sized machine code: {@code Washer-03} becomes {@code W3}, the owner's desk {@code Owner}. */
    public static String machineCode(String machine) {
        if (machine == null) {
            return "";
        }
        if (machine.equals(SimulationConfig.OWNER_COUNTER)) {
            return "Owner";
        }
        String name = shortMachineName(machine);   // e.g. "Kiosk 1"
        int space = name.lastIndexOf(' ');
        return space < 0 ? name : name.charAt(0) + name.substring(space + 1);
    }

    /** {@code Customer-07} becomes {@code C07}; works for any number of digits. */
    public static String shortId(String customerId) {
        if (customerId == null) {
            return "?";
        }
        int dash = customerId.lastIndexOf('-');
        return "C" + (dash < 0 ? customerId : customerId.substring(dash + 1));
    }

    /** {@code Customer-07} becomes {@code C07} for compact chips and tiles. */
    public static String shortId(int number) {
        return String.format("C%02d", number);
    }
}
