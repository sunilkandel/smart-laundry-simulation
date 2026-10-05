package laundry.config;

/** The two runs the assignment asks for. */
public enum Scenario {
    NORMAL("Normal day"),
    /** Bonus: both payment kiosks are broken for the day and the owner is called when the queue builds up. */
    CONGESTED("Congested day (kiosks down)"),
    /** Extra (not in the brief): during the day one kiosk and one or two washers break down for good. */
    BREAKDOWN("Breakdown day (machines out of order)");

    private final String label;

    Scenario(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
