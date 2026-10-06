package laundry.ui.view;

import java.time.format.DateTimeFormatter;
import java.util.List;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import atlantafx.base.theme.Styles;
import laundry.model.EventType;
import laundry.model.SimulationEvent;
import laundry.util.TimeFormat;

/** Scrolling live event log. Only the FX thread calls {@link #append}. */
public final class EventLogPanel extends VBox {

    /** Older lines are dropped so a long session cannot keep growing memory. */
    private static final int MAX_LINES = 3_000;
    private static final DateTimeFormatter WALL_CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ObservableList<SimulationEvent> lines = FXCollections.observableArrayList();
    private final FilteredList<SimulationEvent> visible = new FilteredList<>(lines);
    private final ListView<SimulationEvent> list = new ListView<>(visible);
    private final Label count = new Label();
    private final ToggleButton follow = new ToggleButton("Auto-scroll");
    private final ToggleButton showAll = new ToggleButton("All events");
    private final ToggleButton showFailures = new ToggleButton("Failures only");
    private final ToggleButton showCustomer = new ToggleButton("Selected customer");
    private String selectedCustomer;

    public EventLogPanel() {
        getStyleClass().add("log-panel");
        count.getStyleClass().add("section-meta");
        Label columns = new Label("wall clock · sim clock · who · thread · event");
        columns.getStyleClass().add("section-meta");

        follow.setSelected(true);
        follow.getStyleClass().addAll(Styles.SMALL);
        Button clear = new Button("Clear log");
        clear.getStyleClass().addAll(Styles.SMALL, Styles.FLAT);
        clear.setOnAction(e -> clear());

        ToggleGroup filter = new ToggleGroup();
        for (ToggleButton button : List.of(showAll, showFailures, showCustomer)) {
            button.setToggleGroup(filter);
            button.getStyleClass().add(Styles.SMALL);
        }
        showAll.getStyleClass().add(Styles.LEFT_PILL);
        showFailures.getStyleClass().add(Styles.CENTER_PILL);
        showCustomer.getStyleClass().add(Styles.RIGHT_PILL);
        showAll.setSelected(true);
        filter.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                old.setSelected(true);   // keep exactly one filter selected
            }
            applyFilter();
        });
        HBox filters = new HBox(0, showAll, showFailures, showCustomer);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, filters, count, columns, spacer, follow, clear);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("log-header");

        list.getStyleClass().addAll(Styles.DENSE, "event-log");
        list.setCellFactory(v -> new EventCell());
        list.setPlaceholder(new Label("Events will appear here when the simulation starts."));
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(header, list);
        updateCount();
    }

    public void append(List<SimulationEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        lines.addAll(batch);
        if (lines.size() > MAX_LINES) {
            lines.remove(0, lines.size() - MAX_LINES);
        }
        scrollToEnd();
        updateCount();
    }

    /** Customer used by the "Selected customer" filter, e.g. {@code Customer-07}. */
    public void setSelectedCustomer(String customerId) {
        selectedCustomer = customerId;
        applyFilter();
    }

    private void applyFilter() {
        if (showFailures.isSelected()) {
            visible.setPredicate(e -> e.type() == EventType.FAILURE || e.type() == EventType.RETRY
                    || e.type() == EventType.MACHINE_RESET || e.type() == EventType.BREAKDOWN
                    || e.type() == EventType.ERROR);
        } else if (showCustomer.isSelected()) {
            String id = selectedCustomer;
            visible.setPredicate(e -> id != null && id.equals(e.subject()));
        } else {
            visible.setPredicate(null);
        }
        scrollToEnd();
        updateCount();
    }

    private void scrollToEnd() {
        if (follow.isSelected() && !visible.isEmpty()) {
            list.scrollTo(visible.size() - 1);
        }
    }

    public void clear() {
        lines.clear();
        updateCount();
    }

    private void updateCount() {
        count.setText(visible.size() + " of " + lines.size() + " shown");
    }

    private static final class EventCell extends ListCell<SimulationEvent> {
        private static final PseudoClass FAILURE = PseudoClass.getPseudoClass("failure");
        private static final PseudoClass WASHED = PseudoClass.getPseudoClass("washed");
        private static final PseudoClass DRIED = PseudoClass.getPseudoClass("dried");
        private static final PseudoClass PAID = PseudoClass.getPseudoClass("paid");

        /**
         * Only finished steps are coloured (washing done blue, drying done brown, payment done
         * green) and failures red; every other line stays black, so the eye goes to what changed.
         */
        @Override
        protected void updateItem(SimulationEvent event, boolean empty) {
            super.updateItem(event, empty);
            boolean has = !empty && event != null;
            boolean failure = has && (event.type() == EventType.FAILURE || event.type() == EventType.BREAKDOWN
                    || event.type() == EventType.ERROR);
            String machine = has && event.type() == EventType.RELEASED && event.resource() != null
                    ? event.resource() : "";
            pseudoClassStateChanged(FAILURE, failure);
            pseudoClassStateChanged(WASHED, machine.startsWith("Washer"));
            pseudoClassStateChanged(DRIED, machine.startsWith("Dryer"));
            pseudoClassStateChanged(PAID, has && (event.type() == EventType.SERVED
                    || machine.startsWith("Kiosk") || machine.startsWith("Owner")));
            if (empty || event == null) {
                setText(null);
                return;
            }
            setText(String.format("%s  %s  %-12s %-20s %s", event.wallTime().format(WALL_CLOCK),
                    TimeFormat.clock(event.elapsedMs()), event.subject(), event.thread(), event.message()));
        }
    }
}
