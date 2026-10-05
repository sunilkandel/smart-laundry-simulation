package laundry.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;

/**
 * One step of the journey (washing, drying or payment): the step's own queue of waiting customers
 * on top, then its machines. Each step has its own colour tint so the three are easy to tell apart.
 */
final class StageColumn extends VBox {

    static final double WIDTH = 214;
    private static final int MAX_CHIPS = 18;

    private final Label usage = new Label();
    private final Label queueTitle = new Label();
    private final FlowPane chips = new FlowPane(4, 4);
    private final VBox cards = new VBox(6);
    private final Label note = new Label();
    private final List<MachineCard> cardViews = new ArrayList<>();
    private final List<String> shownNames = new ArrayList<>();

    StageColumn(int step, String title, String stageClass) {
        getStyleClass().addAll("stage-column", stageClass);
        setMinWidth(WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);

        Label number = new Label(String.valueOf(step));
        number.getStyleClass().add("step-number");
        Label heading = new Label(title);
        heading.getStyleClass().add("stage-title");
        usage.getStyleClass().add("stage-usage");
        HBox header = new HBox(8, number, new VBox(0, heading, usage));
        header.setAlignment(Pos.CENTER_LEFT);

        queueTitle.getStyleClass().add("queue-title");
        chips.getStyleClass().add("queue-chips");
        chips.setPrefWrapLength(WIDTH - 36);
        VBox queue = new VBox(5, queueTitle, chips);
        queue.getStyleClass().add("queue-box");

        Label machinesTitle = new Label("Machines");
        machinesTitle.getStyleClass().add("queue-title");
        note.getStyleClass().add("stage-note");
        note.setWrapText(true);
        note.setManaged(false);
        note.setVisible(false);

        getChildren().addAll(header, queue, machinesTitle, cards, note);
        showQueue(List.of());
    }

    /**
     * @param waitingIds  customers in this step's queue, longest wait first
     * @param offlineNote text for out-of-service machines
     */
    void update(List<MachineSnapshot> machines, List<String> waitingIds, Function<MachineSnapshot, String> offlineNote) {
        rebuildCardsIfMachinesChanged(machines);
        int busy = 0;
        int inService = 0;
        for (int i = 0; i < machines.size(); i++) {
            MachineSnapshot machine = machines.get(i);
            cardViews.get(i).show(machine, offlineNote.apply(machine));
            if (machine.status() == MachineStatus.BUSY) {
                busy++;
            }
            if (machine.status() != MachineStatus.OUT_OF_SERVICE) {
                inService++;
            }
        }
        usage.setText(inService == 0 ? "No machine in service" : busy + " of " + inService + " busy");
        showQueue(waitingIds);
    }

    /** Optional banner under the machines (used for the owner in the congested scenario). */
    void setNote(String text) {
        boolean show = text != null && !text.isEmpty();
        note.setText(show ? text : "");
        note.setVisible(show);
        note.setManaged(show);
    }

    void clear() {
        cards.getChildren().clear();
        cardViews.clear();
        shownNames.clear();
        usage.setText("");
        setNote(null);
        showQueue(List.of());
    }

    private void showQueue(List<String> waitingIds) {
        queueTitle.setText("Queue · " + waitingIds.size() + " waiting");
        List<Label> labels = new ArrayList<>();
        int shown = Math.min(waitingIds.size(), MAX_CHIPS);
        for (int i = 0; i < shown; i++) {
            Label chip = new Label(waitingIds.get(i));
            chip.getStyleClass().add("queue-chip");
            labels.add(chip);
        }
        if (waitingIds.size() > shown) {
            Label more = new Label("+" + (waitingIds.size() - shown) + " more");
            more.getStyleClass().addAll("queue-chip", "queue-more");
            labels.add(more);
        }
        if (labels.isEmpty()) {
            Label empty = new Label("Nobody waiting");
            empty.getStyleClass().add("queue-empty");
            labels.add(empty);
        }
        chips.getChildren().setAll(labels);
    }

    private void rebuildCardsIfMachinesChanged(List<MachineSnapshot> machines) {
        List<String> names = machines.stream().map(MachineSnapshot::name).toList();
        if (names.equals(shownNames)) {
            return;
        }
        cards.getChildren().clear();
        cardViews.clear();
        shownNames.clear();
        shownNames.addAll(names);
        for (String name : names) {
            MachineCard card = new MachineCard(name);
            cardViews.add(card);
            cards.getChildren().add(card);
        }
    }
}
