package laundry.ui;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;
import laundry.util.TimeFormat;

/**
 * Compact panel for one machine. It only shows a snapshot of the real machine state; it has no
 * timer or animation of its own. Status is shown as text (badge) and colour, never colour alone.
 */
final class MachineCard extends VBox {

    /** Fixed card width (matches app.css) so sections can size their grids. */
    static final double WIDTH = 190;

    private static final PseudoClass AVAILABLE = PseudoClass.getPseudoClass("available");
    private static final PseudoClass BUSY = PseudoClass.getPseudoClass("busy");
    private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");

    private final Label name = new Label();
    private final Label badge = new Label();
    private final Label occupant = new Label();
    private final Label detail = new Label();
    private final ProgressBar progress = new ProgressBar(0);

    MachineCard(String machineName) {
        getStyleClass().add("machine-card");
        name.setText(machineName);
        name.getStyleClass().add("machine-name");
        badge.getStyleClass().add("badge");
        occupant.getStyleClass().add("machine-occupant");
        detail.getStyleClass().add("machine-detail");
        progress.getStyleClass().add("machine-progress");
        progress.setMaxWidth(Double.MAX_VALUE);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(6, name, spacer, badge);
        top.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(top, occupant, progress, detail);
    }

    /**
     * @param offlineNote text for an out-of-service machine (e.g. owner status for the counter)
     */
    void show(MachineSnapshot machine, String offlineNote) {
        MachineStatus status = machine.status();
        pseudoClassStateChanged(AVAILABLE, status == MachineStatus.AVAILABLE);
        pseudoClassStateChanged(BUSY, status == MachineStatus.BUSY);
        pseudoClassStateChanged(FAILED, status == MachineStatus.FAILED);
        pseudoClassStateChanged(OFFLINE, status == MachineStatus.OUT_OF_SERVICE);
        badge.setText(status == MachineStatus.OUT_OF_SERVICE ? "OFFLINE" : status.label().toUpperCase());

        switch (status) {
            case BUSY -> {
                occupant.setText(machine.customerId());
                detail.setText(activity(machine.type()) + " · " + TimeFormat.seconds(machine.remainingMs()) + " left");
                progress.setProgress(machine.progress());
            }
            case FAILED -> {
                occupant.setText("Failed: " + machine.customerId());
                detail.setText("Resetting · " + TimeFormat.seconds(machine.remainingMs()));
                progress.setProgress(machine.progress());
            }
            case OUT_OF_SERVICE -> {
                occupant.setText("Not in use");
                detail.setText(offlineNote);
                progress.setProgress(0);
            }
            default -> {
                occupant.setText("Free");
                detail.setText("Ready for next customer");
                progress.setProgress(0);
            }
        }
    }

    private static String activity(MachineType type) {
        return switch (type) {
            case WASHER -> "Washing";
            case DRYER -> "Drying";
            case PAYMENT -> "Payment";
        };
    }
}
