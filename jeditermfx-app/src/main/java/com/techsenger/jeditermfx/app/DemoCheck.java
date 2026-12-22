package com.techsenger.jeditermfx.app;

import com.techsenger.jeditermfx.ui.JediTermFxWidget;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Opt-in packaged shell check for scripts/check-demo.py. */
final class DemoCheck {
    /** One response from the PTY, measured in character cells. */
    private record Grid(long pid, int rows, int columns) {}

    /** Utility class. */
    private DemoCheck() {}

    /**
     * Drive the regular widget only inside a dedicated test directory.
     * @param stage visible application window
     * @param widget running local session
     */
    static void start(Stage stage, JediTermFxWidget widget) {
        Thread.startVirtualThread(() -> {
            try {
                String token = System.getenv("JEDITERM_CHECK_TOKEN");
                if (token == null || !token.matches("[a-f0-9]{16}")
                        || !token.equals(Files.readString(Path.of(".jediterm-check")))) {
                    throw new IllegalStateException("Start with scripts/check-demo.py");
                }
                Grid first = measure(widget, "FIRST", token);
                onFx(() -> {
                    stage.setWidth(stage.getWidth() + 180);
                    stage.setHeight(stage.getHeight() + 120);
                    return null;
                });
                Grid second = measure(widget, "SECOND", token);
                if (first.pid != second.pid || first.rows == second.rows || first.columns == second.columns) {
                    throw new IllegalStateException("Shell changed or grid did not resize");
                }
                Files.writeString(Path.of("result.txt"), "%d %d %d %d %d%n".formatted(
                        first.pid, first.rows, first.columns, second.rows, second.columns),
                        StandardOpenOption.CREATE_NEW);
                widget.getTerminalStarter().sendString("exit 0\r", false);
            } catch (Exception failure) {
                failure.printStackTrace();
                widget.close();
                System.exit(2);
            }
        });
    }

    /** Compare shell output to the same grid used by Dump terminal dimension. */
    private static Grid measure(JediTermFxWidget widget, String label, String token) throws Exception {
        boolean windows = com.techsenger.jeditermfx.core.util.Platform.isWindows();
        String command = windows
                ? "Write-Output \"" + label + " $(Get-Content .jediterm-check) $PID "
                        + "$([Console]::WindowHeight) $([Console]::WindowWidth)\""
                : "printf '" + label + " %s %s %s\\n' \"$(cat .jediterm-check)\" \"$$\" \"$(stty size)\"";
        Pattern output = Pattern.compile(label + " " + token + " (\\d+) +(\\d+) +(\\d+)\\b");
        for (int attempt = 0; attempt < 8; attempt++) {
            Thread.sleep(400);
            widget.getTerminalStarter().sendString(command + "\r", false);
            for (int poll = 0; poll < 10; poll++) {
                Thread.sleep(100);
                Grid match = onFx(() -> {
                    var terminal = widget.getTerminal();
                    var matcher = output.matcher(widget.getTerminalTextBuffer().getScreenLines());
                    while (matcher.find()) {
                        int rows = Integer.parseInt(matcher.group(2));
                        int columns = Integer.parseInt(matcher.group(3));
                        if (rows == terminal.getTerminalHeight() && columns == terminal.getTerminalWidth()) {
                            return new Grid(Long.parseLong(matcher.group(1)), rows, columns);
                        }
                    }
                    return null;
                });
                if (match != null) {
                    return match;
                }
            }
        }
        throw new IllegalStateException("No matching " + label + " response");
    }

    /** Run a bounded widget operation on the JavaFX application thread. */
    private static <T> T onFx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
