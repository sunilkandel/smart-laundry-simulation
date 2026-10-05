package laundry.ui;

import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;

/**
 * Maps a customer's real state to the stage colour and short text used across the UI
 * (flow strip, customer board, queue chips), so every view uses the same visual language.
 */
enum CustomerStage {
    NOT_ARRIVED("not-arrived", "Not arrived"),
    ARRIVING("arriving", "Arriving"),
    WAITING("waiting", "Waiting"),
    WASHING("washing", "Washing"),
    DRYING("drying", "Drying"),
    PAYING("paying", "Paying"),
    RETRYING("failure", "Failed, retrying"),
    LEFT("done", "Left"),
    STOPPED("stopped", "Stopped");

    private final String styleClass;
    private final String label;

    CustomerStage(String styleClass, String label) {
        this.styleClass = styleClass;
        this.label = label;
    }

    /** CSS class suffix, e.g. {@code stage-washing}. */
    String styleClass() {
        return "stage-" + styleClass;
    }

    String label() {
        return label;
    }

    static CustomerStage of(CustomerSnapshot customer) {
        return switch (customer.state()) {
            case ARRIVING -> ARRIVING;
            case WAITING_FOR_WASHER, WAITING_FOR_DRYER, WAITING_FOR_PAYMENT -> WAITING;
            case WASHING -> WASHING;
            case DRYING -> DRYING;
            case PAYING -> PAYING;
            case WASHER_FAILURE, PAYMENT_FAILURE -> RETRYING;
            case COMPLETED -> LEFT;
            case ABORTED -> STOPPED;
        };
    }

    /** Second line of a customer tile: where the customer is right now. */
    static String whereabouts(CustomerSnapshot customer) {
        return switch (customer.state()) {
            case ARRIVING -> "arrived";
            case WAITING_FOR_WASHER -> "→ washer";
            case WAITING_FOR_DRYER -> "→ dryer";
            case WAITING_FOR_PAYMENT -> "→ pay";
            case WASHING, DRYING, PAYING -> shortMachineName(customer.resource());
            case WASHER_FAILURE -> "retry wash";
            case PAYMENT_FAILURE -> "retry pay";
            case COMPLETED -> "left";
            case ABORTED -> "stopped";
        };
    }

    /** {@code Washer-04} becomes {@code Washer 4}; the owner's desk becomes {@code Owner}. */
    static String shortMachineName(String machine) {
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

    /** {@code Customer-07} becomes {@code C07} for compact chips and tiles. */
    static String shortId(int number) {
        return String.format("C%02d", number);
    }
}
