package laundry.ui.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import laundry.model.CustomerSnapshot;

/**
 * All customers in one compact grid (C01..C50), each tile coloured by where that customer is right
 * now. Clicking a tile selects the customer, whose full journey is then shown in the journey panel.
 */
public final class CustomerBoard extends VBox {

    private static final int COLUMNS = 10;
    private static final double TILE_WIDTH = 48;
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    private final GridPane grid = new GridPane();
    private final List<Tile> tiles = new ArrayList<>();
    private final Label summary = new Label();
    private IntConsumer onSelect = number -> { };
    private int selected;

    /** A tile keeps its labels so a refresh only changes text and style, never rebuilds nodes. */
    private record Tile(VBox box, Label where) {
    }

    public CustomerBoard() {
        getStyleClass().add("customer-board");
        Label title = new Label("All customers");
        title.getStyleClass().add("panel-title");
        summary.getStyleClass().add("panel-meta");
        Label hint = new Label("click a tile to follow a customer");
        hint.getStyleClass().add("panel-hint");
        HBox header = new HBox(8, title, summary, hint);
        header.setAlignment(Pos.BASELINE_LEFT);

        grid.getStyleClass().add("board-grid");
        grid.setHgap(4);
        grid.setVgap(4);
        getChildren().addAll(header, legend(), grid);
        setCustomerCount(50);
    }

    public void setOnSelect(IntConsumer listener) {
        onSelect = listener;
    }

    public void setCustomerCount(int count) {
        if (tiles.size() == count) {
            return;
        }
        grid.getChildren().clear();
        tiles.clear();
        for (int number = 1; number <= count; number++) {
            Label id = new Label(CustomerStage.shortId(number));
            id.getStyleClass().add("tile-id");
            Label where = new Label();
            where.getStyleClass().add("tile-where");
            VBox box = new VBox(0, id, where);
            box.getStyleClass().add("customer-tile");
            box.setMinWidth(TILE_WIDTH);
            box.setPrefWidth(TILE_WIDTH);
            box.setMaxWidth(TILE_WIDTH);
            box.setCursor(Cursor.HAND);
            int customerNumber = number;
            box.setOnMouseClicked(e -> select(customerNumber));
            grid.add(box, (number - 1) % COLUMNS, (number - 1) / COLUMNS);
            tiles.add(new Tile(box, where));
        }
        clear();
    }

    public void select(int number) {
        selected = number;
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).box().pseudoClassStateChanged(SELECTED, i + 1 == number);
        }
        onSelect.accept(number);
    }

    public int selected() {
        return selected;
    }

    public void update(List<CustomerSnapshot> customers) {
        boolean[] arrived = new boolean[tiles.size()];
        for (CustomerSnapshot customer : customers) {
            int index = customer.number() - 1;
            if (index < 0 || index >= tiles.size()) {
                continue;
            }
            arrived[index] = true;
            show(tiles.get(index), CustomerStage.of(customer), CustomerStage.whereabouts(customer));
        }
        for (int i = 0; i < tiles.size(); i++) {
            if (!arrived[i]) {
                show(tiles.get(i), CustomerStage.NOT_ARRIVED, "—");
            }
        }
        summary.setText(customers.size() + " of " + tiles.size() + " arrived");
    }

    public void clear() {
        for (Tile tile : tiles) {
            show(tile, CustomerStage.NOT_ARRIVED, "—");
        }
        summary.setText("0 of " + tiles.size() + " arrived");
    }

    private static void show(Tile tile, CustomerStage stage, String where) {
        tile.where().setText(where);
        ObservableList<String> classes = tile.box().getStyleClass();
        if (classes.size() != 2 || !classes.get(1).equals(stage.styleClass())) {
            classes.setAll("customer-tile", stage.styleClass());
        }
    }

    private static FlowPane legend() {
        FlowPane legend = new FlowPane(10, 4);
        legend.getStyleClass().add("board-legend");
        for (CustomerStage stage : CustomerStage.values()) {
            Region swatch = new Region();
            swatch.getStyleClass().addAll("legend-swatch", stage.styleClass());
            Label label = new Label(stage.label());
            label.getStyleClass().add("legend-label");
            HBox item = new HBox(4, swatch, label);
            item.setAlignment(Pos.CENTER_LEFT);
            legend.getChildren().add(item);
        }
        return legend;
    }
}
