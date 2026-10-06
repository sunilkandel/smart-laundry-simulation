package laundry.ui.view;

import java.util.List;
import java.util.function.LongUnaryOperator;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.history.MachineLifetime;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.ServedCycle;
import laundry.util.TimeFormat;

/**
 * Small detail panel shown above a machine when it is clicked. It leads with the machine's all-time
 * record over every run on this computer (the card already shows the current run), then a short
 * summary of this run. It is refreshed with the same snapshots as the card while it is open.
 */
final class MachineDetails extends VBox {

    private final Label title = new Label();
    private final Label badge = new Label();
    private final Label since = new Label();
    private final Label served = value();
    private final Label failures = value();
    private final Label breakdowns = value();
    private final Label inUse = value();
    private final Label perRun = value();
    private final Label thisRun = new Label();
    private final FlowPane recent = new FlowPane(4, 4);
    private final Label note = new Label();
    private List<ServedCycle> shownCycles;
    private MachineStatus shownStatus;

    MachineDetails() {
        getStyleClass().add("machine-details");
        title.getStyleClass().add("details-title");
        badge.getStyleClass().add("badge");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, title, spacer, badge);
        header.setAlignment(Pos.CENTER_LEFT);

        Label allTime = new Label("ALL TIME");
        allTime.getStyleClass().add("details-section");
        since.getStyleClass().add("details-caption");
        HBox allTimeHeader = new HBox(8, allTime, since);
        allTimeHeader.setAlignment(Pos.BASELINE_LEFT);

        GridPane facts = new GridPane();
        facts.setHgap(14);
        facts.setVgap(4);
        addRow(facts, 0, "Customers served", served);
        addRow(facts, 1, "Failed cycles", failures);
        addRow(facts, 2, "Breakdowns", breakdowns);
        addRow(facts, 3, "Time in use", inUse);
        addRow(facts, 4, "Customers per run", perRun);

        Label thisRunTitle = new Label("THIS RUN");
        thisRunTitle.getStyleClass().add("details-section");
        thisRun.getStyleClass().add("details-caption");
        thisRun.setWrapText(true);
        thisRun.setMaxWidth(260);
        Label recentTitle = new Label("Recent customers (newest first)");
        recentTitle.getStyleClass().add("details-caption");
        recent.setPrefWrapLength(250);
        note.getStyleClass().add("details-note");
        note.setWrapText(true);
        note.setMaxWidth(260);

        getChildren().addAll(header, allTimeHeader, facts, new Separator(), thisRunTitle, thisRun, recentTitle,
                recent, note);
        setPrefWidth(290);
    }

    /**
     * @param m        the machine's state in this run
     * @param lifetime all-time totals, already including this run
     */
    void show(MachineSnapshot m, MachineLifetime lifetime, long elapsedMs, LongUnaryOperator toClock) {
        title.setText(m.name());
        if (m.status() != shownStatus) {   // restyle only when the status changes, not every refresh
            shownStatus = m.status();
            badge.setText(MachineCard.badgeText(m.status()));
            getStyleClass().setAll("machine-details", "details-" + m.status().name().toLowerCase().replace('_', '-'));
        }

        since.setText(lifetime.runs() == 0 ? "no runs yet"
                : lifetime.runs() + (lifetime.runs() == 1 ? " run" : " runs")
                + (lifetime.firstUsed() == null ? "" : " since " + lifetime.firstUsed()));
        served.setText(String.format("%,d", lifetime.customersServed()));
        failures.setText(String.format("%,d", lifetime.failedCycles()));
        breakdowns.setText(String.valueOf(lifetime.breakdowns()));
        inUse.setText(TimeFormat.duration(lifetime.busyMs()));
        perRun.setText(lifetime.runs() == 0 ? "—"
                : String.format("%.1f", (double) lifetime.customersServed() / lifetime.runs()));

        long percent = elapsedMs <= 0 ? 0 : Math.min(100, Math.round(100.0 * m.busyMs() / elapsedMs));
        String nowText = switch (m.status()) {
            case BUSY -> "now " + m.customerId() + ", " + TimeFormat.seconds(m.remainingMs()) + " left";
            case FAILED -> "resetting, back in " + TimeFormat.seconds(m.remainingMs());
            case BROKEN_DOWN -> "out of order since " + TimeFormat.clock(toClock.applyAsLong(m.brokenAtNanos()));
            case OUT_OF_SERVICE -> "out of service";
            case AVAILABLE -> "free";
        };
        String average = m.completedCycles() == 0 ? ""
                : " · avg cycle " + TimeFormat.seconds((double) m.completedCycleMs() / m.completedCycles());
        thisRun.setText(m.completedCycles() + " served · " + m.failures() + " failed · busy " + percent + "%"
                + average + " · " + nowText);

        if (!m.recentCycles().equals(shownCycles)) {   // rebuild the chips only when a cycle has ended
            shownCycles = m.recentCycles();
            recent.getChildren().clear();
            for (ServedCycle cycle : m.recentCycles()) {
                Label chip = new Label(CustomerStage.shortId(cycle.customerId()) + " "
                        + (cycle.failed() ? "failed " : "") + TimeFormat.seconds(cycle.durationMs()));
                chip.getStyleClass().addAll("details-chip", cycle.failed() ? "chip-failed" : "chip-done");
                recent.getChildren().add(chip);
            }
            if (m.recentCycles().isEmpty()) {
                Label none = new Label("No customers yet in this run");
                none.getStyleClass().add("details-caption");
                recent.getChildren().add(none);
            }
        }

        String text = m.breakdownPending() ? "Faulty: it will go out of order as soon as the current cycle ends."
                : m.status() == MachineStatus.BROKEN_DOWN ? "Broken down for the rest of this run; customers use the other machines."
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
