package laundry.model;

/** Kind of log event; used for colouring the log and for checking event order in the tests. */
public enum EventType {
    ARRIVAL,
    WAITING,
    ACQUIRED,
    /** The customer finished a cycle normally and is handing the machine back. */
    RELEASED,
    /** A machine failed mid-cycle while a customer was using it. */
    FAILURE,
    RETRY,
    /** A failed machine finished resetting and is available again. */
    MACHINE_RESET,
    /** A machine broke down for good (breakdown scenario). */
    BREAKDOWN,
    SERVED,
    OWNER,
    SYSTEM,
    ERROR
}
