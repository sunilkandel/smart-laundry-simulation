package laundry.ui.view;

import java.util.Comparator;
import java.util.List;
import java.util.function.LongUnaryOperator;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;
import laundry.util.TimeFormat;

/**
 * The end of the journey, shown under the payment points: customers who have paid and left,
 * newest first, with the time they left and how long their visit took.
 */
public final class ExitPanel extends VBox {

    private final Label title = new Label();
    private final Label average = new Label();
    private final ObservableList<String> rows = FXCollections.observableArrayList();
    private final ListView<String> list = new ListView<>(rows);
    private int shownCount = -1;

    public ExitPanel() {
        getStyleClass().add("exit-panel");
        title.getStyleClass().add("exit-title");
        average.getStyleClass().add("exit-meta");
        HBox header = new HBox(8, title, average);
        header.setAlignment(Pos.BASELINE_LEFT);

        list.getStyleClass().add("exit-list");
        list.setFocusTraversable(false);
        list.setPlaceholder(new Label("Nobody has left yet."));
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(header, list);
        clear();
    }

    /**
     * @param toClock converts a System.nanoTime() value to the simulation clock in ms
     */
    public void update(List<CustomerSnapshot> customers, LongUnaryOperator toClock) {
        List<CustomerSnapshot> left = customers.stream()
                .filter(c -> c.state() == CustomerState.COMPLETED)
                .sorted(Comparator.comparingLong(CustomerSnapshot::finishedNanos).reversed())
                .toList();
        if (left.size() == shownCount) {
            return;   // only rebuild when someone new has left
        }
        shownCount = left.size();
        title.setText("Left the laundry · " + left.size());
        average.setText(left.isEmpty() ? "" : "avg visit " + TimeFormat.seconds(
                left.stream().mapToLong(CustomerSnapshot::totalTimeMs).average().orElse(0)));
        rows.setAll(left.stream()
                .map(c -> String.format("%s  left %s  took %s", CustomerStage.shortId(c.number()),
                        TimeFormat.clock(toClock.applyAsLong(c.finishedNanos())), TimeFormat.seconds(c.totalTimeMs())))
                .toList());
    }

    public void clear() {
        shownCount = -1;
        title.setText("Left the laundry · 0");
        average.setText("");
        rows.clear();
    }
}
