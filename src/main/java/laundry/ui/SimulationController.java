package laundry.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.collections.FXCollections;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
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
import javafx.util.StringConverter;

import laundry.config.Scenario;
import laundry.config.SimulationConfig;
import laundry.model.CustomerSnapshot;
import laundry.model.CustomerState;
import laundry.model.JourneyStep;
import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;
import laundry.model.OwnerStatus;
import laundry.model.SimulationEvent;
import laundry.model.StatisticsSnapshot;
import laundry.service.LaundrySimulation;
import laundry.history.MachineHistoryStore;
import laundry.history.MachineLifetime;
import laundry.report.ReportExporter;
import laundry.report.RunReport;
import laundry.ui.view.CustomerBoard;
import laundry.ui.view.CustomerStage;
import laundry.ui.view.CustomerTable;
import laundry.ui.view.EventLogPanel;
import laundry.ui.view.ExitPanel;
import laundry.ui.view.FlowStrip;
import laundry.ui.view.JourneyPanel;
import laundry.ui.view.MachineTimeline;
import laundry.ui.view.StageColumn;
import laundry.ui.view.StatisticsPanel;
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
 * events per run. Nothing on the FX thread sleeps, joins, waits for a machine or writes files, so
 * the window stays responsive.
 */
public final class SimulationController {

    private static final Logger LOGGER = Logger.getLogger(SimulationController.class.getName());
    private static final Duration REFRESH_INTERVAL = Duration.millis(100);
    private static final double SIDE_WIDTH = 380;

    // UI state below is only touched on the FX Application Thread.
    private LaundrySimulation simulation;
    private boolean stopRequested;
    private boolean runRecorded;              // this run's totals already added to the machine history
    private final MachineHistoryStore history;

    private final ConcurrentLinkedQueue<SimulationEvent> pendingEvents = new ConcurrentLinkedQueue<>();
    private final Timeline refresher = new Timeline(new KeyFrame(REFRESH_INTERVAL, e -> refresh()));

    private final Label scenario = new Label("No run yet");
    private final Label status = new Label();
    private final Label clock = new Label("00:00.0");
    private final Label message = new Label();
    private final ProgressBar runProgress = new ProgressBar(0);
    private final Label runProgressLabel = new Label(servedText(0));
    private final ChoiceBox<Scenario> scenarioChoice = new ChoiceBox<>(FXCollections.observableArrayList(Scenario.values()));
    private final Button startNormal = new Button("Start");
    private final Button stop = new Button("Stop");
    private final Button reset = new Button("Reset");
    private final Button export = new Button("Export report");

    private final FlowStrip flowStrip = new FlowStrip();
    private final StageColumn washers = new StageColumn(1, "Washing", CustomerStage.WASHING.styleClass());
    private final StageColumn dryers = new StageColumn(2, "Drying", CustomerStage.DRYING.styleClass());
    private final StageColumn payment = new StageColumn(3, "Payment & exit", CustomerStage.PAYING.styleClass());
    private final ExitPanel exitPanel = new ExitPanel();
    private final CustomerBoard board = new CustomerBoard();
    private final JourneyPanel journey = new JourneyPanel();
    private final StatisticsPanel statistics = new StatisticsPanel();
    private final CustomerTable customerTable = new CustomerTable();
    private final EventLogPanel eventLog = new EventLogPanel();
    private final MachineTimeline timeline = new MachineTimeline();
    private Tab timelineTab;
    private long lastTimelineDraw;
    private BorderPane root;

