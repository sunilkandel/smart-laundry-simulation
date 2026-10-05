package laundry.ui.view;

import java.util.function.LongUnaryOperator;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.ServedCycle;
import laundry.util.TimeFormat;

/**
 * Small detail panel shown above a machine when it is clicked: what this machine has done so far.
 * It is refreshed with the same snapshots as the card while it is open.
 */
final class MachineDetails extends VBox {

    private final Label title = new Label();
    private final Label badge = new Label();
    private final Label served = value();
    private final Label failures = value();
    private final Label averageCycle = value();
    private final Label busy = value();
    private final Label now = value();
    private final FlowPane recent = new FlowPane(4, 4);
    private final Label note = new Label();

    MachineDetails() {
        getStyleClass().add("machine-details");
        title.getStyleClass().add("details-title");
        badge.getStyleClass().add("badge");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, title, spacer, badge);
        header.setAlignment(Pos.CENTER_LEFT);

        GridPane facts = new GridPane();
        facts.setHgap(14);
        facts.setVgap(4);
        addRow(facts, 0, "Customers served", served);
        addRow(facts, 1, "Failed cycles", failures);
        addRow(facts, 2, "Average cycle", averageCycle);
        addRow(facts, 3, "Time in use", busy);
        addRow(facts, 4, "Right now", now);

        Label recentTitle = new Label("Recent customers (newest first)");
        recentTitle.getStyleClass().add("details-caption");
        recent.setPrefWrapLength(250);
        note.getStyleClass().add("details-note");
        note.setWrapText(true);
        note.setMaxWidth(260);

        getChildren().addAll(header, facts, recentTitle, recent, note);
        setPrefWidth(280);
    }

    void show(MachineSnapshot m, long elapsedMs, LongUnaryOperator toClock) {
        title.setText(m.name());
        badge.setText(MachineCard.badgeText(m.status()));
        getStyleClass().setAll("machine-details", "details-" + m.status().name().toLowerCase().replace('_', '-'));

        served.setText(String.valueOf(m.completedCycles()));
        failures.setText(String.valueOf(m.failures()));
        averageCycle.setText(m.completedCycles() == 0 ? "—"
                : TimeFormat.seconds((double) m.completedCycleMs() / m.completedCycles()));
        long percent = elapsedMs <= 0 ? 0 : Math.min(100, Math.round(100.0 * m.busyMs() / elapsedMs));
        busy.setText(TimeFormat.seconds(m.busyMs()) + " · " + percent + "% of the run");
        now.setText(switch (m.status()) {
            case BUSY -> m.customerId() + " · " + TimeFormat.seconds(m.remainingMs()) + " left";
            case FAILED -> "Resetting · back in " + TimeFormat.seconds(m.remainingMs());
            case BROKEN_DOWN -> "Out of order since " + TimeFormat.clock(toClock.applyAsLong(m.brokenAtNanos()));
            case OUT_OF_SERVICE -> "Out of service";
            case AVAILABLE -> "Free, waiting for a customer";
        });

        recent.getChildren().clear();
        for (ServedCycle cycle : m.recentCycles()) {
            Label chip = new Label(CustomerStage.shortId(Integer.parseInt(cycle.customerId().substring(9)))
                    + " " + (cycle.failed() ? "failed " : "") + TimeFormat.seconds(cycle.durationMs()));
            chip.getStyleClass().addAll("details-chip", cycle.failed() ? "chip-failed" : "chip-done");
            recent.getChildren().add(chip);
        }
        if (m.recentCycles().isEmpty()) {
            Label none = new Label("No customers yet");
            none.getStyleClass().add("details-caption");
            recent.getChildren().add(none);
        }

        String text = m.breakdownPending() ? "Faulty: it will go out of order as soon as the current cycle ends."
                : m.status() == MachineStatus.BROKEN_DOWN ? "Broken down for the rest of the day; customers use the other machines."
                : "";
        note.setText(text);
        note.setVisible(!text.isEmpty());
        note.setManaged(!text.isEmpty());
    }

    private static void addRow(GridPane grid, int row, String caption, Label value) {
        Label label = new Label(caption);
        label.getStyleClass().add("details-caption");
        grid.add(label, 0, row);
        grid.add(value, 1, row);
    }

    private static Label value() {
        Label label = new Label();
        label.getStyleClass().add("details-value");
        return label;
    }
}
