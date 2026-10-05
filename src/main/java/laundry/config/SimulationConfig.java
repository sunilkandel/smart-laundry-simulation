package laundry.config;

/**
 * Immutable parameters for one simulation run. Durations are simulated milliseconds;
 * {@link #timeScale} converts them into real sleeping time, so the automated tests can run
 * exactly the same concurrent logic in a fraction of the time (the GUI always uses 1.0).
 */
public record SimulationConfig(
        Scenario scenario,
        int customerCount,
        int washerCount,
        int dryerCount,
        int kioskCount,
        long maxArrivalGapMs,
        DurationRange washTime,
        DurationRange dryTime,
        DurationRange paymentTime,
        double washerFailureChance,
        double kioskFailureChance,
        long washerRetryDelayMs,
        long paymentRetryDelayMs,
        long washerResetMs,
        long kioskResetMs,
        int ownerCallQueueLength,
        long ownerTravelMs,
        DurationRange breakdownWindow,
        double timeScale) {

    /** Name of the manual payment point the owner opens in the congested scenario. */
    public static final String OWNER_COUNTER = "Owner-Desk";

    public SimulationConfig {
        requirePositive(customerCount, "customerCount");
        requirePositive(washerCount, "washerCount");
        requirePositive(dryerCount, "dryerCount");
        requirePositive(kioskCount, "kioskCount");
        requirePositive(ownerCallQueueLength, "ownerCallQueueLength");
        requireProbability(washerFailureChance, "washerFailureChance");
        requireProbability(kioskFailureChance, "kioskFailureChance");
        if (maxArrivalGapMs < 0 || washerRetryDelayMs < 0 || paymentRetryDelayMs < 0
                || washerResetMs < 0 || kioskResetMs < 0 || ownerTravelMs < 0) {
            throw new IllegalArgumentException("Delays must not be negative");
        }
        if (!(timeScale > 0)) {
            throw new IllegalArgumentException("timeScale must be > 0");
        }
        if (scenario == null || washTime == null || dryTime == null || paymentTime == null
                || breakdownWindow == null) {
            throw new IllegalArgumentException("Scenario and duration ranges are required");
        }
    }

    /** The values from the assignment brief. Values not in the brief are documented assumptions (see README). */
    public static SimulationConfig standard() {
        return builder().build();
    }

    public static SimulationConfig congested() {
        return builder().scenario(Scenario.CONGESTED).build();
    }

    /** Extra scenario beyond the brief: some machines break down for good during the day. */
    public static SimulationConfig breakdown() {
        return builder().scenario(Scenario.BREAKDOWN).build();
    }

    public static SimulationConfig of(Scenario scenario) {
        return switch (scenario) {
            case NORMAL -> standard();
            case CONGESTED -> congested();
            case BREAKDOWN -> breakdown();
        };
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean kiosksOutOfService() {
        return scenario == Scenario.CONGESTED;
    }

    public boolean machinesBreakDown() {
        return scenario == Scenario.BREAKDOWN;
    }

    /** Converts simulated milliseconds to the real milliseconds a thread should sleep. */
    public long realMillis(long simulatedMs) {
        return Math.round(simulatedMs * timeScale);
    }

    public long realNanos(long simulatedMs) {
        return Math.round(simulatedMs * timeScale * 1_000_000L);
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive but was " + value);
        }
    }

    private static void requireProbability(double value, String name) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException(name + " must be between 0 and 1 but was " + value);
        }
    }

    /** Builder pre-filled with the assignment values; tests override only what they need. */
    public static final class Builder {
        private Scenario scenario = Scenario.NORMAL;
        private int customerCount = 50;
        private int washerCount = 6;
        private int dryerCount = 4;
        private int kioskCount = 2;
        private long maxArrivalGapMs = 3_000;
        private DurationRange washTime = new DurationRange(4_000, 6_000);
        private DurationRange dryTime = new DurationRange(3_000, 5_000);
        private DurationRange paymentTime = new DurationRange(1_000, 2_000);
        private double washerFailureChance = 0.05;
        private double kioskFailureChance = 0.05;
        private long washerRetryDelayMs = 3_000;   // assumption: customer waits before re-queuing for a washer
        private long paymentRetryDelayMs = 2_000;  // from the brief
        private long washerResetMs = 6_000;        // assumption: a failed washer is out of use while it resets
        private long kioskResetMs = 5_000;         // assumption: a failed kiosk reboots before taking customers
        private int ownerCallQueueLength = 30;     // from the brief (bonus)
        private long ownerTravelMs = 3_000;        // assumption: owner needs a moment to arrive
        // breakdown scenario: each planned breakdown happens at a random time in this window
        private DurationRange breakdownWindow = new DurationRange(15_000, 45_000);
        private double timeScale = 1.0;

        private Builder() {
        }

        public Builder scenario(Scenario value) { scenario = value; return this; }
        public Builder customerCount(int value) { customerCount = value; return this; }
        public Builder maxArrivalGapMs(long value) { maxArrivalGapMs = value; return this; }
        public Builder washerFailureChance(double value) { washerFailureChance = value; return this; }
        public Builder kioskFailureChance(double value) { kioskFailureChance = value; return this; }
        public Builder timeScale(double value) { timeScale = value; return this; }

        public SimulationConfig build() {
            return new SimulationConfig(scenario, customerCount, washerCount, dryerCount, kioskCount,
                    maxArrivalGapMs, washTime, dryTime, paymentTime, washerFailureChance, kioskFailureChance,
                    washerRetryDelayMs, paymentRetryDelayMs, washerResetMs, kioskResetMs,
                    ownerCallQueueLength, ownerTravelMs, breakdownWindow, timeScale);
        }
    }
}
