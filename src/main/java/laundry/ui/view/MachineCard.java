package laundry.ui.view;

import java.util.function.Function;
import java.util.function.LongUnaryOperator;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import javafx.util.Duration;

import atlantafx.base.controls.Popover;
import laundry.history.MachineLifetime;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.util.TimeFormat;

/**
 * One machine: its name and status, a drawing of the machine (see {@link MachineArt}) and a plain
 * description of what it is doing. It only shows snapshots of the real machine state. Status is
 * always given as text (badge and description) as well as colour.
 */
public final class MachineCard extends VBox {

    private static final PseudoClass AVAILABLE = PseudoClass.getPseudoClass("available");
    private static final PseudoClass BUSY = PseudoClass.getPseudoClass("busy");
    private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");
    private static final PseudoClass FAULTY = PseudoClass.getPseudoClass("faulty");

    private final Label badge = new Label();
    private final Label occupant = new Label();
    private final Label timer = new Label();
    private final Label usage = new Label();
    private MachineArt art;           // created on the first snapshot, when the machine type is known
    private boolean wide;             // the card spans the whole column, so its drawing can be taller
    private final Tooltip tooltip = new Tooltip();
    private MachineSnapshot latest;
    private long latestBusyPercent;
    private long latestElapsedMs;
    private LongUnaryOperator latestToClock = nanos -> 0;
    private Popover popover;          // created on first click
    private MachineDetails details;
    private Function<MachineSnapshot, MachineLifetime> lifetimeSource = m -> MachineLifetime.NONE;

    /** Marks a card that spans the full column width; its drawing is then drawn a little larger. */
    void setWide(boolean wide) {
        this.wide = wide;
    }

    public MachineCard(String machineName) {
        getStyleClass().add("machine-card");
        // "Washer 1" rather than "Washer-01": shorter, and easier to read for anyone watching.
        Label name = new Label(CustomerStage.shortMachineName(machineName));
        name.getStyleClass().add("machine-name");
        badge.getStyleClass().add("badge");
        occupant.getStyleClass().add("machine-occupant");
        timer.getStyleClass().add("machine-timer");
        occupant.setMinWidth(0);
        usage.getStyleClass().add("machine-usage");
        usage.setMinWidth(0);
        name.setMinWidth(0);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        tooltip.setShowDelay(Duration.millis(300));
        // Built only when the tooltip opens, not on every 100 ms refresh.
        tooltip.setOnShowing(e -> tooltip.setText(tooltipText()));
        Tooltip.install(this, tooltip);
        setCursor(Cursor.HAND);
        setOnMouseClicked(e -> toggleDetails());
        setMaxHeight(Double.MAX_VALUE);
        getChildren().addAll(row(name, badge), occupant, timer, usage);
    }

    /** Redraws the machine drawing (called by the stage's animation timer on the JavaFX thread). */
    void animate(long now) {
        if (art != null) {
            art.animate(now);
        }
    }

