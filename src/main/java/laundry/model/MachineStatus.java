package laundry.model;

public enum MachineStatus {
    AVAILABLE("Available"),
    BUSY("Busy"),
    /** Failed mid-cycle and is resetting; it cannot be allocated until the reset finishes. */
    FAILED("Failed"),
    /** Not usable for the day (congested scenario kiosks), or the owner's counter before it opens. */
    OUT_OF_SERVICE("Out of service");

    private final String label;

    MachineStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
