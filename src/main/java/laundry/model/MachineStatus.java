package laundry.model;

public enum MachineStatus {
    AVAILABLE("Available"),
    BUSY("Busy"),
    /** Failed mid-cycle and is resetting; it cannot be allocated until the reset finishes. */
    FAILED("Failed"),
    /** Not usable for the day (congested scenario kiosks), or the owner's counter before it opens. */
    OUT_OF_SERVICE("Out of service"),
    /** Broke down during the day (breakdown scenario) and stays out of order until the run ends. */
    BROKEN_DOWN("Out of order");

    private final String label;

    MachineStatus(String label) {
        this.label = label;
    }

    /** True while the machine is part of today's capacity (it may be busy or resetting right now). */
    public boolean isInService() {
        return this == AVAILABLE || this == BUSY || this == FAILED;
    }

    public String label() {
        return label;
    }
}
