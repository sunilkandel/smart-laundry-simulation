package laundry.ui.view;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import javafx.util.Duration;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.util.TimeFormat;

/**
 * Compact panel for one machine. It only shows a snapshot of the real machine state and has no
 * timer or animation of its own. Status is shown as text (badge) as well as colour.
 */
public final class MachineCard extends VBox {

    private static final PseudoClass AVAILABLE = PseudoClass.getPseudoClass("available");
    private static final PseudoClass BUSY = PseudoClass.getPseudoClass("busy");
    private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");

    private final Label badge = new Label();
    private final Label occupant = new Label();
    private final Label timer = new Label();
    private final ProgressBar progress = new ProgressBar(0);
    private final Label usage = new Label();
    private final Tooltip tooltip = new Tooltip();
    private MachineSnapshot latest;
    private long latestBusyPercent;

    public MachineCard(String machineName) {
        getStyleClass().add("machine-card");
        Label name = new Label(machineName);
        name.getStyleClass().add("machine-name");
        badge.getStyleClass().add("badge");
        occupant.getStyleClass().add("machine-occupant");
        timer.getStyleClass().add("machine-timer");
        timer.setMinWidth(Region.USE_PREF_SIZE);
        progress.getStyleClass().add("machine-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        usage.getStyleClass().add("machine-usage");

        // Cards stretch to share the column's height; content stays vertically centred.
        setAlignment(Pos.CENTER_LEFT);
        tooltip.setShowDelay(Duration.millis(300));
        // Built only when the tooltip opens, not on every 100 ms refresh.
        tooltip.setOnShowing(e -> tooltip.setText(tooltipText()));
        Tooltip.install(this, tooltip);
        setMaxHeight(Double.MAX_VALUE);
        getChildren().addAll(row(name, badge), row(occupant, timer), progress, usage);
    }

    /**
     * @param offlineNote shown for an out-of-service machine (e.g. the owner's status)
     * @param elapsedMs   simulation time so far, for the busy percentage
     */
    public void show(MachineSnapshot machine, String offlineNote, long elapsedMs) {
        MachineStatus status = machine.status();
        pseudoClassStateChanged(AVAILABLE, status == MachineStatus.AVAILABLE);
        pseudoClassStateChanged(BUSY, status == MachineStatus.BUSY);
        pseudoClassStateChanged(FAILED, status == MachineStatus.FAILED);
        pseudoClassStateChanged(OFFLINE, status == MachineStatus.OUT_OF_SERVICE);
        badge.setText(status == MachineStatus.OUT_OF_SERVICE ? "OFFLINE" : status.label().toUpperCase());

        switch (status) {
            case BUSY -> {
                occupant.setText(machine.customerId());
                timer.setText(TimeFormat.seconds(machine.remainingMs()) + " left");
                progress.setProgress(machine.progress());
            }
            case FAILED -> {
                occupant.setText("Failed · " + shortCustomer(machine.customerId()));
                timer.setText("back in " + TimeFormat.seconds(machine.remainingMs()));
                progress.setProgress(machine.progress());
            }
            case OUT_OF_SERVICE -> {
                occupant.setText(offlineNote);
                timer.setText("");
                progress.setProgress(0);
            }
            default -> {
                occupant.setText(machine.lastCustomerId() == null
                        ? "Free" : "Free · last used by " + shortCustomer(machine.lastCustomerId()));
                timer.setText("");
                progress.setProgress(0);
            }
        }
        long busyPercent = elapsedMs <= 0 ? 0 : Math.min(100, Math.round(100.0 * machine.busyMs() / elapsedMs));
        usage.setText(machine.completedCycles() + " done · " + machine.failures()
                + (machine.failures() == 1 ? " failure" : " failures") + " · busy " + busyPercent + "%");
        latest = machine;
        latestBusyPercent = busyPercent;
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
                + (m.lastCustomerId() == null ? "" : "\nLast used by " + m.lastCustomerId());
    }

    private static String shortCustomer(String customerId) {
        // "Customer-07" -> "C07" so the failure text fits on one line
        return customerId == null ? "?" : "C" + customerId.substring(customerId.length() - 2);
    }

    private static HBox row(Label left, Label right) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(6, left, spacer, right);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
