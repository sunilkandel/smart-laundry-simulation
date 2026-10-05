package laundry.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;

/** One area of the laundry floor (washers, dryers or payment): header, queue line and machine cards. */
final class MachineSection extends VBox {

    private static final int MAX_QUEUE_IDS_SHOWN = 10;
    private static final double TILE_GAP = 8;
    private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");

    private final Label usage = new Label();
    private final Label queue = new Label();
    private final TilePane tiles = new TilePane();
    private final List<MachineCard> cards = new ArrayList<>();
    private final List<String> shownNames = new ArrayList<>();

    MachineSection(String title, int columns) {
        getStyleClass().add("machine-section");
        Label heading = new Label(title);
        heading.getStyleClass().add("section-title");
        usage.getStyleClass().add("section-meta");
        VBox header = new VBox(1, heading, usage);

        tiles.setPrefColumns(columns);
        tiles.setHgap(TILE_GAP);
        tiles.setVgap(TILE_GAP);
        // Never squeeze the grid into fewer columns than designed; the floor scrolls instead.
        double gridWidth = columns * MachineCard.WIDTH + (columns - 1) * TILE_GAP;
        tiles.setMinWidth(gridWidth);
        tiles.setPrefWidth(gridWidth);

        queue.getStyleClass().add("queue-line");
        queue.setWrapText(true);
        queue.setPrefWidth(gridWidth);
        queue.setMaxWidth(gridWidth);
        setMinWidth(Region.USE_PREF_SIZE);
        getChildren().addAll(header, tiles, queue);
    }

    /**
     * @param waitingIds customers waiting for this resource, longest wait first
     * @param offlineNote text for out-of-service machines, may depend on the machine
     */
    void update(List<MachineSnapshot> machines, List<String> waitingIds, Function<MachineSnapshot, String> offlineNote) {
        rebuildCardsIfMachinesChanged(machines);
        int busy = 0;
        int inService = 0;
        for (int i = 0; i < machines.size(); i++) {
            MachineSnapshot machine = machines.get(i);
            cards.get(i).show(machine, offlineNote.apply(machine));
            if (machine.status() == MachineStatus.BUSY) {
                busy++;
            }
            if (machine.status() != MachineStatus.OUT_OF_SERVICE) {
                inService++;
            }
        }
        String inUse = inService == 0 ? "None in service" : busy + " of " + inService + " in use";
        usage.setText(inUse + " · " + waitingIds.size() + " waiting");
        queue.setText(waitingIds.isEmpty() ? "Queue: empty" : "Queue: " + abbreviate(waitingIds));
        queue.pseudoClassStateChanged(WAITING, !waitingIds.isEmpty());
    }

    void clear() {
        tiles.getChildren().clear();
        cards.clear();
        shownNames.clear();
        usage.setText("");
        queue.setText("Queue: empty");
    }

    private void rebuildCardsIfMachinesChanged(List<MachineSnapshot> machines) {
        List<String> names = machines.stream().map(MachineSnapshot::name).toList();
        if (names.equals(shownNames)) {
            return;
        }
        tiles.getChildren().clear();
        cards.clear();
        shownNames.clear();
        shownNames.addAll(names);
        for (String name : names) {
            MachineCard card = new MachineCard(name);
            cards.add(card);
            tiles.getChildren().add(card);
        }
    }

    private static String abbreviate(List<String> ids) {
        List<String> shown = ids.subList(0, Math.min(ids.size(), MAX_QUEUE_IDS_SHOWN));
        String text = String.join(", ", shown);
        return ids.size() > shown.size() ? text + "  +" + (ids.size() - shown.size()) + " more" : text;
    }
}
