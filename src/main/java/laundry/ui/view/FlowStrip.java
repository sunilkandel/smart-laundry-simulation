package laundry.ui.view;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;

/**
 * One-line summary of the whole customer journey: how many customers are at each step right now.
 * Counts come from the customers' real states, so they always add up to the customer total.
 */
public final class FlowStrip extends HBox {

    private enum Step {
        NOT_ARRIVED("Not arrived yet", "stage-absent"),
        WAITING_WASHER("Waiting for washer", "stage-waiting"),
        WASHING("Washing", "stage-washing"),
        WAITING_DRYER("Waiting for dryer", "stage-waiting"),
        DRYING("Drying", "stage-drying"),
        WAITING_PAYMENT("Waiting to pay", "stage-waiting"),
        PAYING("Paying", "stage-paying"),
        LEFT("Left the laundry", "stage-left");

        final String caption;
        final String styleClass;

        Step(String caption, String styleClass) {
            this.caption = caption;
            this.styleClass = styleClass;
        }
    }

    private final Map<Step, Label> counts = new EnumMap<>(Step.class);
    private final Label retrying = new Label("0");
    private final Label stopped = new Label("0");
    private final VBox stoppedPill;

    public FlowStrip() {
        getStyleClass().add("flow-strip");
        setAlignment(Pos.CENTER_LEFT);
        boolean first = true;
        for (Step step : Step.values()) {
            if (!first) {
                Label arrow = new Label("›");
                arrow.getStyleClass().add("flow-arrow");
                getChildren().add(arrow);
            }
            first = false;
            Label count = new Label("0");
            counts.put(step, count);
            VBox pill = pill(count, step.caption, step.styleClass);
            Tooltip.install(pill, new Tooltip("Customers who are \"" + step.caption.toLowerCase()
                    + "\" right now"));
            getChildren().add(pill);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        stoppedPill = pill(stopped, "Stopped early", "stage-off");
        VBox retryPill = pill(retrying, "Retrying after failure", "stage-failure");
        Tooltip.install(retryPill, new Tooltip("Customers whose washer or kiosk just failed and who are waiting to retry"));
        getChildren().addAll(spacer, retryPill, stoppedPill);
        clear(50);
    }

    public void update(List<CustomerSnapshot> customers, int customerCount, int washersInService, int dryersInService,
                int paymentPointsInService) {
        Map<Step, Integer> tally = new EnumMap<>(Step.class);
        for (Step step : Step.values()) {
            tally.put(step, 0);
        }
        int retry = 0;
        int stoppedCount = 0;
        for (CustomerSnapshot c : customers) {
            Step step = stepOf(c.state());
            if (step != null) {
                tally.merge(step, 1, Integer::sum);
            } else if (c.state() == CustomerState.ABORTED) {
                stoppedCount++;
            } else {
                retry++;
            }
        }
        tally.put(Step.NOT_ARRIVED, customerCount - customers.size());
        for (Step step : Step.values()) {
            counts.get(step).setText(String.valueOf(tally.get(step)));
        }
        counts.get(Step.WASHING).setText(tally.get(Step.WASHING) + " / " + washersInService);
        counts.get(Step.DRYING).setText(tally.get(Step.DRYING) + " / " + dryersInService);
        counts.get(Step.PAYING).setText(tally.get(Step.PAYING) + " / " + paymentPointsInService);
        retrying.setText(String.valueOf(retry));
        stopped.setText(String.valueOf(stoppedCount));
        stoppedPill.setVisible(stoppedCount > 0);
        stoppedPill.setManaged(stoppedCount > 0);
    }

    public void clear(int customerCount) {
        counts.values().forEach(label -> label.setText("0"));
        counts.get(Step.NOT_ARRIVED).setText(String.valueOf(customerCount));
        retrying.setText("0");
        stoppedPill.setVisible(false);
        stoppedPill.setManaged(false);
    }

    /** Arriving counts as waiting for a washer: it is the instant before joining that queue. */
    private static Step stepOf(CustomerState state) {
        return switch (state) {
            case ARRIVING, WAITING_FOR_WASHER -> Step.WAITING_WASHER;
            case WASHING -> Step.WASHING;
            case WAITING_FOR_DRYER -> Step.WAITING_DRYER;
            case DRYING -> Step.DRYING;
            case WAITING_FOR_PAYMENT -> Step.WAITING_PAYMENT;
            case PAYING -> Step.PAYING;
            case COMPLETED -> Step.LEFT;
            case WASHER_FAILURE, PAYMENT_FAILURE, ABORTED -> null;
        };
    }

    private static VBox pill(Label count, String caption, String styleClass) {
        count.getStyleClass().add("flow-count");
        Label text = new Label(caption);
        text.getStyleClass().add("flow-caption");
        VBox pill = new VBox(0, count, text);
        pill.getStyleClass().addAll("flow-pill", styleClass);
        pill.setAlignment(Pos.CENTER_LEFT);
        return pill;
    }
}