    /** @param history all-time machine totals, loaded before the window opens */
    public SimulationController(MachineHistoryStore history) {
        this.history = history;
        refresher.setCycleCount(Timeline.INDEFINITE);
        startNormal.getStyleClass().add("button-live");
        stop.getStyleClass().add("button-off");
        scenarioChoice.setValue(Scenario.NORMAL);
        scenarioChoice.setPrefWidth(190);
        scenarioChoice.setMaxWidth(190);
        scenarioChoice.setConverter(new StringConverter<>() {
            @Override
            public String toString(Scenario scenario) {
                return scenario == null ? "" : scenario.label();
            }

            @Override
            public Scenario fromString(String text) {
                return null;
            }
        });
        startNormal.setOnAction(e -> start(SimulationConfig.of(scenarioChoice.getValue())));
        stop.setOnAction(e -> requestStop());
        reset.setOnAction(e -> reset());
        export.setOnAction(e -> exportReport());
        board.setOnSelect(this::onCustomerSelected);
        payment.useFiller(exitPanel);
        for (StageColumn column : List.of(washers, dryers, payment)) {
            column.setLifetimeSource(this::allTimeTotals);
        }
        // Recognition rather than recall: every control explains itself and shows its shortcut.
        startNormal.setTooltip(tip("Start the selected scenario with 50 customers (F5)"));
        scenarioChoice.setTooltip(tip("Normal day: a regular day at the laundry.\n"
                + "Congested day: both kiosks are out of service for the whole day.\n"
                + "Breakdown day: one kiosk and one or two washers break down during the day."));
        stop.setTooltip(tip("Stop the run; asks for confirmation first (Esc)"));
        reset.setTooltip(tip("Clear the screen after a finished run (Ctrl+R)"));
        export.setTooltip(tip("Save a text report of the finished run into the reports/ folder (Ctrl+E)"));
        runProgress.getStyleClass().add("run-progress");
        runProgressLabel.getStyleClass().add("header-meta");
        message.getStyleClass().add("header-message");
        showStatus("Idle", "idle");
        updateControls();
        showIdleFloor();
    }

    /**
     * Layout, read left to right in the order a customer moves: the flow summary on top, the three
     * stages (each with its own queue and machines) sharing the main width, a compact side panel
     * with the board of all customers, the selected customer's journey and the statistics, and
     * the log/table tabs at the bottom.
     */
    public Parent buildView() {
        root = new BorderPane();
        root.getStyleClass().add("app-root");
        root.setTop(new VBox(buildHeader(), flowStrip));

        HBox stages = new HBox(0, washers, arrow(), dryers, arrow(), payment);
        stages.getStyleClass().add("stages");
        stages.setAlignment(Pos.CENTER_LEFT);   // arrows sit at mid-height between the columns
        HBox.setHgrow(stages, Priority.ALWAYS);

        VBox side = new VBox(10, board, journey, statistics);
        side.getStyleClass().add("side");
        // A fixed, compact side panel: the stages take all the remaining width.
        side.setMinWidth(SIDE_WIDTH);
        side.setPrefWidth(SIDE_WIDTH);
        side.setMaxWidth(SIDE_WIDTH);
        for (Region panel : List.of(board, journey, statistics)) {
            panel.setMinWidth(0);
            panel.setMaxWidth(SIDE_WIDTH);
        }

        HBox work = new HBox(14, side, stages);   // customers, journey and statistics on the left
        work.getStyleClass().add("work-area");
        ScrollPane workScroll = new ScrollPane(work);
        workScroll.setFitToWidth(true);
        workScroll.setFitToHeight(true);
        workScroll.getStyleClass().add("work-scroll");

        timelineTab = new Tab("Machine timeline", timeline);
        timelineTab.setOnSelectionChanged(e -> lastTimelineDraw = 0);   // draw at once when opened
        TabPane bottom = new TabPane(new Tab("Event log", eventLog), timelineTab, new Tab("Customer table", customerTable));
        bottom.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        bottom.getSelectionModel().selectFirst();
        bottom.getStyleClass().add("bottom-tabs");

        SplitPane main = new SplitPane(workScroll, bottom);
        main.setOrientation(Orientation.VERTICAL);
        main.setDividerPositions(0.8);
        // The timeline needs room for one row per machine: give the bottom panel more height while
        // its tab is open, and hand it back to the laundry floor afterwards.
        timelineTab.selectedProperty().addListener((obs, was, selected) -> {
            main.setDividerPositions(selected ? 0.6 : 0.8);
            if (selected && simulation != null) {
                drawTimeline(simulation, true);   // also works after the run has finished
            }
        });
        root.setCenter(main);
        return root;
    }

