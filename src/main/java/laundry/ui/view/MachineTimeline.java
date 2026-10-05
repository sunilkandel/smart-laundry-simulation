package laundry.ui.view;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import laundry.model.EventType;
import laundry.model.MachineType;
import laundry.model.SimulationEvent;

/**
 * Timeline of every machine over the run, drawn from the real event log: one row per machine,
 * one bar per customer cycle. Bars that overlap in time are machines working at the same moment,
 * which makes the concurrency of the simulation directly visible.
 */
public final class MachineTimeline extends VBox {

    private static final double LABEL_WIDTH = 84;
    private static final double AXIS_HEIGHT = 18;
    private static final Color WASH = Color.web("#2B63A8");
    private static final Color DRY = Color.web("#AE4C13");
    private static final Color PAY = Color.web("#6941A8");
    private static final Color FAIL = Color.web("#E00000");
    private static final Color RESET = Color.web("#FFD6D6");
    private static final Color OFF = Color.web("#3D3D3D");
    private static final Color GRID = Color.web("#E3E6EA");
    private static final Color TEXT = Color.web("#59616B");

    /** One drawn interval on a machine's row. */
    private enum Kind { CYCLE, FAILED_CYCLE, RESET, OUT_OF_ORDER }

    private record Bar(String machine, long startMs, long endMs, Kind kind, String customer) {
    }

    private final Canvas canvas = new Canvas();
    private List<String> machines = List.of();
    private Map<String, MachineType> types = Map.of();
    private List<Bar> bars = List.of();
    private long endMs;

    public MachineTimeline() {
        getStyleClass().add("timeline-panel");
        Label explain = new Label("Each row is a machine and each bar one customer's cycle. Bars that overlap "
                + "in time are machines working at the same moment.");
        explain.getStyleClass().add("section-meta");
        FlowPane legend = new FlowPane(12, 4, swatch(WASH, "Washing"), swatch(DRY, "Drying"), swatch(PAY, "Paying"),
                swatch(FAIL, "Cycle ended by a failure"), swatch(RESET, "Resetting"), swatch(OFF, "Out of order"));
        HBox header = new HBox(16, explain, legend);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("log-header");

        Pane holder = new Pane(canvas);
        holder.getStyleClass().add("timeline-canvas");
        canvas.widthProperty().bind(holder.widthProperty());
        canvas.heightProperty().bind(holder.heightProperty());
        canvas.widthProperty().addListener(o -> draw());
        canvas.heightProperty().addListener(o -> draw());
        holder.setMinHeight(0);
        VBox.setVgrow(holder, Priority.ALWAYS);
        getChildren().addAll(header, holder);
    }

    /**
     * @param machineOrder machine names in display order (washers, dryers, payment points)
     * @param machineTypes type of each machine, for the bar colour
     * @param events       the run's event history, oldest first
     * @param nowMs        current simulation clock (open bars are drawn up to here)
     */
    public void update(List<String> machineOrder, Map<String, MachineType> machineTypes, List<SimulationEvent> events,
                       long nowMs) {
        machines = machineOrder;
        types = machineTypes;
        bars = buildBars(events, nowMs);
        endMs = nowMs;
        draw();
    }

    public void clear() {
        bars = List.of();
        endMs = 0;
        draw();
    }

    private static List<Bar> buildBars(List<SimulationEvent> events, long nowMs) {
        List<Bar> result = new ArrayList<>();
        Map<String, SimulationEvent> openCycle = new HashMap<>();
        Map<String, Long> openReset = new HashMap<>();
        for (SimulationEvent e : events) {
            String machine = e.resource();
            if (machine == null) {
                continue;
            }
            switch (e.type()) {
                case ACQUIRED -> openCycle.put(machine, e);
                case RELEASED -> close(result, openCycle.remove(machine), e.elapsedMs(), Kind.CYCLE);
                case FAILURE -> {
                    close(result, openCycle.remove(machine), e.elapsedMs(), Kind.FAILED_CYCLE);
                    openReset.put(machine, e.elapsedMs());
                }
                case MACHINE_RESET -> {
                    Long start = openReset.remove(machine);
                    if (start != null) {
                        result.add(new Bar(machine, start, e.elapsedMs(), Kind.RESET, null));
                    }
                }
                case BREAKDOWN -> {
                    Long start = openReset.remove(machine);
                    if (start != null) {
                        result.add(new Bar(machine, start, e.elapsedMs(), Kind.RESET, null));
                    }
                    result.add(new Bar(machine, e.elapsedMs(), Long.MAX_VALUE, Kind.OUT_OF_ORDER, null));
                }
                default -> { }
            }
        }
        // Cycles and resets still running are drawn up to "now".
        openCycle.values().forEach(open -> close(result, open, nowMs, Kind.CYCLE));
        openReset.forEach((machine, start) -> result.add(new Bar(machine, start, nowMs, Kind.RESET, null)));
        return result;
    }

