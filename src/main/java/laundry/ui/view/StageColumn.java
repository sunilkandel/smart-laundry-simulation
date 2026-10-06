package laundry.ui.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongUnaryOperator;

import javafx.animation.AnimationTimer;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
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
    /** Approximate width of one queue chip plus its gap, used to fit the chips into two rows. */
    private static final double CHIP_WIDTH = 39;
    private static final double CHIP_HEIGHT = 19;

    private final Label usage = new Label();
    private final Label queueTitle = new Label();
    private final FlowPane chips = new FlowPane(4, 4);
    private final GridPane cards = new GridPane();
    private static final int MAX_CARD_COLUMNS = 2;
    private int cardColumns = MAX_CARD_COLUMNS;
    // Redraws the machine drawings about 30 times a second; only machines in use actually repaint.
    private final AnimationTimer animation = new AnimationTimer() {
        private long last;

        @Override
        public void handle(long now) {
            if (now - last < 33_000_000L) {
                return;
            }
            last = now;
            for (MachineCard card : cardViews) {   // only machines in use actually repaint
                card.animate(now);
            }
        }
    };
    private final Label note = new Label();
    private final List<MachineCard> cardViews = new ArrayList<>();
    private final List<String> shownNames = new ArrayList<>();
    private boolean stretchMachines = true;
    private Function<MachineSnapshot, MachineLifetime> lifetimeSource = m -> MachineLifetime.NONE;

    public StageColumn(int step, String title, String stageClass) {
        getStyleClass().addAll("stage-column", stageClass);
        // Same preferred width for all three columns, so the extra space is shared equally.
        setMinWidth(MIN_WIDTH);
        setPrefWidth(MIN_WIDTH);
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
        // The queue and the owner note are never squeezed; only the filler (exit list) gives way.
        queue.setMinHeight(Region.USE_PREF_SIZE);

        note.getStyleClass().add("stage-note");
        note.setWrapText(true);
        note.setMaxWidth(Double.MAX_VALUE);
        note.setMinHeight(Region.USE_PREF_SIZE);
        note.setManaged(false);
        note.setVisible(false);

        cards.setHgap(6);
        cards.setVgap(8);
        VBox.setVgrow(cards, Priority.ALWAYS);
        getChildren().addAll(header, queue, cards, note);
        showQueue(List.of());
        animation.start();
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
            } else if (machine.status().isInService()) {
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
        // The filler asks for little and grows into whatever is left, so the machines keep their size.
        if (filler instanceof Region region) {
            region.setMinHeight(40);
            region.setPrefHeight(60);
        }
        getChildren().add(filler);
    }

    /** How a note under the machines looks: plain information, a machine that is off, or an alert. */
    public enum NoteStyle { INFO, OFF, ALERT }

    /** Optional banner under the machines (the payment situation in the congested scenario). */
    public void setNote(String text, NoteStyle style) {
        boolean show = text != null && !text.isEmpty();
        note.setText(show ? text : "");
        note.setVisible(show);
        note.setManaged(show);
        note.getStyleClass().setAll("label", "stage-note", switch (style) {
            case INFO -> "note-info";
            case OFF -> "note-off";
            case ALERT -> "note-alert";
        });
    }

    public void clear() {
        cards.getChildren().clear();
        cards.getRowConstraints().clear();
        cardViews.clear();
        shownNames.clear();
        usage.setText("");
        setNote(null, NoteStyle.INFO);
        showQueue(List.of());
    }

    private void showQueue(List<String> waitingIds) {
        queueTitle.setText("Queue · " + waitingIds.size() + " waiting");
        List<Label> labels = new ArrayList<>();
        // At most two rows of chips (the last places show "+N more"), so a long queue never pushes
        // into the machines below; the exact count is in the queue title.
        double available = chips.getWidth() > 0 ? chips.getWidth() : 200;
        int perRow = Math.max(3, (int) (available / CHIP_WIDTH));
        int capacity = 2 * perRow;
        int shown = waitingIds.size() <= capacity ? waitingIds.size() : capacity - 2;   // "+N more" is wider than a chip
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
        // JavaFX sizes a wrapping FlowPane inside a VBox as if it had one row, so the second row would
        // slide under the machines; reserve the height of the rows actually shown.
        int rows = labels.size() <= perRow ? 1 : 2;
        chips.setMinHeight(rows * CHIP_HEIGHT + (rows - 1) * chips.getVgap());
    }

    private void rebuildCardsIfMachinesChanged(List<MachineSnapshot> machines) {
        List<String> names = machines.stream().map(MachineSnapshot::name).toList();
        if (names.equals(shownNames)) {
            return;
        }
        cards.getChildren().clear();
        cards.getRowConstraints().clear();
        cardViews.clear();
        shownNames.clear();
        shownNames.addAll(names);
        // Washers and dryers sit two to a row so they can share the column's height. Two kiosks are
        // stacked one per row instead, which gives the terminal drawing the full column width.
        cardColumns = !stretchMachines && names.size() <= 2 ? 1 : MAX_CARD_COLUMNS;
        cards.getColumnConstraints().clear();
        for (int c = 0; c < cardColumns; c++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / cardColumns);
            column.setFillWidth(true);
            cards.getColumnConstraints().add(column);
        }
        int rows = (names.size() + cardColumns - 1) / cardColumns;
        for (int r = 0; r < rows; r++) {
            RowConstraints row = new RowConstraints();
            // Washers and dryers share the column's full height; kiosks keep their natural size.
            row.setVgrow(stretchMachines ? Priority.ALWAYS : Priority.NEVER);
            row.setFillHeight(true);
            if (stretchMachines) {
                row.setPercentHeight(100.0 / rows);
            }
            cards.getRowConstraints().add(row);
        }
        for (int i = 0; i < names.size(); i++) {
            MachineCard card = new MachineCard(names.get(i));
            card.setLifetimeSource(lifetimeSource);
            card.setMaxWidth(Double.MAX_VALUE);
            card.setMaxHeight(Double.MAX_VALUE);
            cardViews.add(card);
            // A card left alone on the last row takes the full width (e.g. the owner's desk under the
            // two broken kiosks), so a working machine is never drawn smaller than the ones beside it.
            boolean aloneOnLastRow = cardColumns > 1 && i == names.size() - 1 && i % cardColumns == 0;
            card.setWide(aloneOnLastRow);
            cards.add(card, i % cardColumns, i / cardColumns, aloneOnLastRow ? cardColumns : 1, 1);
        }
    }
}
