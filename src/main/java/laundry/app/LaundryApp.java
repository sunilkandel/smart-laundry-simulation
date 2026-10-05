package laundry.app;

import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import atlantafx.base.theme.PrimerLight;
import laundry.history.MachineHistoryStore;
import laundry.ui.SimulationController;

/** JavaFX entry point. Theme: AtlantaFX Primer Light, with a small app stylesheet layered on top. */
public final class LaundryApp extends Application {

    private static final Logger LOGGER = Logger.getLogger(LaundryApp.class.getName());
    /** Headings: Plus Jakarta Sans. Body: Inter. Clock, timers, IDs and log: JetBrains Mono. */
    private static final String[] FONTS = {
        "Inter-Regular.ttf", "Inter-Medium.ttf", "Inter-SemiBold.ttf",
        "PlusJakartaSans-SemiBold.ttf", "PlusJakartaSans-Bold.ttf",
        "JetBrainsMono-Regular.ttf", "JetBrainsMono-Medium.ttf"};

    private SimulationController controller;
    private MachineHistoryStore history;

    /** Runs before the window opens and off the JavaFX thread, so reading the history file is fine here. */
    @Override
    public void init() {
        history = MachineHistoryStore.load(MachineHistoryStore.DEFAULT_FILE);
    }

    @Override
    public void start(Stage stage) {
        loadFonts();
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());

        controller = new SimulationController(history);
        Scene scene = new Scene(controller.buildView(), 1440, 940);
        scene.getStylesheets().add(LaundryApp.class.getResource("/styles/app.css").toExternalForm());
        controller.installShortcuts(scene);
        stage.setOnCloseRequest(event -> {
            if (!controller.confirmClose()) {
                event.consume();   // the user chose to keep the run going
            }
        });

        stage.setTitle("Smart Laundry Facility Simulation");
        stage.setMinWidth(1280);
        stage.setMinHeight(780);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        // Interrupt and join any running customer threads so the JVM can exit cleanly.
        if (controller != null) {
            controller.shutdown();
        }
    }

    /** The fonts are bundled; if one cannot be loaded, JavaFX falls back to the system UI font. */
    private static void loadFonts() {
        for (String file : FONTS) {
            try (InputStream in = LaundryApp.class.getResourceAsStream("/fonts/" + file)) {
                if (in == null || Font.loadFont(in, 13) == null) {
                    LOGGER.warning("Could not load font " + file + "; using the system font");
                }
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Could not read font " + file, e);
            }
        }
    }
}
