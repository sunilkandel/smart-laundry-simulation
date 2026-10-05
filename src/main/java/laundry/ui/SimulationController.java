package laundry.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import atlantafx.base.theme.Styles;
import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;
import laundry.model.OwnerStatus;
import laundry.model.SimulationEvent;
import laundry.service.LaundrySimulation;
import laundry.util.TimeFormat;

/**
 * Connects the JavaFX window to a {@link LaundrySimulation}.
 *
 * <p>JavaFX thread rule: simulation threads never touch a control. They only
 * <ol>
 *   <li>add events to {@link #pendingEvents} (a lock-free concurrent queue), and</li>
 *   <li>report completion through {@code Platform.runLater}.</li>
 * </ol>
 * Ten times a second the FX thread empties the queue and reads thread-safe snapshots
 * of machines, customers and statistics. Polling at a fixed rate keeps the screen identical to the
 * real state without flooding the FX thread with a runLater call for each of the hundreds of
 * events per run. Nothing on the FX thread sleeps, joins or waits for a machine, so the window
 * stays responsive.
 */
final class SimulationController {

    private static final Duration REFRESH_INTERVAL = Duration.millis(100);

    // UI state below is only touched on the FX Application Thread.
    private LaundrySimulation simulation;
    private boolean stopRequested;

    private final ConcurrentLinkedQueue<SimulationEvent> pendingEvents = new ConcurrentLinkedQueue<>();
    private final Timeline refresher = new Timeline(new KeyFrame(REFRESH_INTERVAL, e -> refresh()));

    private final Label scenario = new Label("No simulation running");
    private final Label status = new Label();
    private final Label clock = new Label("00:00.0");
    private final Button startNormal = new Button("Start simulation");
    private final Button startCongested = new Button("Run congested scenario");
    private final Button stop = new Button("Stop");
    private final Button reset = new Button("Reset");

    private final FlowStrip flowStrip = new FlowStrip();
    private final StageColumn washers = new StageColumn(1, "Washing", "stage-washing");
    private final StageColumn dryers = new StageColumn(2, "Drying", "stage-drying");
    private final StageColumn payment = new StageColumn(3, "Payment", "stage-paying");
    private final CustomerBoard board = new CustomerBoard();
    private final StatisticsPanel statistics = new StatisticsPanel();
    private final CustomerTable customerTable = new CustomerTable();
    private final EventLogPanel eventLog = new EventLogPanel();

    SimulationController() {
        refresher.setCycleCount(Timeline.INDEFINITE);
        startNormal.getStyleClass().add(Styles.ACCENT);
        stop.getStyleClass().add(Styles.DANGER);
        startNormal.setOnAction(e -> start(SimulationConfig.standard()));
        startCongested.setOnAction(e -> start(SimulationConfig.congested()));
        stop.setOnAction(e -> requestStop());
        reset.setOnAction(e -> reset());
        showStatus("Idle", "idle");
        updateControls();
        showIdleFloor();
    }

    /**
     * Layout, read left to right in the order a customer moves:
     * flow summary on top, then the three stages (each with its own queue and machines) side by side,
     * the board of all customers and the statistics on the right, and the log/table tabs at the bottom.
     */
    Parent buildView() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-root");
        root.setTop(new VBox(buildHeader(), flowStrip));

        HBox stages = new HBox(0, washers, arrow(), dryers, arrow(), payment);
        stages.getStyleClass().add("stages");
        stages.setMinWidth(Region.USE_PREF_SIZE);

        VBox side = new VBox(12, board, statistics);
        side.getStyleClass().add("side");
        HBox.setHgrow(side, Priority.ALWAYS);

        HBox work = new HBox(16, stages, side);
        work.getStyleClass().add("work-area");
        ScrollPane workScroll = new ScrollPane(work);
        workScroll.setFitToWidth(true);
        workScroll.setFitToHeight(true);
        workScroll.getStyleClass().add("work-scroll");

