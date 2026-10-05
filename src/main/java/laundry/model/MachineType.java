package laundry.model;

public enum MachineType {
    WASHER("Washer"),
    DRYER("Dryer"),
    /** Payment kiosks, plus the owner's manual counter in the congested scenario. */
    PAYMENT("Payment point");

    private final String label;

    MachineType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
