package laundry;

import javafx.application.Application;

import laundry.app.LaundryApp;

/**
 * Start the program from here: open this file in any IDE (IntelliJ, NetBeans, Eclipse, VS Code)
 * and press Run.
 *
 * <p>Why a separate class? Since Java 11, JavaFX is a library rather than part of the JDK. If the
 * class you run extends {@code Application} itself, Java refuses to start ("JavaFX runtime
 * components are missing"). Starting from a plain {@code main} that is not an Application avoids
 * that check, so the JavaFX jars Maven downloaded are simply used from the classpath.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(LaundryApp.class, args);
    }
}
