package laundry.ui.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongUnaryOperator;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import laundry.history.MachineLifetime;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.util.TimeFormat;

/**
 * One step of the journey (washing, drying or payment): the step's own queue of waiting customers
 * on top, then its machines. The three columns share the width equally. Machines either stretch to
 * fill the column (washers, dryers) or keep their natural height with a panel filling the rest
 * (payment, where the exit list shows who has left).
 */
public final class StageColumn extends VBox {

    private static final double MIN_WIDTH = 240;
    private static final int MAX_CHIPS = 21;

    private final Label usage = new Label();
    private final Label queueTitle = new Label();
    private final FlowPane chips = new FlowPane(4, 4);
    private final VBox cards = new VBox(6);
    private final Label note = new Label();
    private final List<MachineCard> cardViews = new ArrayList<>();
    private final List<String> shownNames = new ArrayList<>();
    private boolean stretchMachines = true;
    private Function<MachineSnapshot, MachineLifetime> lifetimeSource = m -> MachineLifetime.NONE;

    public StageColumn(int step, String title, String stageClass) {
        getStyleClass().addAll("stage-column", stageClass);
        setMinWidth(MIN_WIDTH);
        setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(this, Priority.ALWAYS);

        Label number = new Label(String.valueOf(step));
        number.getStyleClass().add("step-number");
        Label heading = new Label(title);
        heading.getStyleClass().add("stage-title");
        usage.getStyleClass().add("stage-usage");
        HBox header = new HBox(8, number, new VBox(0, heading, usage));
        header.setAlignment(Pos.CENTER_LEFT);

        queueTitle.getStyleClass().add("queue-title");
        chips.getStyleClass().add("queue-chips");
        chips.prefWrapLengthProperty().bind(widthProperty().subtract(40));
        VBox queue = new VBox(5, queueTitle, chips);
        queue.getStyleClass().add("queue-box");

        note.getStyleClass().add("stage-note");
        note.setWrapText(true);
        note.setManaged(false);
        note.setVisible(false);

        VBox.setVgrow(cards, Priority.ALWAYS);
        getChildren().addAll(header, queue, cards, note);
        showQueue(List.of());
    }

    /**
     * @param waitingIds    customers in this step's queue, longest wait first
     * @param offlineNote   text for out-of-service machines
     * @param averageWaitMs average time customers have queued for this step so far
     * @param elapsedMs     simulation time so far (for each machine's busy percentage)
     */
    public void update(List<MachineSnapshot> machines, List<String> waitingIds,
                       Function<MachineSnapshot, String> offlineNote, double averageWaitMs, long elapsedMs,
                       LongUnaryOperator toClock) {
        rebuildCardsIfMachinesChanged(machines);
        int busy = 0;
        int inService = 0;
        int broken = 0;
        for (int i = 0; i < machines.size(); i++) {
            MachineSnapshot machine = machines.get(i);
            cardViews.get(i).show(machine, offlineNote.apply(machine), elapsedMs, toClock);
            if (machine.status() == MachineStatus.BUSY) {
                busy++;
            }
            if (machine.status() == MachineStatus.BROKEN_DOWN) {
                broken++;
            } else if (machine.status() != MachineStatus.OUT_OF_SERVICE) {
                inService++;
            }
        }
        String inUse = inService == 0 ? "No machine in service" : busy + " of " + inService + " busy";
        usage.setText(inUse + (broken > 0 ? " · " + broken + " broken" : "")
                + " · avg wait " + TimeFormat.seconds(averageWaitMs));
        showQueue(waitingIds);
    }

    /** Source of each machine's all-time totals for its detail panel. */
    public void setLifetimeSource(Function<MachineSnapshot, MachineLifetime> source) {
        lifetimeSource = source;
        cardViews.forEach(card -> card.setLifetimeSource(source));
    }

    /** Instead of stretching the machines, keep them compact and let {@code filler} take the remaining height. */
    public void useFiller(Node filler) {
        stretchMachines = false;
        VBox.setVgrow(cards, Priority.NEVER);
        VBox.setVgrow(filler, Priority.ALWAYS);
        getChildren().add(filler);
    }

    /** Optional banner under the machines (the owner's status in the congested scenario). */
    public void setNote(String text, boolean attention) {
        boolean show = text != null && !text.isEmpty();
        note.setText(show ? text : "");
        note.setVisible(show);
        note.setManaged(show);
        note.getStyleClass().setAll("label", "stage-note", attention ? "note-off" : "note-info");
    }

    public void clear() {
        cards.getChildren().clear();
        cardViews.clear();
        shownNames.clear();
        usage.setText("");
        setNote(null, false);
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
            more.getStyleClass().add("queue-more");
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
            card.setLifetimeSource(lifetimeSource);
            if (stretchMachines) {
                VBox.setVgrow(card, Priority.ALWAYS);
            }
            cardViews.add(card);
            cards.getChildren().add(card);
        }
    }
}