    private static void close(List<Bar> result, SimulationEvent opened, long endMs, Kind kind) {
        if (opened != null) {
            result.add(new Bar(opened.resource(), opened.elapsedMs(), endMs, kind, opened.subject()));
        }
    }

    private void draw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(Color.WHITE);
        g.fillRect(0, 0, width, height);
        if (machines.isEmpty() || width < LABEL_WIDTH + 40 || height < AXIS_HEIGHT + 20) {
            return;
        }
        double rowHeight = Math.max(8, (height - AXIS_HEIGHT - 6) / machines.size());
        double plotWidth = width - LABEL_WIDTH - 12;
        long span = Math.max(endMs, 10_000);
        Map<String, Integer> rowOf = new HashMap<>();
        for (int i = 0; i < machines.size(); i++) {
            rowOf.put(machines.get(i), i);
        }

        // rows, labels and group separators
        g.setFont(Font.font("Inter", 11));
        g.setTextBaseline(VPos.CENTER);
        g.setTextAlign(TextAlignment.LEFT);
        MachineType previous = null;
        for (int i = 0; i < machines.size(); i++) {
            double y = 3 + i * rowHeight;
            MachineType type = types.get(machines.get(i));
            g.setStroke(GRID);
            g.setLineWidth(type != previous && i > 0 ? 1.5 : 0.6);
            g.strokeLine(0, y, width, y);
            previous = type;
            g.setFill(TEXT);
            g.fillText(machines.get(i), 8, y + rowHeight / 2);
        }

        // time axis: a tick every 10 s (20 s for long runs)
        long step = span > 120_000 ? 20_000 : 10_000;
        g.setFont(Font.font("JetBrains Mono", 10));
        g.setTextAlign(TextAlignment.CENTER);
        double axisY = height - AXIS_HEIGHT / 2;
        for (long t = 0; t <= span; t += step) {
            double x = LABEL_WIDTH + plotWidth * t / span;
            g.setStroke(GRID);
            g.setLineWidth(0.6);
            g.strokeLine(x, 3, x, height - AXIS_HEIGHT);
            g.setFill(TEXT);
            g.fillText((t / 1000) + "s", x, axisY);
        }

        // bars
        g.setFont(Font.font("JetBrains Mono", 10));
        for (Bar bar : bars) {
            Integer row = rowOf.get(bar.machine());
            if (row == null) {
                continue;
            }
            double x1 = LABEL_WIDTH + plotWidth * bar.startMs() / span;
            double x2 = LABEL_WIDTH + plotWidth * Math.min(bar.endMs(), endMs) / span;
            double y = 3 + row * rowHeight + 2;
            double h = rowHeight - 4;
            double w = Math.max(1.5, x2 - x1);
            switch (bar.kind()) {
                case CYCLE -> g.setFill(colourOf(types.get(bar.machine())));
                case FAILED_CYCLE -> g.setFill(FAIL);
                case RESET -> g.setFill(RESET);
                case OUT_OF_ORDER -> g.setFill(OFF);
            }
            g.fillRoundRect(x1, y, w, h, 3, 3);
            String label = bar.kind() == Kind.OUT_OF_ORDER ? "out of order"
                    : bar.customer() == null ? null : "C" + bar.customer().substring(bar.customer().length() - 2);
            if (label != null && w > label.length() * 6.2 + 4 && h >= 10) {
                g.setFill(Color.WHITE);
                g.fillText(label, x1 + w / 2, y + h / 2);
            }
        }
    }

    private static Color colourOf(MachineType type) {
        return switch (type == null ? MachineType.WASHER : type) {
            case WASHER -> WASH;
            case DRYER -> DRY;
            case PAYMENT -> PAY;
        };
    }

    private static HBox swatch(Color colour, String text) {
        Region box = new Region();
        box.setMinSize(12, 10);
        box.setMaxSize(12, 10);
        box.setStyle("-fx-background-color: " + toHex(colour) + "; -fx-background-radius: 2;");
        Label label = new Label(text);
        label.getStyleClass().add("legend-label");
        HBox item = new HBox(4, box, label);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    private static String toHex(Color c) {
        return String.format("#%02X%02X%02X", (int) (c.getRed() * 255), (int) (c.getGreen() * 255),
                (int) (c.getBlue() * 255));
    }
}
