package laundry.ui;

import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import atlantafx.base.theme.PrimerLight;

/** JavaFX entry point. Theme: AtlantaFX Primer Light, with a small app stylesheet layered on top. */
public final class LaundryApp extends Application {

    private static final Logger LOGGER = Logger.getLogger(LaundryApp.class.getName());
    private static final String[] FONTS = {"Inter-Regular.ttf", "Inter-Medium.ttf", "Inter-SemiBold.ttf"};

    private SimulationController controller;

    @Override
    public void start(Stage stage) {
        loadFonts();
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());

        controller = new SimulationController();
        Scene scene = new Scene(controller.buildView(), 1440, 900);
        scene.getStylesheets().add(LaundryApp.class.getResource("/styles/app.css").toExternalForm());

        stage.setTitle("Smart Laundry Facility Simulation");
        stage.setMinWidth(1180);
        stage.setMinHeight(720);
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

    /** Inter is bundled; if it cannot be loaded, JavaFX falls back to the system UI font. */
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
