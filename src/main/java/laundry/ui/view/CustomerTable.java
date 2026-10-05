package laundry.ui.view;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.Observable;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import atlantafx.base.theme.Styles;
import atlantafx.base.theme.Tweaks;
import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;
import laundry.util.TimeFormat;

/** Customers who have arrived, still-active ones first, with their live state. Updated only on the FX thread. */
public final class CustomerTable extends TableView<CustomerTable.Row> {

    /** Property-backed row so cells update in place instead of the whole table being rebuilt. */
    static final class Row {
        private final int number;
        private final String id;
        private final String thread;
        private final ObjectProperty<CustomerState> state = new SimpleObjectProperty<>();
        private final StringProperty resource = new SimpleStringProperty();
        private final StringProperty inState = new SimpleStringProperty();
        private final StringProperty total = new SimpleStringProperty();

        Row(CustomerSnapshot snapshot) {
            number = snapshot.number();
            id = snapshot.id();
            thread = snapshot.threadName();
        }

        void update(CustomerSnapshot snapshot) {
            state.set(snapshot.state());
            resource.set(snapshot.resource() == null ? "—" : snapshot.resource());
            inState.set(snapshot.state().isTerminal() ? "—" : TimeFormat.seconds(snapshot.timeInStateMs()));
            total.set(TimeFormat.seconds(snapshot.totalTimeMs()));
        }
    }

    // The extractor re-sorts a row when its state changes, keeping customers still in the laundry on top.
    private final ObservableList<Row> rows = FXCollections.observableArrayList(row -> new Observable[] {row.state});
    private final SortedList<Row> sortedRows = new SortedList<>(rows, Comparator
            .comparing((Row row) -> row.state.get() != null && row.state.get().isTerminal())
            .thenComparingInt(row -> row.number));
    private final Map<String, Row> rowsById = new HashMap<>();

    public CustomerTable() {
        setItems(sortedRows);
        getStyleClass().addAll(Styles.DENSE, Styles.STRIPED, Tweaks.EDGE_TO_EDGE, "customer-table");
        setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        setPlaceholder(new Label("No customers yet. Press Start to open the laundry."));

        TableColumn<Row, String> id = column("Customer", 100);
        id.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().id));
        TableColumn<Row, String> thread = column("Thread", 150);
        thread.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().thread));
        TableColumn<Row, CustomerState> state = new TableColumn<>("State");
        state.setPrefWidth(160);
        state.setSortable(false);
        state.setCellValueFactory(c -> c.getValue().state);
        state.setCellFactory(c -> new StateCell());
        TableColumn<Row, String> resource = column("Resource", 110);
        resource.setCellValueFactory(c -> c.getValue().resource);
        TableColumn<Row, String> inState = column("In state", 70);
        inState.setCellValueFactory(c -> c.getValue().inState);
        TableColumn<Row, String> total = column("Total", 70);
        total.setCellValueFactory(c -> c.getValue().total);
        getColumns().addAll(List.of(id, thread, state, resource, inState, total));
    }

    public void update(List<CustomerSnapshot> customers) {
        for (CustomerSnapshot snapshot : customers) {
            Row row = rowsById.get(snapshot.id());
            if (row == null) {
                row = new Row(snapshot);
                rowsById.put(snapshot.id(), row);
                rows.add(row);
            }
            row.update(snapshot);
        }
    }

    public void clear() {
        rows.clear();
        rowsById.clear();
    }

    private static TableColumn<Row, String> column(String title, double width) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    /** Shows the state as text, coloured by meaning (waiting, active, failure, done). */
    private static final class StateCell extends TableCell<Row, CustomerState> {
        private static final Map<CustomerState.Category, PseudoClass> CLASSES = new HashMap<>();

        static {
            for (CustomerState.Category category : CustomerState.Category.values()) {
                CLASSES.put(category, PseudoClass.getPseudoClass(category.name().toLowerCase()));
            }
        }

        StateCell() {
            getStyleClass().add("state-cell");
        }

        @Override
        protected void updateItem(CustomerState state, boolean empty) {
            super.updateItem(state, empty);
            CLASSES.values().forEach(pc -> pseudoClassStateChanged(pc, false));
            if (empty || state == null) {
                setText(null);
                return;
            }
            setText(state.label());
            pseudoClassStateChanged(CLASSES.get(state.category()), true);
        }
    }
}
