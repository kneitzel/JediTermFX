package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.TerminalColor;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.TtyConnector;
import com.techsenger.jeditermfx.core.util.TermSize;
import com.techsenger.jeditermfx.ui.settings.DefaultSettingsProvider;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises terminal interactions against a JavaFX scene and event dispatcher. */
class JediTermFxWidgetTest {

    /** Time limit for starting JavaFX and dispatching work to its application thread. */
    private static final long FX_TIMEOUT_SECONDS = 10;

    /** Creates the widget test fixture. */
    JediTermFxWidgetTest() {
    }

    /**
     * Starts the desktop toolkit for this test class.
     *
     * @throws Exception if the toolkit fails to start within the timeout
     */
    @BeforeAll
    static void startToolkit() throws Exception {
        assumeTrue(!System.getProperty("os.name").startsWith("Linux")
                        || !System.getenv().getOrDefault("DISPLAY", "").isBlank(),
                "JavaFX widget tests require a display; run under xvfb-run on Linux");
        var startup = new FutureTask<Void>(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
        try {
            Platform.startup(startup);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(startup);
        }
        startup.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * The find shortcut opens the search field, Enter advances, and Escape closes the overlay.
     *
     * @throws Exception if the test action fails on the JavaFX thread
     */
    @Test
    void searchesTerminalOutputAndNavigatesMatchesByKeyboard() throws Exception {
        try (var window = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = window.widget();
                widget.getTerminal().writeCharacters("needle and needle");

                var canvas = widget.getTerminalPanel().getCanvas();
                boolean mac = System.getProperty("os.name").startsWith("Mac");
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.F, false, !mac, false, mac));
                var search = assertInstanceOf(TextField.class, widget.getPane().lookup(".text-field"));
                search.setText("needle");

                var result = widget.getTerminalPanel().getFindResult();
                assertEquals(2, result.getItems().size());
                assertEquals(1, result.selectedItem().getIndex());

                Event.fireEvent(search, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ENTER, false, false, false, false));
                assertEquals(2, result.selectedItem().getIndex());

                Event.fireEvent(search, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ESCAPE, false, false, false, false));
                assertNull(widget.getPane().lookup(".text-field"));
                assertNull(widget.getTerminalPanel().getFindResult());
                return null;
            });
        }
    }

    /**
     * Typed text and a cursor key reach the attached connector as terminal input.
     *
     * @throws Exception if the JavaFX action or connector wait fails
     */
    @Test
    void forwardsTextAndCursorKeysToTtyConnector() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = window.widget();
                widget.setTtyConnector(connector);
                widget.start();

                var canvas = widget.getTerminalPanel().getCanvas();
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_TYPED, "ä", "",
                        KeyCode.UNDEFINED, false, false, false, false));
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.UP, false, false, false, false));
                return null;
            });

            assertArrayEquals("ä".getBytes(StandardCharsets.UTF_8), connector.awaitWrite());
            assertArrayEquals(new byte[]{0x1b, '[', 'A'}, connector.awaitWrite());
        }
    }

    /**
     * Layout changes yield new row and column counts at the attached connector.
     *
     * @throws Exception if the JavaFX action or connector wait fails
     */
    @Test
    void reportsInitialAndChangedTerminalSizeToTtyConnector() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            var initial = onFxThread(() -> {
                var widget = window.widget();
                var measured = widget.getTerminalPanel().getTerminalSizeFromComponent();
                widget.setTtyConnector(connector);
                widget.start();
                return measured;
            });
            assertNotNull(initial, "The shown terminal should have measurable dimensions");
            assertEquals(initial, connector.awaitResize());

            var resized = onFxThread(() -> {
                var widget = window.widget();
                widget.getPane().setMaxSize(320, 160);
                window.stage().getScene().getRoot().layout();
                return widget.getTerminalPanel().getTerminalSizeFromComponent();
            });
            assertNotNull(resized, "The smaller terminal should still have measurable dimensions");
            assertTrue(resized.getColumns() < initial.getColumns(), "Resizing should reduce the column count");
            assertTrue(resized.getRows() < initial.getRows(), "Resizing should reduce the row count");
            assertEquals(resized, connector.awaitResize());
        }
    }

    /**
     * Styled terminal cells appear in the rendered canvas after a JavaFX pulse.
     *
     * @throws Exception if the canvas does not show the cell background in time
     */
    @Test
    void rendersTerminalCellBackgroundOnCanvas() throws Exception {
        try (var window = onFxThread(WidgetWindow::open)) {
            var painted = new CompletableFuture<Void>();
            var sampler = onFxThread(() -> {
                var terminal = window.widget().getTerminal();
                terminal.setCursorVisible(false);
                terminal.characterAttributes(new TextStyle(TerminalColor.WHITE, TerminalColor.rgb(24, 132, 189)));
                terminal.writeCharacters("colored");

                var canvas = window.widget().getTerminalPanel().getCanvas();
                var timer = new AnimationTimer() {
                    /** {@inheritDoc} */
                    @Override
                    public void handle(long now) {
                        if (containsCellColor(canvas, Color.rgb(24, 132, 189))) {
                            stop();
                            painted.complete(null);
                        }
                    }
                };
                timer.start();
                return timer;
            });
            try {
                painted.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                throw new AssertionError("The canvas never showed the terminal cell background", timeout);
            } finally {
                onFxThread(() -> {
                    sampler.stop();
                    return null;
                });
            }
        }
    }

    /**
     * Checks the upper-left canvas region without depending on glyph or window pixels.
     *
     * @param canvas the terminal's rendered canvas
     * @param color the expected cell background
     * @return whether the rendered region contains that color
     */
    private static boolean containsCellColor(Canvas canvas, Color color) {
        var parameters = new SnapshotParameters();
        parameters.setViewport(new Rectangle2D(0, 0, 96, 24));
        var image = canvas.snapshot(parameters, null);
        var pixels = image.getPixelReader();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (color.equals(pixels.getColor(x, y))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Runs a scene operation on the JavaFX application thread and waits for its result.
     *
     * @param action the operation to run
     * @param <T> the result type
     * @return the result of the operation
     * @throws Exception if the operation fails or the FX thread does not respond
     */
    private static <T> T onFxThread(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Hosts a real terminal in a fresh stage and disposes it after each test.
     *
     * @param widget the terminal under test
     * @param stage the JavaFX window displaying the widget
     */
    private record WidgetWindow(JediTermFxWidget widget, Stage stage) implements AutoCloseable {

        /**
         * Shows the widget and lays out its controls on the JavaFX thread.
         *
         * @return the prepared terminal window
         */
        private static WidgetWindow open() {
            var stage = new Stage();
            var widget = new JediTermFxWidget(40, 8, new DefaultSettingsProvider());
            try {
                var root = new StackPane(widget.getPane());
                stage.setScene(new Scene(root, 480, 240));
                stage.show();
                root.applyCss();
                root.layout();
                return new WidgetWindow(widget, stage);
            } catch (RuntimeException | Error failure) {
                closeWindow(widget, stage);
                throw failure;
            }
        }

        /**
         * Disposes of the widget and closes the stage on the JavaFX thread.
         *
         * @throws Exception if the cleanup action fails
         */
        @Override
        public void close() throws Exception {
            onFxThread(() -> {
                closeWindow(widget, stage);
                return null;
            });
        }

        /**
         * Cleans up both resources even when widget disposal fails.
         *
         * @param widget the terminal to dispose
         * @param stage the window to close
         */
        private static void closeWindow(JediTermFxWidget widget, Stage stage) {
            try {
                widget.close();
            } finally {
                stage.close();
            }
        }
    }

    /** Captures terminal writes and sizes while the emulator waits for shell output. */
    private static final class RecordingTtyConnector implements TtyConnector {

        /** Writes received in arrival order. */
        private final BlockingQueue<byte[]> writes = new LinkedBlockingQueue<>();

        /** Terminal sizes received in arrival order. */
        private final BlockingQueue<TermSize> sizes = new LinkedBlockingQueue<>();

        /** Releases the emulator reader and any exit waiter when the widget closes. */
        private final CountDownLatch closed = new CountDownLatch(1);

        /** Creates an open connector with no shell output. */
        private RecordingTtyConnector() {
        }

        /**
         * Waits for the next terminal write without blocking the JavaFX thread.
         *
         * @return the bytes written to the connector
         * @throws InterruptedException if the test thread is interrupted
         */
        private byte[] awaitWrite() throws InterruptedException {
            var bytes = writes.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(bytes, "The terminal did not write to its connector");
            return bytes;
        }

        /**
         * Waits for the next terminal size without blocking the JavaFX thread.
         *
         * @return the size reported to the connector
         * @throws InterruptedException if the test thread is interrupted
         */
        private TermSize awaitResize() throws InterruptedException {
            var size = sizes.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(size, "The terminal did not report its size to the connector");
            return size;
        }

        /**
         * Returns end of input when the test session closes.
         *
         * @param buffer destination reserved for shell output
         * @param offset start of the destination range
         * @param length maximum character count accepted by the buffer
         * @return end of input
         * @throws InterruptedIOException if the emulator cancels the read
         */
        @Override
        public int read(char[] buffer, int offset, int length) throws InterruptedIOException {
            try {
                closed.await();
                return -1;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Test connector read interrupted");
            }
        }

        /** {@inheritDoc} */
        @Override
        public void write(byte[] bytes) {
            writes.add(bytes.clone());
        }

        /** {@inheritDoc} */
        @Override
        public void write(String text) {
            write(text.getBytes(StandardCharsets.UTF_8));
        }

        /** {@inheritDoc} */
        @Override
        public void resize(TermSize size) {
            sizes.add(size);
        }

        /** {@inheritDoc} */
        @Override
        public boolean isConnected() {
            return closed.getCount() != 0;
        }

        /** {@inheritDoc} */
        @Override
        public int waitFor() throws InterruptedException {
            closed.await();
            return 0;
        }

        /** {@inheritDoc} */
        @Override
        public boolean ready() {
            return false;
        }

        /** {@inheritDoc} */
        @Override
        public String getName() {
            return "JavaFX widget test";
        }

        /** {@inheritDoc} */
        @Override
        public void close() {
            closed.countDown();
        }
    }
}
