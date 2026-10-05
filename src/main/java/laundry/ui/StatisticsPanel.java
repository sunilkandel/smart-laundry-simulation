package laundry.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.OwnerStatus;
import laundry.model.StatisticsSnapshot;
import laundry.service.LaundrySimulation;

/**
 * Required statistics shown prominently, with diagnostics underneath. Every number comes from
 * {@link StatisticsSnapshot}, which is built from the counters the customer threads update.
 */
final class StatisticsPanel extends VBox {

    private final Label title = new Label("Statistics");
    private final Label served = primaryValue();
    private final Label average = primaryValue();
    private final Label maxWashers = primaryValue();
    private final Label maxDryers = primaryValue();

    private final Label arrived = secondaryValue();
    private final Label inside = secondaryValue();
    private final Label washerFailures = secondaryValue();
    private final Label kioskFailures = secondaryValue();
    private final Label retries = secondaryValue();
    private final Label maxPayment = secondaryValue();
    private final Label longestQueues = secondaryValue();
    private final Label owner = secondaryValue();
    private final Label verdict = new Label();

    StatisticsPanel() {
        getStyleClass().add("stats-panel");
        title.getStyleClass().add("section-title");

        HBox required = new HBox(
                primary("Customers served", served), divider(),
                primary("Avg. time per customer", average), divider(),
                primary("Max washers in use", maxWashers), divider(),
                primary("Max dryers in use", maxDryers));
        required.getStyleClass().add("stats-required");

        GridPane diagnostics = new GridPane();
        diagnostics.getStyleClass().add("stats-secondary");
        diagnostics.setHgap(10);
        diagnostics.setVgap(3);
        addPair(diagnostics, 0, 0, "Arrived", arrived);
        addPair(diagnostics, 0, 1, "In the laundry", inside);
        addPair(diagnostics, 0, 2, "Retries", retries);
        addPair(diagnostics, 1, 0, "Washer failures", washerFailures);
        addPair(diagnostics, 1, 1, "Kiosk failures", kioskFailures);
        addPair(diagnostics, 1, 2, "Max payment points in use", maxPayment);
        addPair(diagnostics, 2, 0, "Longest queues W / D / P", longestQueues);
        Label ownerCaption = caption("Owner");
        diagnostics.add(ownerCaption, 2, 2);
        diagnostics.add(owner, 3, 2, 3, 1);
        for (int column = 0; column < 6; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setMinWidth(Region.USE_PREF_SIZE);
            if (column % 2 == 1) {
                constraints.setHgrow(Priority.ALWAYS);   // value columns take the spare width
            }
            diagnostics.getColumnConstraints().add(constraints);
        }

        verdict.getStyleClass().add("stats-verdict");
        verdict.setWrapText(true);
        getChildren().addAll(title, required, diagnostics, verdict);
        clear();
    }

    /** @param customersInside arrived customers that have not yet finished or been stopped */
    void update(StatisticsSnapshot s, LaundrySimulation simulation, long customersInside) {
        served.setText(s.customersServed() + " / " + s.customerCount());
        average.setText(s.customersServed() == 0 ? "—" : String.format("%.1f s", s.averageTotalTimeMs() / 1000));
        maxWashers.setText(s.maxWashersInUse() + " / " + simulation.config().washerCount());
        maxDryers.setText(s.maxDryersInUse() + " / " + simulation.config().dryerCount());

        arrived.setText(s.customersArrived() + " / " + s.customerCount());
        inside.setText(String.valueOf(customersInside));
        washerFailures.setText(String.valueOf(s.washerFailures()));
        kioskFailures.setText(String.valueOf(s.paymentFailures()));
        retries.setText(String.valueOf(s.retries()));
        maxPayment.setText(String.valueOf(s.maxPaymentPointsInUse()));
        longestQueues.setText(s.maxWasherQueue() + " / " + s.maxDryerQueue() + " / " + s.maxPaymentQueue());
        OwnerStatus ownerStatus = simulation.ownerStatus();
        owner.setText(ownerStatus == OwnerStatus.NOT_NEEDED || ownerStatus == OwnerStatus.NOT_CALLED
                ? ownerStatus.label()
                : ownerStatus.label() + " · called at " + simulation.ownerCalledAtQueueLength() + " waiting");

        LaundrySimulation.Phase phase = simulation.phase();
        boolean finished = phase == LaundrySimulation.Phase.COMPLETED || phase == LaundrySimulation.Phase.STOPPED;
        title.setText(finished ? "Final statistics" : "Statistics");
        if (finished) {
            verdict.setText(String.format("%s · all machines idle: %s · unexpected errors: %d",
                    phase == LaundrySimulation.Phase.COMPLETED ? "Run completed" : "Run stopped early",
                    simulation.allResourcesIdle() ? "yes" : "NO", s.unexpectedErrors()));
        } else {
            verdict.setText("");
        }
    }

    void clear() {
        title.setText("Statistics");
        for (Label label : new Label[] {served, average, maxWashers, maxDryers, arrived, inside, washerFailures,
                kioskFailures, retries, maxPayment, longestQueues, owner}) {
            label.setText("—");
        }
        verdict.setText("");
    }

    private static VBox primary(String caption, Label value) {
        VBox box = new VBox(2, caption(caption), value);
        box.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private static Separator divider() {
        Separator separator = new Separator(javafx.geometry.Orientation.VERTICAL);
        separator.getStyleClass().add("stats-divider");
        return separator;
    }

    private static void addPair(GridPane grid, int row, int pair, String text, Label value) {
        grid.add(caption(text), pair * 2, row);
        grid.add(value, pair * 2 + 1, row);
    }

    private static Label caption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("stat-caption");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    private static Label primaryValue() {
        Label label = new Label();
        label.getStyleClass().add("stat-value-primary");
        return label;
    }

    private static Label secondaryValue() {
        Label label = new Label();
        label.getStyleClass().add("stat-value");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }
}
