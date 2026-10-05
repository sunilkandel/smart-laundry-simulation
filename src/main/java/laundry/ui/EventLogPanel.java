package laundry.ui;

import java.time.format.DateTimeFormatter;
import java.util.List;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import atlantafx.base.theme.Styles;
import laundry.model.EventType;
import laundry.model.SimulationEvent;
import laundry.util.TimeFormat;

/** Scrolling live event log. Only the FX thread calls {@link #append}. */
final class EventLogPanel extends VBox {

    /** Older lines are dropped so a long session cannot keep growing memory. */
    private static final int MAX_LINES = 3_000;
    private static final DateTimeFormatter WALL_CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ObservableList<SimulationEvent> lines = FXCollections.observableArrayList();
    private final ListView<SimulationEvent> list = new ListView<>(lines);
    private final Label count = new Label();
    private final ToggleButton follow = new ToggleButton("Auto-scroll");

    EventLogPanel() {
        getStyleClass().add("log-panel");
        Label title = new Label("Event log");
        title.getStyleClass().add("section-title");
        count.getStyleClass().add("section-meta");
        Label columns = new Label("wall clock · sim clock · who · thread · event");
        columns.getStyleClass().add("section-meta");

        follow.setSelected(true);
        follow.getStyleClass().addAll(Styles.SMALL);
        Button clear = new Button("Clear log");
        clear.getStyleClass().addAll(Styles.SMALL, Styles.FLAT);
        clear.setOnAction(e -> clear());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, title, count, columns, spacer, follow, clear);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("log-header");

        list.getStyleClass().addAll(Styles.DENSE, "event-log");
        list.setCellFactory(v -> new EventCell());
        list.setPlaceholder(new Label("Events will appear here when the simulation starts."));
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(header, list);
        updateCount();
    }

    void append(List<SimulationEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        lines.addAll(batch);
        if (lines.size() > MAX_LINES) {
            lines.remove(0, lines.size() - MAX_LINES);
        }
        if (follow.isSelected()) {
            list.scrollTo(lines.size() - 1);
        }
        updateCount();
    }

    void clear() {
        lines.clear();
        updateCount();
    }

    private void updateCount() {
        count.setText(lines.size() + " shown");
    }

    private static final class EventCell extends ListCell<SimulationEvent> {
        private static final PseudoClass FAILURE = PseudoClass.getPseudoClass("failure");
        private static final PseudoClass SUCCESS = PseudoClass.getPseudoClass("success");
        private static final PseudoClass NOTICE = PseudoClass.getPseudoClass("notice");

        @Override
        protected void updateItem(SimulationEvent event, boolean empty) {
            super.updateItem(event, empty);
            boolean failure = !empty && event != null
                    && (event.type() == EventType.FAILURE || event.type() == EventType.ERROR);
            boolean success = !empty && event != null && event.type() == EventType.SERVED;
            boolean notice = !empty && event != null
                    && (event.type() == EventType.OWNER || event.type() == EventType.SYSTEM
                    || event.type() == EventType.MACHINE_RESET);
            pseudoClassStateChanged(FAILURE, failure);
            pseudoClassStateChanged(SUCCESS, success);
            pseudoClassStateChanged(NOTICE, notice);
            if (empty || event == null) {
                setText(null);
                return;
            }
            setText(String.format("%s  %s  %-12s %-20s %s", event.wallTime().format(WALL_CLOCK),
                    TimeFormat.clock(event.elapsedMs()), event.subject(), event.thread(), event.message()));
        }
    }
}
