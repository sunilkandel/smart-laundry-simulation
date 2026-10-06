package laundry.ui.view;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.CustomerState;
import laundry.model.JourneyStep;
import laundry.util.TimeFormat;

/**
 * Step-by-step journey of the selected customer: every queue, machine, failure and retry with how
 * long it took, built from the customer's recorded history (not from the log text).
 */
public final class JourneyPanel extends VBox {

    private final Label title = new Label("Customer journey");
    private final Label summary = new Label();
    private final FlowPane steps = new FlowPane(4, 5);

    public JourneyPanel() {
        getStyleClass().add("journey-panel");
        title.getStyleClass().add("panel-title");
        summary.getStyleClass().add("panel-meta");
        // Title on its own line, the summary below it, so neither gets cut off in the narrow column.
        title.setMinWidth(Region.USE_PREF_SIZE);
        summary.setWrapText(true);
        VBox header = new VBox(1, title, summary);
        steps.getStyleClass().add("journey-steps");
        steps.prefWrapLengthProperty().bind(widthProperty().subtract(30));
        getChildren().addAll(header, steps);
        clear();
    }

    /**
     * @param number          selected customer (1-based), or 0 for none
     * @param journey         that customer's steps, oldest first
     * @param arrivalClockMs  simulation clock time the customer arrived
     */
    public void show(int number, List<JourneyStep> journey, long arrivalClockMs) {
        if (number == 0) {
            clear();
            return;
        }
        title.setText(String.format("Customer-%02d", number));
        if (journey.isEmpty()) {
            summary.setText("has not arrived yet");
            steps.getChildren().setAll(note("This customer has not arrived yet."));
            return;
        }

        long total = 0;
        long waited = 0;
        int retries = 0;
        List<javafx.scene.Node> nodes = new ArrayList<>();
        for (JourneyStep step : journey) {
            total += step.state().isTerminal() ? 0 : step.durationMs();
            if (isWaiting(step.state())) {
                waited += step.durationMs();
            }
            if (step.state() == CustomerState.WASHER_FAILURE || step.state() == CustomerState.PAYMENT_FAILURE) {
                retries++;
            }
            String text = describe(step, arrivalClockMs, total);
            if (text == null) {
                continue;
            }
            if (!nodes.isEmpty()) {
                Label arrow = new Label("›");
                arrow.getStyleClass().add("journey-arrow");
                nodes.add(arrow);
            }
            Label chip = new Label(text);
            chip.getStyleClass().addAll("journey-step", styleOf(step.state()));
            if (step.ongoing()) {
                chip.getStyleClass().add("journey-current");
            }
            nodes.add(chip);
        }
        steps.getChildren().setAll(nodes);
        summary.setText(String.format("%s-Thread · %s %s · waited %s · %d %s",
                title.getText(), journey.get(journey.size() - 1).state().isTerminal() ? "took" : "in laundry",
                TimeFormat.seconds(total), TimeFormat.seconds(waited), retries, retries == 1 ? "retry" : "retries"));
    }

    public void clear() {
        title.setText("Customer journey");
        summary.setText("");
        steps.getChildren().setAll(note("Click any customer tile above to follow that customer's journey step by step."));
    }

    private static String describe(JourneyStep step, long arrivalClockMs, long totalSoFar) {
        String time = TimeFormat.seconds(step.durationMs()) + (step.ongoing() ? " so far" : "");
        return switch (step.state()) {
            case ARRIVING -> "Arrived at " + TimeFormat.clock(arrivalClockMs);
            case WAITING_FOR_WASHER -> "Queued for washer " + time;
            case WAITING_FOR_DRYER -> "Queued for dryer " + time;
            case WAITING_FOR_PAYMENT -> "Queued to pay " + time;
            case WASHING, DRYING, PAYING -> step.resource() + " " + time;
            case WASHER_FAILURE -> "Washer broke, retry wait " + time;
            case PAYMENT_FAILURE -> "Kiosk broke, retry wait " + time;
            case COMPLETED -> "Left after " + TimeFormat.seconds(totalSoFar);
            case ABORTED -> "Stopped";
        };
    }

    private static boolean isWaiting(CustomerState state) {
        return state == CustomerState.WAITING_FOR_WASHER || state == CustomerState.WAITING_FOR_DRYER
                || state == CustomerState.WAITING_FOR_PAYMENT;
    }

    private static String styleOf(CustomerState state) {
        return switch (state) {
            case ARRIVING -> CustomerStage.NOT_ARRIVED.styleClass();
            case WAITING_FOR_WASHER, WAITING_FOR_DRYER, WAITING_FOR_PAYMENT -> CustomerStage.WAITING.styleClass();
            case WASHING -> CustomerStage.WASHING.styleClass();
            case DRYING -> CustomerStage.DRYING.styleClass();
            case PAYING -> CustomerStage.PAYING.styleClass();
            case WASHER_FAILURE, PAYMENT_FAILURE -> CustomerStage.RETRYING.styleClass();
            case COMPLETED -> CustomerStage.LEFT.styleClass();
            case ABORTED -> CustomerStage.STOPPED.styleClass();
        };
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("journey-note");
        label.setWrapText(true);
        label.setPrefWidth(320);   // wrap inside the narrow left column instead of widening it
        return label;
    }
}