        TabPane bottom = new TabPane(new Tab("Event log", eventLog), new Tab("Customer table", customerTable));
        bottom.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        bottom.getSelectionModel().selectFirst();
        bottom.getStyleClass().add("bottom-tabs");

        SplitPane main = new SplitPane(workScroll, bottom);
        main.setOrientation(Orientation.VERTICAL);
        main.setDividerPositions(0.74);
        root.setCenter(main);
        return root;
    }

    private static Label arrow() {
        Label arrow = new Label("›");
        arrow.getStyleClass().add("stage-arrow");
        return arrow;
    }

    private Parent buildHeader() {
        Label title = new Label("Smart Laundry Facility");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("6 washers · 4 dryers · 2 payment kiosks · 50 customers");
        subtitle.getStyleClass().add("app-subtitle");
        VBox titles = new VBox(1, title, subtitle);

        scenario.getStyleClass().add("header-meta");
        clock.getStyleClass().add("clock");
        Label clockCaption = new Label("Elapsed");
        clockCaption.getStyleClass().add("header-meta");
        HBox runInfo = new HBox(10, scenario, status, clockCaption, clock);
        runInfo.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, startNormal, startCongested, stop, reset);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        // Status, clock and buttons keep their full size; only the scenario name may shorten.
        for (Region fixed : List.of(status, clock, clockCaption, buttons, startNormal, startCongested, stop, reset)) {
            fixed.setMinWidth(Region.USE_PREF_SIZE);
        }

        HBox header = new HBox(18, titles, new Separator(Orientation.VERTICAL), runInfo, spacer, buttons);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("app-header");
        return header;
    }

    // --- lifecycle (FX thread) ---

    private void start(SimulationConfig config) {
        if (simulation != null && simulation.phase() == LaundrySimulation.Phase.RUNNING) {
            return;   // buttons are disabled too; this guards against a double click reaching us twice
        }
        clearViews();
        LaundrySimulation next = new LaundrySimulation(config);
        // Runs on simulation threads: only touches the concurrent queue and the console.
        next.events().addListener(pendingEvents::offer);
        next.events().addListener(event -> System.out.println(event.toLogLine()));
        next.onFinished(phase -> Platform.runLater(() -> onFinished(next)));
        simulation = next;
        stopRequested = false;
        scenario.setText(config.scenario().label());
        next.start();
        showStatus("Running", "running");
        refresher.play();
        updateControls();
    }

    private void requestStop() {
        LaundrySimulation current = simulation;
        if (current == null || current.phase() != LaundrySimulation.Phase.RUNNING || stopRequested) {
            return;
        }
        stopRequested = true;
        showStatus("Stopping…", "stopping");
        updateControls();
        // stop() joins the simulation threads, so it must not run on the FX thread.
        Thread stopper = new Thread(current::stop, "Stop-Request");
        stopper.setDaemon(true);
        stopper.start();
    }

    private void onFinished(LaundrySimulation finished) {
        if (finished != simulation) {
            return;   // an older run, already replaced by Reset/Start
        }
        refresh();
        refresher.stop();
        if (finished.phase() == LaundrySimulation.Phase.COMPLETED) {
            showStatus("Completed", "completed");
        } else {
            showStatus("Stopped", "stopped");
        }
        updateControls();
    }

    private void reset() {
        if (simulation != null && simulation.phase() == LaundrySimulation.Phase.RUNNING) {
            return;
        }
        simulation = null;
        refresher.stop();
        clearViews();
        scenario.setText("No simulation running");
        clock.setText("00:00.0");
        showIdleFloor();
        showStatus("Idle", "idle");
        updateControls();
    }

    /** Called when the window closes; blocking here is acceptable because the app is exiting. */
    void shutdown() {
        refresher.stop();
        if (simulation != null) {
            simulation.stop();
        }
    }

    // --- rendering (FX thread) ---

    private void refresh() {
        LaundrySimulation sim = simulation;
        if (sim == null) {
            return;
        }
        List<SimulationEvent> batch = new ArrayList<>();
        for (SimulationEvent event; (event = pendingEvents.poll()) != null; ) {
            batch.add(event);
        }
        eventLog.append(batch);

        List<CustomerSnapshot> customers = sim.customers();
        renderFloor(sim, customers);
        board.update(customers);
        long inside = customers.stream().filter(c -> !c.state().isTerminal()).count();
        statistics.update(sim.statistics(), sim, inside);
        customerTable.update(customers);
        clock.setText(TimeFormat.shortClock(sim.elapsedMillis()));
    }

    private void renderFloor(LaundrySimulation sim, List<CustomerSnapshot> customers) {
        OwnerStatus owner = sim.ownerStatus();
        List<MachineSnapshot> washerStates = sim.machines(MachineType.WASHER);
        List<MachineSnapshot> dryerStates = sim.machines(MachineType.DRYER);
        List<MachineSnapshot> paymentStates = sim.machines(MachineType.PAYMENT);
        washers.update(washerStates, waiting(customers, CustomerState.WAITING_FOR_WASHER), m -> "Out of service");
        dryers.update(dryerStates, waiting(customers, CustomerState.WAITING_FOR_DRYER), m -> "Out of service");
        payment.update(paymentStates, waiting(customers, CustomerState.WAITING_FOR_PAYMENT),
                m -> offlinePaymentNote(m, owner));
        payment.setNote(ownerNote(sim, owner));
        flowStrip.update(customers, sim.config().customerCount(), inService(washerStates), inService(dryerStates),
                inService(paymentStates));
    }

    private static int inService(List<MachineSnapshot> machines) {
        return (int) machines.stream().filter(m -> m.status() != MachineStatus.OUT_OF_SERVICE).count();
    }

    private static String ownerNote(LaundrySimulation sim, OwnerStatus owner) {
        return switch (owner) {
            case NOT_NEEDED -> null;
            case NOT_CALLED -> "Both kiosks are broken today. The owner will be called when "
                    + sim.config().ownerCallQueueLength() + " customers are waiting to pay.";
            case ON_THE_WAY -> "Owner called at " + sim.ownerCalledAtQueueLength()
                    + " waiting and is on the way.";
            case AT_COUNTER -> "Owner arrived (called at " + sim.ownerCalledAtQueueLength()
                    + " waiting) and is taking payments at the Owner-Desk.";
        };
    }

    /** Before a run, show the empty laundry. A simulation that is never started creates no threads. */
    private void showIdleFloor() {
        renderFloor(new LaundrySimulation(SimulationConfig.standard()), List.of());
    }

    private static String offlinePaymentNote(MachineSnapshot machine, OwnerStatus owner) {
        if (!SimulationConfig.OWNER_COUNTER.equals(machine.name())) {
            return "Broken for the day";
        }
        return switch (owner) {
            case NOT_CALLED -> "Opens when the owner arrives";
            case ON_THE_WAY -> "Owner on the way";
            default -> "Closed";
        };
    }

    /** IDs of customers in the given waiting state, longest wait first (the semaphore is FIFO). */
    private static List<String> waiting(List<CustomerSnapshot> customers, CustomerState state) {
        return customers.stream()
                .filter(c -> c.state() == state)
                .sorted(Comparator.comparingLong(CustomerSnapshot::timeInStateMs).reversed())
                .map(c -> CustomerStage.shortId(c.number()))
                .toList();
    }

    private void clearViews() {
        pendingEvents.clear();
        washers.clear();
        dryers.clear();
        payment.clear();
        board.clear();
        flowStrip.clear(SimulationConfig.standard().customerCount());
        statistics.clear();
        customerTable.clear();
        eventLog.clear();
    }

    private void showStatus(String text, String styleClass) {
        status.setText(text);
        status.getStyleClass().setAll("label", "status-chip", "status-" + styleClass);
    }

    private void updateControls() {
        boolean running = simulation != null && simulation.phase() == LaundrySimulation.Phase.RUNNING;
        startNormal.setDisable(running);
        startCongested.setDisable(running);
        stop.setDisable(!running || stopRequested);
        reset.setDisable(running || simulation == null);
    }
}
