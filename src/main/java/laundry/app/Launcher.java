package laundry.app;

import javafx.application.Application;

/**
 * Main class of the packaged jar. It does not extend Application, so the JavaFX runtime can be
 * loaded from the classpath of the fat jar.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(LaundryApp.class, args);
    }
}
