package laundry.config;

/** The kinds of day the simulation can run. */
public enum Scenario {
    NORMAL("Normal day"),
    /** Both payment kiosks are broken for the day and the owner is called when the queue builds up. */
    CONGESTED("Congested day"),
    /** During the day one kiosk and one or two washers break down for good. */
    BREAKDOWN("Breakdown day");

    private final String label;

    Scenario(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
