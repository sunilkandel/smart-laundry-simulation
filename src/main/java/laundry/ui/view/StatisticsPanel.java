package laundry.ui.view;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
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
public final class StatisticsPanel extends VBox {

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
    private final Label ownerCaption = caption("Owner");
    private final Label waits = secondaryValue();
    private final Label verdict = new Label();

    public StatisticsPanel() {
        getStyleClass().add("stats-panel");
        title.getStyleClass().add("section-title");

        GridPane required = new GridPane();
        required.setHgap(16);
        required.setVgap(6);
        required.add(primary("Customers served", served), 0, 0);
        required.add(primary("Avg. total time per customer", average), 1, 0);
        required.add(primary("Max washers in use at once", maxWashers), 0, 1);
        required.add(primary("Max dryers in use at once", maxDryers), 1, 1);
        for (int column = 0; column < 2; column++) {
            ColumnConstraints half = new ColumnConstraints();
            half.setPercentWidth(50);
            required.getColumnConstraints().add(half);
        }
        required.getStyleClass().add("stats-required");

        GridPane diagnostics = new GridPane();
        diagnostics.getStyleClass().add("stats-secondary");
        diagnostics.setHgap(10);
        diagnostics.setVgap(3);
        addPair(diagnostics, 0, 0, "Arrived", arrived);
        addPair(diagnostics, 0, 1, "In the laundry", inside);
        addPair(diagnostics, 1, 0, "Washer failures", washerFailures);
        addPair(diagnostics, 1, 1, "Kiosk failures", kioskFailures);
        addPair(diagnostics, 2, 0, "Retries", retries);
        addPair(diagnostics, 2, 1, "Max kiosks in use", maxPayment);
        diagnostics.add(caption("Longest queue W/D/P"), 0, 3);
        diagnostics.add(longestQueues, 1, 3, 3, 1);
        diagnostics.add(caption("Avg wait W/D/P"), 0, 4);
        diagnostics.add(waits, 1, 4, 3, 1);
        diagnostics.add(ownerCaption, 0, 5);
        diagnostics.add(owner, 1, 5, 3, 1);
        owner.setWrapText(true);
        for (int column = 0; column < 4; column++) {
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
    public void update(StatisticsSnapshot s, LaundrySimulation simulation, long customersInside) {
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
        waits.setText(String.format("%.1f s / %.1f s / %.1f s", s.averageWasherWaitMs() / 1000,
                s.averageDryerWaitMs() / 1000, s.averagePaymentWaitMs() / 1000));
        OwnerStatus ownerStatus = simulation.ownerStatus();
        // The owner only appears once called (congested day); before that there is nothing to show.
        boolean ownerCalled = ownerStatus == OwnerStatus.ON_THE_WAY || ownerStatus == OwnerStatus.AT_COUNTER;
        owner.setText(ownerCalled
                ? (ownerStatus == OwnerStatus.ON_THE_WAY ? "On the way" : "At the desk")
                        + " · called at " + simulation.ownerCalledAtQueueLength() + " waiting"
                : "");
        showOwner(ownerCalled);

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

    public void clear() {
        title.setText("Statistics");
        for (Label label : new Label[] {served, average, maxWashers, maxDryers, arrived, inside, washerFailures,
                kioskFailures, retries, maxPayment, longestQueues, owner, waits}) {
            label.setText("—");
        }
        verdict.setText("");
        showOwner(false);
    }

    private void showOwner(boolean show) {
        for (Label label : new Label[] {ownerCaption, owner}) {
            label.setVisible(show);
            label.setManaged(show);
        }
    }

    private static VBox primary(String caption, Label value) {
        VBox box = new VBox(2, caption(caption), value);
        box.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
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