    private Parent buildHeader() {
        Label title = new Label("Smart Laundry Facility");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("6 washers · 4 dryers · 2 kiosks · 50 customers");
        subtitle.getStyleClass().add("app-subtitle");
        VBox titles = new VBox(1, title, subtitle);
        titles.setMinWidth(Region.USE_PREF_SIZE);
        // Messages (e.g. "Report saved") may be long: shorten them on screen, full text in the tooltip.
        message.setMaxWidth(230);
        message.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        Tooltip messageTip = new Tooltip();
        messageTip.textProperty().bind(message.textProperty());
        message.setTooltip(messageTip);

        scenario.getStyleClass().add("header-meta");
        clock.getStyleClass().add("clock");
        Label clockCaption = new Label("Elapsed");
        clockCaption.getStyleClass().add("header-meta");
        VBox progressBox = new VBox(2, runProgressLabel, runProgress);
        progressBox.setAlignment(Pos.CENTER_LEFT);
        HBox runInfo = new HBox(10, scenario, status, clockCaption, clock, progressBox, message);
        runInfo.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, scenarioChoice, startNormal, stop, reset, export);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        // Status, clock and buttons keep their full size; only the scenario name may shorten.
        for (Region fixed : List.of(status, clock, clockCaption, progressBox, buttons, scenarioChoice, startNormal,
                stop, reset, export)) {
            fixed.setMinWidth(Region.USE_PREF_SIZE);
        }