    /**
     * @param offlineNote shown for an out-of-service machine (e.g. the owner's status)
     * @param elapsedMs   simulation time so far, for the busy percentage
     * @param toClock     converts System.nanoTime() values to the simulation clock (ms)
     */
    public void show(MachineSnapshot machine, String offlineNote, long elapsedMs, LongUnaryOperator toClock) {
        MachineStatus status = machine.status();
        pseudoClassStateChanged(AVAILABLE, status == MachineStatus.AVAILABLE);
        pseudoClassStateChanged(BUSY, status == MachineStatus.BUSY);
        pseudoClassStateChanged(FAILED, status == MachineStatus.FAILED);
        pseudoClassStateChanged(OFFLINE, status == MachineStatus.OUT_OF_SERVICE || status == MachineStatus.BROKEN_DOWN);
        pseudoClassStateChanged(FAULTY, machine.breakdownPending());
        badge.setText(badgeText(status));
        if (art == null) {
            art = new MachineArt(machine.type());
            if (wide) {
                art.setPrefHeight(art.getPrefHeight() * 1.2);
            }
            VBox.setVgrow(art, Priority.ALWAYS);
            getChildren().add(1, art);
        }
        art.update(machine);

        // Plain-language description, so anyone watching can follow it without reading the log.
        String activity = switch (machine.type()) {
            case WASHER -> "washing";
            case DRYER -> "drying";
            case PAYMENT -> "paying";
        };
        switch (status) {
            case BUSY -> {
                occupant.setText(machine.customerId());
                timer.setText(activity + " · " + TimeFormat.seconds(machine.remainingMs()) + " left");
            }
            case FAILED -> {
                occupant.setText("Broke during " + shortCustomer(machine.customerId()));
                timer.setText("fixing · back in " + TimeFormat.seconds(machine.remainingMs()));
            }
            case OUT_OF_SERVICE -> {
                occupant.setText(offlineNote);
                timer.setText("not taking customers");
            }
            case BROKEN_DOWN -> {
                occupant.setText("Out of order");
                timer.setText("since " + TimeFormat.clock(toClock.applyAsLong(machine.brokenAtNanos())));
            }
            default -> {
                occupant.setText("Free");
                timer.setText(machine.lastCustomerId() == null
                        ? "waiting for a customer" : "last: " + shortCustomer(machine.lastCustomerId()));
            }
        }
        long busyPercent = elapsedMs <= 0 ? 0 : Math.min(100, Math.round(100.0 * machine.busyMs() / elapsedMs));
        usage.setText(machine.completedCycles() + " served · " + busyPercent + "% busy"
                + (machine.failures() > 0 ? " · " + machine.failures() + (machine.failures() == 1 ? " fault" : " faults") : ""));
        if (machine.breakdownPending()) {
            usage.setText("Faulty: stops after this customer");
        }
        latest = machine;
        latestBusyPercent = busyPercent;
        latestElapsedMs = elapsedMs;
        latestToClock = toClock;
        if (popover != null && popover.isShowing()) {
            details.show(machine, lifetimeSource.apply(machine), elapsedMs, toClock);
        }
    }

    /** Where the detail panel gets the machine's all-time totals (including the current run). */
    void setLifetimeSource(Function<MachineSnapshot, MachineLifetime> source) {
        lifetimeSource = source;
    }

    /** Short status words that fit on a small card. */
    static String badgeText(MachineStatus status) {
        return switch (status) {
            case AVAILABLE -> "FREE";
            case BUSY -> "IN USE";
            case FAILED -> "FAULT";
            case OUT_OF_SERVICE -> "OFFLINE";
            case BROKEN_DOWN -> "BROKEN";
        };
    }

    /** Opens (or closes) the small detail panel above this machine. */
    private void toggleDetails() {
        if (latest == null) {
            return;
        }
        if (popover == null) {
            details = new MachineDetails();
            popover = new Popover(details);
            popover.setArrowLocation(Popover.ArrowLocation.BOTTOM_CENTER);
            popover.setDetachable(false);
            popover.setHeaderAlwaysVisible(false);
        }
        if (popover.isShowing()) {
            popover.hide();
            return;
        }
        details.show(latest, lifetimeSource.apply(latest), latestElapsedMs, latestToClock);
        popover.show(this);
    }

    private String tooltipText() {
        MachineSnapshot m = latest;
        if (m == null) {
            return "";
        }
        return m.name() + " · " + m.status().label()
                + (m.status() == MachineStatus.BUSY ? " · " + m.customerId() : "")
                + "\n" + m.completedCycles() + " cycles completed, " + m.failures() + " failed"
                + "\nIn use " + TimeFormat.seconds(m.busyMs()) + " (" + latestBusyPercent + "% of the run)"
                + (m.lastCustomerId() == null ? "" : "\nLast used by " + m.lastCustomerId())
                + "\nClick for details";
    }

    private static String shortCustomer(String customerId) {
        return CustomerStage.shortId(customerId);
    }

    private static HBox row(Label left, Label right) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(6, left, spacer, right);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
