package laundry.model;

/** Owner progress in the congested (bonus) scenario. */
public enum OwnerStatus {
    NOT_NEEDED("Not involved"),
    NOT_CALLED("Not called yet"),
    ON_THE_WAY("Called, on the way"),
    AT_COUNTER("Taking payments at the counter");

    private final String label;

    OwnerStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