        HBox header = new HBox(18, titles, new Separator(Orientation.VERTICAL), runInfo, spacer, buttons);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("app-header");
        return header;
    }

    /** Keyboard shortcuts for the main actions; each fires the button, so disabled buttons do nothing. */
    public void installShortcuts(Scene scene) {
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F5), startNormal::fire);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.ESCAPE), stop::fire);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.R, KeyCombination.SHORTCUT_DOWN), reset::fire);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.E, KeyCombination.SHORTCUT_DOWN), export::fire);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.L, KeyCombination.SHORTCUT_DOWN), eventLog::clear);
    }

    /**
     * Error prevention: closing the window during a run asks first.
     *
     * @return true if the window may close
     */
    public boolean confirmClose() {
        return !isRunning() || confirm("Close the simulation?",
                "A run is in progress. Closing stops every customer thread and the run cannot be resumed.",
                "Close", "Keep running");
    }

    private boolean isRunning() {
        return simulation != null && simulation.phase() == LaundrySimulation.Phase.RUNNING;
    }

    private boolean confirm(String header, String text, String yes, String no) {
        ButtonType confirmButton = new ButtonType(yes, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelButton = new ButtonType(no, ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, confirmButton, cancelButton);
        alert.setTitle("Smart Laundry Facility");
        alert.setHeaderText(header);
        if (root != null && root.getScene() != null) {
            alert.initOwner(root.getScene().getWindow());
        }
        // The safe choice is the default, so pressing Enter by accident keeps the run going.
        ((Button) alert.getDialogPane().lookupButton(confirmButton)).setDefaultButton(false);
        ((Button) alert.getDialogPane().lookupButton(cancelButton)).setDefaultButton(true);
        return alert.showAndWait().orElse(cancelButton) == confirmButton;
    }

    private static String servedText(int served) {
        return served + " of " + SimulationConfig.standard().customerCount() + " served";
    }

    private static Tooltip tip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setShowDelay(Duration.millis(300));
        return tooltip;
    }

    private static Label arrow() {
        Label arrow = new Label("›");
        arrow.getStyleClass().add("stage-arrow");
        return arrow;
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
        runRecorded = false;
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
        if (!confirm("Stop the simulation?", "Customers still in the laundry will be stopped and the run "
                + "cannot be resumed. You can start a new run afterwards.", "Stop run", "Keep running")
                || current != simulation || current.phase() != LaundrySimulation.Phase.RUNNING) {
            return;   // cancelled, or the run finished while the dialog was open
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
        drawTimeline(finished, true);
        recordRun(finished, true);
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
        scenario.setText("No run yet");
        clock.setText("00:00.0");
        runProgress.setProgress(0);
        runProgressLabel.setText(servedText(0));
        showIdleFloor();
        showStatus("Idle", "idle");
        updateControls();
    }

    /**
     * Saves the run report straight into the project's reports/ folder with a generated name. The
     * report text is built here (it only reads snapshots), but the folder and file are created on a
     * background thread, so the FX thread never touches the file system.
     */
    private void exportReport() {
        LaundrySimulation finished = simulation;
        if (finished == null || finished.phase() == LaundrySimulation.Phase.RUNNING) {
            return;
        }
        String report = RunReport.build(finished);
        String fileName = ReportExporter.defaultFileName(finished.config().scenario());
        message.setText("Saving report…");
        Thread writer = new Thread(() -> {
            String result;
            try {
                Path written = ReportExporter.write(ReportExporter.reportsDirectory().resolve(fileName), report);
                result = "Report saved: reports/" + written.getFileName();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Could not write report", e);
                result = "Could not save report: " + e.getMessage();
            }
            String text = result;
            Platform.runLater(() -> message.setText(text));
        }, "Report-Writer");
        writer.setDaemon(true);
        writer.start();
    }

    /** Called when the window closes; blocking here is acceptable because the app is exiting. */
    public void shutdown() {
        refresher.stop();
        if (simulation != null) {
            simulation.stop();
            // The FX thread is closing, so the finish callback may never run: record the run here.
            recordRun(simulation, false);
        }
    }

    /**
     * Adds a finished run to the all-time machine history. The in-memory update happens here on the
     * FX thread together with the {@code runRecorded} flag, so the detail panel never counts the run
     * twice; the file itself is written on a background thread (or directly when the app is closing).
     */
    private void recordRun(LaundrySimulation finished, boolean saveInBackground) {
        if (runRecorded || finished != simulation) {
            return;
        }
        List<MachineSnapshot> machines = new ArrayList<>();
        for (MachineType type : MachineType.values()) {
            machines.addAll(finished.machines(type));
        }
        history.addRun(machines, finished.statistics().customersServed(), LocalDate.now());
        runRecorded = true;
        Runnable save = () -> {
            try {
                history.save();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Could not save the machine history", e);
            }
        };
        if (saveInBackground) {
            // Not a daemon: if the window closes right away, the JVM still waits for this short write.
            new Thread(save, "History-Writer").start();
        } else {
            save.run();
        }
    }

    /** All-time totals for a machine, counting the run in progress until it has been recorded. */
    private MachineLifetime allTimeTotals(MachineSnapshot machine) {
        MachineLifetime stored = history.lifetime(machine.name());
        return simulation == null || runRecorded ? stored : stored.plus(machine, LocalDate.now());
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
        StatisticsSnapshot stats = sim.statistics();
        renderFloor(sim, customers, stats);
        board.update(customers);
        showJourney(sim);
        drawTimeline(sim, false);
        long inside = customers.stream().filter(c -> !c.state().isTerminal()).count();
        statistics.update(stats, sim, inside);
        customerTable.update(customers);
        clock.setText(TimeFormat.shortClock(sim.elapsedMillis()));
        runProgress.setProgress((double) stats.customersServed() / sim.config().customerCount());
        runProgressLabel.setText(stats.customersServed() + " of " + sim.config().customerCount() + " served");
    }

    private void renderFloor(LaundrySimulation sim, List<CustomerSnapshot> customers, StatisticsSnapshot stats) {
        OwnerStatus owner = sim.ownerStatus();
        long elapsed = sim.elapsedMillis();
        List<MachineSnapshot> washerStates = sim.machines(MachineType.WASHER);
        List<MachineSnapshot> dryerStates = sim.machines(MachineType.DRYER);
        List<MachineSnapshot> paymentStates = paymentPoints(sim, owner);
        washers.update(washerStates, waiting(customers, CustomerState.WAITING_FOR_WASHER), m -> "Out of service",
                stats.averageWasherWaitMs(), elapsed, sim::simulationMillisAt);
        dryers.update(dryerStates, waiting(customers, CustomerState.WAITING_FOR_DRYER), m -> "Out of service",
                stats.averageDryerWaitMs(), elapsed, sim::simulationMillisAt);
        List<String> waitingToPay = waiting(customers, CustomerState.WAITING_FOR_PAYMENT);
        payment.update(paymentStates, waitingToPay,
                m -> offlinePaymentNote(m, owner), stats.averagePaymentWaitMs(), elapsed, sim::simulationMillisAt);
        payment.setNote(paymentNote(sim, owner, waitingToPay.size()), owner == OwnerStatus.NOT_CALLED
                ? StageColumn.NoteStyle.ALERT
                : owner == OwnerStatus.ON_THE_WAY ? StageColumn.NoteStyle.OFF : StageColumn.NoteStyle.INFO);
        exitPanel.update(customers, sim::simulationMillisAt);
        flowStrip.update(customers, sim.config().customerCount(), inService(washerStates), inService(dryerStates),
                inService(paymentStates));
    }

    /** Redraws the timeline at most twice a second, and only while its tab is open. */
    private void drawTimeline(LaundrySimulation sim, boolean force) {
        long now = System.currentTimeMillis();
        if (!timelineTab.isSelected() || (!force && now - lastTimelineDraw < 500)) {
            return;
        }
        lastTimelineDraw = now;
        List<String> order = new ArrayList<>();
        Map<String, MachineType> types = new HashMap<>();
        for (MachineType type : MachineType.values()) {
            List<MachineSnapshot> machines = type == MachineType.PAYMENT
                    ? paymentPoints(sim, sim.ownerStatus()) : sim.machines(type);
            for (MachineSnapshot machine : machines) {
                order.add(machine.name());
                types.put(machine.name(), type);
            }
        }
        timeline.update(order, types, sim.events().history(), sim.elapsedMillis());
    }

    private void onCustomerSelected(int number) {
        eventLog.setSelectedCustomer(String.format("Customer-%02d", number));
        if (simulation != null) {
            showJourney(simulation);
        }
    }

    private void showJourney(LaundrySimulation sim) {
        int number = board.selected();
        if (number == 0) {
            journey.clear();
            return;
        }
        List<JourneyStep> steps = sim.journey(number);
        long arrivedAt = steps.isEmpty() ? 0 : sim.simulationMillisAt(steps.get(0).startNanos());
        journey.show(number, steps, arrivedAt);
    }

    private static int inService(List<MachineSnapshot> machines) {
        return (int) machines.stream().filter(m -> m.status().isInService()).count();
    }

    /**
     * The owner's desk only appears once the owner has been called; until then the congested day
     * shows just the two broken kiosks.
     */
    private static List<MachineSnapshot> paymentPoints(LaundrySimulation sim, OwnerStatus owner) {
        List<MachineSnapshot> points = sim.machines(MachineType.PAYMENT);
        if (owner != OwnerStatus.NOT_CALLED) {
            return points;
        }
        return points.stream().filter(m -> !SimulationConfig.OWNER_COUNTER.equals(m.name())).toList();
    }

    private static String paymentNote(LaundrySimulation sim, OwnerStatus owner, int waitingToPay) {
        return switch (owner) {
            case NOT_NEEDED -> null;
            case NOT_CALLED -> waitingToPay == 0
                    ? "Both kiosks are out of service. Nobody can pay right now."
                    : "Both kiosks are out of service. " + waitingToPay
                            + (waitingToPay == 1 ? " customer is" : " customers are") + " stuck waiting to pay.";
            case ON_THE_WAY -> sim.ownerCalledAtQueueLength()
                    + " customers were waiting, so the owner was called and is on the way.";
            case AT_COUNTER -> "Owner arrived (called at " + sim.ownerCalledAtQueueLength()
                    + " waiting) and is taking payments at the Owner-Desk.";
        };
    }

    /** Before a run, show the empty laundry. A simulation that is never started creates no threads. */
    private void showIdleFloor() {
        LaundrySimulation preview = new LaundrySimulation(SimulationConfig.standard());
        renderFloor(preview, List.of(), preview.statistics());
    }

    private static String offlinePaymentNote(MachineSnapshot machine, OwnerStatus owner) {
        if (!SimulationConfig.OWNER_COUNTER.equals(machine.name())) {
            return "Off for the day";
        }
        return switch (owner) {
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
        message.setText("");
        washers.clear();
        dryers.clear();
        payment.clear();
        exitPanel.clear();
        board.clear();
        journey.clear();
        if (board.selected() != 0) {
            board.select(board.selected());   // keep the selection; its journey refills as the run goes
        }
        flowStrip.clear(SimulationConfig.standard().customerCount());
        statistics.clear();
        customerTable.clear();
        eventLog.clear();
        timeline.clear();
    }

    private void showStatus(String text, String styleClass) {
        status.setText(text);
        status.getStyleClass().setAll("label", "status-chip", "status-" + styleClass);
    }

    private void updateControls() {
        boolean running = simulation != null && simulation.phase() == LaundrySimulation.Phase.RUNNING;
        startNormal.setDisable(running);
        scenarioChoice.setDisable(running);
        stop.setDisable(!running || stopRequested);
        reset.setDisable(running || simulation == null);
        export.setDisable(running || simulation == null);
    }
}
