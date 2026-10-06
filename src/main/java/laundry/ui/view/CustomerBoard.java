package laundry.ui.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import javafx.util.Duration;

import laundry.model.CustomerSnapshot;
import laundry.util.TimeFormat;

/**
 * All customers in one compact grid (C01..C50), each tile coloured by where that customer is right
 * now. Clicking a tile selects the customer, whose full journey is then shown in the journey panel.
 */
public final class CustomerBoard extends VBox {

    private static final int COLUMNS = 10;
    private static final double TILE_WIDTH = 32;   // just the number; colour and tooltip say the rest
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    private final GridPane grid = new GridPane();
    private final List<Tile> tiles = new ArrayList<>();
    private final Label summary = new Label();
    private IntConsumer onSelect = number -> { };
    private int selected;

    /**
     * A tile keeps its labels so a refresh only changes text and style, never rebuilds nodes. The
     * latest snapshot is kept so the tooltip text is built only when the tooltip is actually shown.
     */
    private static final class Tile {
        private final VBox box;
        private final int number;
        private CustomerSnapshot latest;

        private Tile(VBox box, int number) {
            this.box = box;
            this.number = number;
        }

        VBox box() {
            return box;
        }


        String tooltipText() {
            return latest == null ? String.format("Customer-%02d has not arrived yet", number) : describe(latest);
        }
    }

    public CustomerBoard() {
        getStyleClass().add("customer-board");
        Label title = new Label("All customers");
        title.getStyleClass().add("panel-title");
        summary.getStyleClass().add("panel-meta");
        title.setMinWidth(Region.USE_PREF_SIZE);
        summary.setMinWidth(Region.USE_PREF_SIZE);
        Label hint = new Label("click to follow");
        hint.setMinWidth(0);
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
            VBox box = new VBox(0, id);
            box.setAlignment(javafx.geometry.Pos.CENTER);
            box.getStyleClass().add("customer-tile");
            box.setMinWidth(TILE_WIDTH);
            box.setPrefWidth(TILE_WIDTH);
            box.setMaxWidth(TILE_WIDTH);
            box.setCursor(Cursor.HAND);
            int customerNumber = number;
            box.setOnMouseClicked(e -> select(customerNumber));
            Tile tile = new Tile(box, number);
            Tooltip tooltip = new Tooltip();
            tooltip.setShowDelay(Duration.millis(250));
            tooltip.setOnShowing(e -> tooltip.setText(tile.tooltipText()));
            Tooltip.install(box, tooltip);
            grid.add(box, (number - 1) % COLUMNS, (number - 1) / COLUMNS);
            tiles.add(tile);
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
            Tile tile = tiles.get(index);
            tile.latest = customer;
            show(tile, CustomerStage.of(customer));
        }
        for (int i = 0; i < tiles.size(); i++) {
            if (!arrived[i]) {
                tiles.get(i).latest = null;
                show(tiles.get(i), CustomerStage.NOT_ARRIVED);
            }
        }
        summary.setText(customers.size() + " of " + tiles.size() + " arrived");
    }

    public void clear() {
        for (Tile tile : tiles) {
            tile.latest = null;
            show(tile, CustomerStage.NOT_ARRIVED);
        }
        summary.setText("0 of " + tiles.size() + " arrived");
    }

    private static void show(Tile tile, CustomerStage stage) {
        ObservableList<String> classes = tile.box().getStyleClass();
        if (classes.size() != 2 || !classes.get(1).equals(stage.styleClass())) {
            classes.setAll("customer-tile", stage.styleClass());
        }
    }

    private static String describe(CustomerSnapshot c) {
        String where = c.resource() == null || c.state().isTerminal()
                ? c.state().label() : c.state().label() + " · " + c.resource();
        return c.id() + "  (" + c.threadName() + ")\n" + where
                + (c.state().isTerminal() ? "" : " for " + TimeFormat.seconds(c.timeInStateMs()))
                + "\nTotal time " + TimeFormat.seconds(c.totalTimeMs()) + "\nClick to follow this customer";
    }

    private static FlowPane legend() {
        FlowPane legend = new FlowPane(7, 4);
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
