package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.RequestOrigin;
import com.techsenger.jeditermfx.core.TerminalColor;
import com.techsenger.jeditermfx.core.TerminalExecutorServiceManager;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.TtyConnector;
import com.techsenger.jeditermfx.core.model.CharBuffer;
import com.techsenger.jeditermfx.core.util.TermSize;
import com.techsenger.jeditermfx.ui.settings.DefaultSettingsProvider;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SkinBase;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ScrollBarSkin;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
            var search = onFxThread(() -> {
                var widget = window.widget();
                widget.getTerminal().writeCharacters("needle and needle");

                var canvas = widget.getTerminalPanel().getCanvas();
                boolean mac = System.getProperty("os.name").startsWith("Mac");
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.F, false, !mac, false, mac));
                var field = assertInstanceOf(TextField.class, widget.getPane().lookup(".text-field"));
                field.setText("needle");
                return field;
            });
            awaitFindResult(window, 2);

            onFxThread(() -> {
                var widget = window.widget();
                var panel = widget.getTerminalPanel();
                var result = panel.getFindResult();
                assertEquals(2, result.getItems().size());
                assertEquals(1, result.selectedItem().getIndex());
                var liveText = panel.getTerminalTextBuffer().getLine(0).getEntries().getFirst().getText();
                assertNotNull(result.getRanges(liveText), "The canvas must be able to highlight the original text");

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
     * A completed background search cannot publish its matches after the query changes.
     *
     * @throws Exception if a JavaFX action or background search fails to finish
     */
    @Test
    void discardsCompletedSearchWhenNewerQueryIsEntered() throws Exception {
        var jobs = new LinkedBlockingQueue<Runnable>();
        var releaseWorker = new CompletableFuture<Void>();
        try (var worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, jobs);
             var commands = Executors.newSingleThreadScheduledExecutor();
             var window = onFxThread(() -> WidgetWindow.open(worker, commands))) {
            worker.execute(releaseWorker::join);
            try {
                var widget = window.widget();
                var search = onFxThread(() -> {
                    var terminal = widget.getTerminal();
                    terminal.writeCharacters("older newer");
                    for (int line = 0; line < 30; line++) {
                        terminal.carriageReturn();
                        terminal.newLine();
                        terminal.writeCharacters("padding");
                    }
                    assertTrue(widget.getTerminalTextBuffer().getHistoryLinesCount() > 0);
                    widget.showFindComponent();
                    var field = assertInstanceOf(TextField.class, widget.getPane().lookup(".text-field"));
                    field.setText("older");
                    assertNull(widget.getTerminalPanel().getFindResult(),
                            "Editing the search field must leave matching to the background worker");
                    return field;
                });
                var older = jobs.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertNotNull(older);
                onFxThread(() -> {
                    // Finish the old task while the FX thread still owns the event turn.
                    CompletableFuture.runAsync(older).get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    search.setText("newer");
                    return null;
                });

                onFxThread(() -> {
                    assertNull(widget.getTerminalPanel().getFindResult(), "The old completion was already queued");
                    assertTrue(widget.getPane().lookupAll(".find-result-marker").isEmpty());
                    return null;
                });
                var newer = jobs.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertNotNull(newer);
                newer.run();
                onFxThread(() -> {
                    var result = widget.getTerminalPanel().getFindResult();
                    assertNotNull(result);
                    assertEquals(List.of("newer"), result.getItems().stream().map(FindResult.FindItem::getText).toList());
                    assertEquals(1, widget.getPane().lookupAll(".find-result-marker").size());
                    return null;
                });
            } finally {
                releaseWorker.complete(null);
            }
        }
    }

    /** The embeddable widget must run without the demo application's native PTY libraries. */
    @Test
    void uiDoesNotDependOnNativePtyLibraries() {
        var loader = JediTermFxWidget.class.getClassLoader();
        assertNull(loader.getResource("com/pty4j/PtyProcess.class"));
        assertNull(loader.getResource("jtermios/JTermios.class"));
    }

    /**
     * A search must discard evicted history and avoid navigating to coordinates changed by reflow.
     *
     * @throws Exception if a JavaFX action or background search fails to finish
     */
    @Test
    void refreshesSearchWhenScrollbackChangesBeforePublish() throws Exception {
        var jobs = new LinkedBlockingQueue<Runnable>();
        var releaseWorker = new CompletableFuture<Void>();
        try (var worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, jobs);
             var commands = Executors.newSingleThreadScheduledExecutor();
             var window = onFxThread(() -> WidgetWindow.open(worker, commands, new DefaultSettingsProvider() {
                 /** {@inheritDoc} */
                 @Override
                 public int getBufferMaxLinesCount() {
                     return 16;
                 }
             }))) {
            worker.execute(releaseWorker::join);
            try {
                var widget = window.widget();
                var terminal = widget.getTerminal();
                var buffer = widget.getTerminalTextBuffer();
                onFxThread(() -> {
                    terminal.writeCharacters("old needle");
                    for (int line = 0; line < buffer.getHeight() + 2; line++) {
                        terminal.carriageReturn();
                        terminal.newLine();
                        terminal.writeCharacters("padding");
                    }
                    assertTrue(buffer.getHistoryLinesCount() > 0);
                    widget.showFindComponent();
                    var field = assertInstanceOf(TextField.class, widget.getPane().lookup(".text-field"));
                    field.setText("needle");
                    return null;
                });
                var outdated = jobs.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertNotNull(outdated);
                onFxThread(() -> {
                    CompletableFuture.runAsync(outdated).get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    for (int line = 0; line < buffer.getHeight() + 16; line++) {
                        terminal.carriageReturn();
                        terminal.newLine();
                        terminal.writeCharacters("padding");
                    }
                    assertEquals(16, buffer.getHistoryLinesCount());
                    terminal.writeCharacters(" needle");
                    return null;
                });

                onFxThread(() -> {
                    assertNull(widget.getTerminalPanel().getFindResult());
                    assertTrue(widget.getPane().lookupAll(".find-result-marker").isEmpty());
                    return null;
                });
                var refreshed = jobs.poll(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertNotNull(refreshed, "The same query should run against the updated buffer");
                refreshed.run();
                onFxThread(() -> {
                    var panel = widget.getTerminalPanel();
                    var result = panel.getFindResult();
                    assertNotNull(result);
                    assertEquals(1, result.getItems().size());
                    assertEquals("needle", panel.selectedTextProperty().get());
                    assertEquals(1, widget.getPane().lookupAll(".find-result-marker").size());
                    terminal.resize(new TermSize(10, buffer.getHeight()), RequestOrigin.User);
                    assertNull(panel.selectNextFindResultItem(), "Navigation must ignore stale coordinates");
                    return null;
                });
            } finally {
                releaseWorker.complete(null);
            }
        }
    }

    /**
     * Search markers remain visible with a custom scrollbar skin and survive a skin swap.
     *
     * @throws Exception if a JavaFX action fails
     */
    @Test
    void showsAndClearsFindMarkersIndependentlyOfScrollbarSkin() throws Exception {
        try (var window = onFxThread(WidgetWindow::open)) {
            var search = onFxThread(() -> {
                var widget = window.widget();
                var panel = widget.getTerminalPanel();
                var terminal = widget.getTerminal();
                terminal.writeCharacters("needle and needle");
                terminal.carriageReturn();
                terminal.newLine();
                terminal.writeCharacters("another needle");

                var scrollBar = panel.getScrollBar();
                scrollBar.setPrefWidth(16);
                scrollBar.setSkin(new SkinBase<ScrollBar>(scrollBar) {
                    {
                        getChildren().setAll(new StackPane());
                    }
                });
                var root = window.stage().getScene().getRoot();
                root.applyCss();
                root.layout();
                assertNull(scrollBar.lookup(".track"), "The test skin has no track node");

                widget.showFindComponent();
                var field = assertInstanceOf(TextField.class, widget.getPane().lookup(".text-field"));
                field.setText("needle");
                return field;
            });
            awaitFindResult(window, 3);

            onFxThread(() -> {
                var widget = window.widget();
                var panel = widget.getTerminalPanel();
                var scrollBar = panel.getScrollBar();
                var root = window.stage().getScene().getRoot();
                root.layout();

                assertEquals(3, panel.getFindResult().getItems().size());
                var markers = widget.getPane().lookupAll(".find-result-marker");
                assertEquals(2, markers.size(), "Each matched line gets one marker");
                assertTrue(markers.stream().allMatch(marker -> marker.getParent().isMouseTransparent()),
                        "The markers must leave the scrollbar interactive");
                assertEquals(2, markers.stream().map(marker -> marker.getLayoutY()).distinct().count(),
                        "Different lines must appear at different scrollbar positions");
                double oldWidth = scrollBar.getWidth();

                scrollBar.setSkin(new ScrollBarSkin(scrollBar));
                scrollBar.setPrefWidth(24);
                root.applyCss();
                root.layout();
                assertEquals(markers, widget.getPane().lookupAll(".find-result-marker"));
                assertTrue(scrollBar.getWidth() > oldWidth, "The scrollbar must resize in this test");
                for (var marker : markers) {
                    assertEquals(scrollBar.getWidth(), marker.getBoundsInLocal().getWidth(), 0.01,
                            "Markers must follow the scrollbar's width");
                }
                Event.fireEvent(search, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ENTER, false, false, false, false));
                assertEquals(2, panel.getFindResult().selectedItem().getIndex());

                search.setText("another");
                return null;
            });
            awaitFindResult(window, 1);
            onFxThread(() -> {
                var widget = window.widget();
                assertEquals(1, widget.getPane().lookupAll(".find-result-marker").size());
                Event.fireEvent(search, new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ESCAPE, false, false, false, false));
                assertTrue(widget.getPane().lookupAll(".find-result-marker").isEmpty());
                assertNull(widget.getTerminalPanel().getFindResult());
                return null;
            });
        }
    }

    /**
     * Waits for the widget to publish a search result with the expected number of matches.
     *
     * @param window the terminal window to observe
     * @param matches the expected result count
     * @throws Exception if the result does not arrive
     */
    private static void awaitFindResult(WidgetWindow window, int matches) throws Exception {
        var ready = new CompletableFuture<Void>();
        var timer = onFxThread(() -> {
            var observer = new AnimationTimer() {
                /** {@inheritDoc} */
                @Override
                public void handle(long now) {
                    FindResult result = window.widget().getTerminalPanel().getFindResult();
                    if (result != null && result.getItems().size() == matches) {
                        stop();
                        ready.complete(null);
                    }
                }
            };
            observer.start();
            return observer;
        });
        try {
            ready.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            throw new AssertionError("Search never published " + matches + " matches", timeout);
        } finally {
            onFxThread(() -> {
                timer.stop();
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
     * An input-method composition suppresses key input until its committed text is sent.
     *
     * @throws Exception if a JavaFX action or connector wait fails
     */
    @Test
    void forwardsCommittedInputMethodTextAndResumesTyping() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = window.widget();
                widget.setTtyConnector(connector);
                widget.start();

                var canvas = widget.getTerminalPanel().getCanvas();
                var composing = new InputMethodTextRun("draft", InputMethodHighlight.UNSELECTED_RAW);
                Event.fireEvent(canvas, new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        List.of(composing), "", 0));
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_TYPED, "x", "",
                        KeyCode.UNDEFINED, false, false, false, false));
                Event.fireEvent(canvas, new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        List.of(), "漢", 0));
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_TYPED, "y", "",
                        KeyCode.UNDEFINED, false, false, false, false));
                return null;
            });

            assertArrayEquals("漢".getBytes(StandardCharsets.UTF_8), connector.awaitWrite());
            assertArrayEquals(new byte[]{'y'}, connector.awaitWrite());
        }
    }

    /**
     * The IME anchor follows the canvas transformation in a popup window.
     *
     * @throws Exception if a JavaFX action fails
     */
    @Test
    void positionsInputMethodAtTransformedCanvasCaretInPopup() throws Exception {
        try (var owner = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = new JediTermFxWidget(40, 8, new DefaultSettingsProvider());
                var popup = new Popup();
                try {
                    var panel = widget.getTerminalPanel();
                    var canvas = panel.getCanvas();
                    var requests = canvas.getInputMethodRequests();
                    assertEquals(Point2D.ZERO, requests.getTextLocation(0));
                    popup.getContent().add(widget.getPane());
                    popup.show(owner.stage(), owner.stage().getX() + 40, owner.stage().getY() + 40);
                    widget.getPane().applyCss();
                    widget.getPane().layout();
                    panel.setCursor(3, 2);
                    canvas.setScaleX(1.25);
                    canvas.setScaleY(1.5);

                    var anchor = canvas.localToScreen(panel.getInputMethodCaretPosition());
                    assertNotNull(anchor);
                    assertEquals(anchor, requests.getTextLocation(0));
                } finally {
                    popup.hide();
                    widget.close();
                }
                return null;
            });
        }
    }

    /**
     * An empty typed event is ignored and subsequent text still reaches the connector.
     *
     * @throws Exception if a JavaFX action or terminal write fails
     */
    @Test
    void ignoresEmptyTypedEvents() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = window.widget();
                widget.setTtyConnector(connector);
                widget.start();
                var canvas = widget.getTerminalPanel().getCanvas();
                assertDoesNotThrow(() -> Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_TYPED,
                        "", "", KeyCode.UNDEFINED, false, false, false, false)));
                Event.fireEvent(canvas, new KeyEvent(KeyEvent.KEY_TYPED, "x", "",
                        KeyCode.UNDEFINED, false, false, false, false));
                return null;
            });
            assertArrayEquals(new byte[]{'x'}, connector.awaitWrite());
        }
    }

    /**
     * Dragging across terminal cells publishes the selected text on release.
     *
     * @throws Exception if the JavaFX action fails
     */
    @Test
    void publishesMouseSelectionWhenDragEnds() throws Exception {
        try (var window = onFxThread(WidgetWindow::open)) {
            onFxThread(() -> {
                var widget = window.widget();
                var panel = widget.getTerminalPanel();
                widget.getTerminal().writeCharacters("abcd");

                var canvas = panel.getCanvas();
                double cellWidth = panel.myCharSize.getWidth();
                double y = panel.myCharSize.getHeight() / 2;
                double startX = panel.getInsetX() + cellWidth / 2;
                double endX = startX + 2 * cellWidth;
                firePrimaryMouseEvent(canvas, MouseEvent.MOUSE_PRESSED, startX, y);
                firePrimaryMouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, endX, y);
                assertNull(panel.selectedTextProperty().get());
                firePrimaryMouseEvent(canvas, MouseEvent.MOUSE_RELEASED, endX, y);
                assertEquals("abc", panel.selectedTextProperty().get());
                return null;
            });
        }
    }

    /**
     * Dispatches a primary-button event at the given canvas coordinates.
     *
     * @param canvas the terminal's input surface
     * @param type the press, drag or release event type
     * @param x the horizontal canvas coordinate
     * @param y the vertical canvas coordinate
     */
    private static void firePrimaryMouseEvent(Canvas canvas, EventType<MouseEvent> type, double x, double y) {
        var scenePoint = canvas.localToScene(x, y);
        Event.fireEvent(canvas, new MouseEvent(type, scenePoint.getX(), scenePoint.getY(), x, y,
                MouseButton.PRIMARY, 1, false, false, false, false, type != MouseEvent.MOUSE_RELEASED,
                false, false, false, false, false, new PickResult(canvas, scenePoint.getX(), scenePoint.getY())));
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
     * EOF clears the session before notifying the listener. Closing the widget afterwards
     * leaves the finished connector closed exactly once.
     *
     * @throws Exception if the JavaFX action or session wait fails
     */
    @Test
    void clearsSessionBeforeNotifyingListenerOnEndOfOutput() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            var canOpenSession = startObservedSession(window, connector);

            connector.endOfOutput.complete(null);
            assertTrue(canOpenSession.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "The listener must see that a new session can be opened");
            window.close();
            awaitSessionShutdown(window.widget());
            assertEquals(1, connector.closeCalls.get());
        }
    }

    /**
     * Closing a running widget releases its reader and closes the connector once.
     *
     * @throws Exception if the JavaFX action or session wait fails
     */
    @Test
    void closesRunningConnectorOnlyOnceEvenWhenWidgetIsClosedTwice() throws Exception {
        var connector = new RecordingTtyConnector();
        try (var window = onFxThread(WidgetWindow::open)) {
            var canOpenSession = startObservedSession(window, connector);
            assertTrue(connector.readStarted.await(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "The emulator must be reading before the widget is closed");

            window.close();
            window.close();
            awaitSessionShutdown(window.widget());

            assertEquals(1, connector.closeCalls.get());
            assertTrue(canOpenSession.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "The listener must see that the session has ended");
        } finally {
            connector.endOfOutput.complete(null);
        }
    }

    /**
     * Closing a queued session releases its connector and notifies the listener without running the emulator.
     *
     * @throws Exception if the JavaFX action or session wait fails
     */
    @Test
    void closesQueuedConnectorBeforeEmulatorStarts() throws Exception {
        var connector = new RecordingTtyConnector();
        var releaseWorker = new CountDownLatch(1);
        try (var worker = Executors.newSingleThreadExecutor();
             var commands = Executors.newSingleThreadScheduledExecutor();
             var window = onFxThread(() -> WidgetWindow.open(worker, commands))) {
            worker.submit(() -> {
                releaseWorker.await();
                return null;
            });
            try {
                var canOpenSession = startObservedSession(window, connector);
                window.close();
                assertTrue(canOpenSession.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                        "A cancelled queued session must still notify the listener");
                assertEquals(1, connector.closeCalls.get());
            } finally {
                releaseWorker.countDown();
            }
            awaitSessionShutdown(window.widget());
            assertEquals(1, connector.readStarted.getCount(), "The emulator must never read from the connector");
            assertEquals(1, connector.closeCalls.get());
        }
    }

    /**
     * Starts a session and captures the state observed by its completion listener.
     *
     * @param window the terminal window to use
     * @param connector the connector to attach
     * @return the state observed when the listener is called
     * @throws Exception if starting the widget on the FX thread fails
     */
    private static CompletableFuture<Boolean> startObservedSession(
            WidgetWindow window, RecordingTtyConnector connector) throws Exception {
        var canOpenSession = new CompletableFuture<Boolean>();
        onFxThread(() -> {
            var widget = window.widget();
            widget.addListener(terminal -> canOpenSession.complete(terminal.canOpenSession()));
            widget.setTtyConnector(connector);
            widget.start();
            return null;
        });
        return canOpenSession;
    }

    /**
     * Waits for both terminal executors so the close count includes queued operations.
     *
     * @param widget the disposed terminal widget
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void awaitSessionShutdown(JediTermFxWidget widget) throws InterruptedException {
        var executors = widget.getExecutorServiceManager();
        assertTrue(executors.getUnboundedExecutorService().awaitTermination(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertTrue(executors.getSingleThreadScheduledExecutor().awaitTermination(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    /**
     * Styled terminal cells appear in the rendered canvas after a JavaFX pulse.
     *
     * @throws Exception if the canvas does not show the cell background in time
     */
    @Test
    void rendersTerminalCellBackgroundOnCanvas() throws Exception {
        try (var window = onFxThread(WidgetWindow::open)) {
            var terminal = window.widget().getTerminal();
            onFxThread(() -> {
                terminal.setCursorVisible(false);
                terminal.characterAttributes(new TextStyle(TerminalColor.WHITE, TerminalColor.rgb(24, 132, 189)));
                terminal.writeCharacters("colored");
                return null;
            });
            awaitCanvasColor(window.widget().getTerminalPanel().getCanvas(), Color.rgb(24, 132, 189));
        }
    }

    /**
     * A redraw must leave the last frame visible while a writer owns the terminal buffer.
     *
     * @throws Exception if the writer or a JavaFX action fails to finish
     */
    @Test
    void retriesCanvasRedrawWithoutBlockingOnTerminalOutput() throws Exception {
        try (var writer = Executors.newSingleThreadExecutor();
             var window = onFxThread(WidgetWindow::open)) {
            var widget = window.widget();
            var terminal = widget.getTerminal();
            var panel = widget.getTerminalPanel();
            var canvas = panel.getCanvas();
            var buffer = widget.getTerminalTextBuffer();
            var beforeColor = Color.rgb(24, 132, 189);
            var afterColor = Color.rgb(196, 60, 35);
            onFxThread(() -> {
                terminal.setCursorVisible(false);
                terminal.characterAttributes(new TextStyle(TerminalColor.WHITE, TerminalColor.rgb(24, 132, 189)));
                terminal.writeCharacters("before");
                return null;
            });
            awaitCanvasColor(canvas, beforeColor);

            var writerReady = new CompletableFuture<Void>();
            var releaseWriter = new CompletableFuture<Void>();
            var writing = writer.submit(() -> {
                buffer.lock();
                try {
                    terminal.characterAttributes(new TextStyle(TerminalColor.WHITE, TerminalColor.rgb(196, 60, 35)));
                    var output = new CharBuffer("output from a busy terminal");
                    for (int line = 0; line < 200; line++) {
                        buffer.writeString(0, 1 + line % buffer.getHeight(), output);
                    }
                    writerReady.complete(null);
                    releaseWriter.join();
                } finally {
                    buffer.unlock();
                }
            });
            try {
                writerReady.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                var redraw = new FutureTask<>(() -> {
                    panel.repaint();
                    new TerminalPanel.WeakRedrawTimer(panel).handle(new ActionEvent());
                    return containsCellColor(canvas, beforeColor);
                });
                Platform.runLater(redraw);
                try {
                    assertTrue(redraw.get(2, TimeUnit.SECONDS), "Redraw cleared the previous frame while busy");
                } catch (TimeoutException timeout) {
                    throw new AssertionError("JavaFX waited at least two seconds for the terminal writer", timeout);
                }
            } finally {
                releaseWriter.complete(null);
            }
            writing.get(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            awaitCanvasColor(canvas, afterColor);
        }
    }

    /**
     * Waits for the canvas to show a cell background after a redraw.
     *
     * @param canvas the terminal's rendered canvas
     * @param color the expected cell background
     * @throws Exception if the color does not appear in time
     */
    private static void awaitCanvasColor(Canvas canvas, Color color) throws Exception {
        var painted = new CompletableFuture<Void>();
        var sampler = onFxThread(() -> {
            var timer = new AnimationTimer() {
                /** {@inheritDoc} */
                @Override
                public void handle(long now) {
                    if (containsCellColor(canvas, color)) {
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
            throw new AssertionError("The canvas never showed the terminal cell background " + color, timeout);
        } finally {
            onFxThread(() -> {
                sampler.stop();
                return null;
            });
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
            return open(new JediTermFxWidget(40, 8, new DefaultSettingsProvider()));
        }

        /**
         * Shows a widget with caller-controlled executors.
         *
         * @param worker the executor for background tasks
         * @param commands the executor for terminal commands
         * @return the prepared terminal window
         */
        private static WidgetWindow open(ExecutorService worker, ScheduledExecutorService commands) {
            return open(worker, commands, new DefaultSettingsProvider());
        }

        /**
         * Shows a widget with caller-controlled executors and settings.
         *
         * @param worker the executor for background tasks
         * @param commands the executor for terminal commands
         * @param settings the terminal settings
         * @return the prepared terminal window
         */
        private static WidgetWindow open(ExecutorService worker, ScheduledExecutorService commands,
                                         DefaultSettingsProvider settings) {
            return open(new JediTermFxWidget(40, 8, settings) {
                /** {@inheritDoc} */
                @Override
                protected TerminalExecutorServiceManager createExecutorServiceManager() {
                    return new TerminalExecutorServiceManager() {
                        /** {@inheritDoc} */
                        @Override
                        public ScheduledExecutorService getSingleThreadScheduledExecutor() {
                            return commands;
                        }

                        /** {@inheritDoc} */
                        @Override
                        public ExecutorService getUnboundedExecutorService() {
                            return worker;
                        }

                        /** {@inheritDoc} */
                        @Override
                        public void shutdownWhenAllExecuted() {
                            commands.shutdown();
                            worker.shutdown();
                        }
                    };
                }
            });
        }

        /**
         * Shows an existing widget on the JavaFX thread.
         *
         * @param widget the terminal to display
         * @return the prepared terminal window
         */
        private static WidgetWindow open(JediTermFxWidget widget) {
            var stage = new Stage();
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

        /** Signals that the emulator is about to wait for shell output. */
        private final CountDownLatch readStarted = new CountDownLatch(1);

        /** Allows the shell to send EOF independently of closing the connector. */
        private final CompletableFuture<Void> endOfOutput = new CompletableFuture<>();

        /** Counts every close invocation, including redundant ones. */
        private final AtomicInteger closeCalls = new AtomicInteger();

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
         */
        @Override
        public int read(char[] buffer, int offset, int length) {
            readStarted.countDown();
            endOfOutput.join();
            return -1;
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
            closeCalls.incrementAndGet();
            closed.countDown();
            endOfOutput.complete(null);
        }
    }

    /**
     * Checks every write from the real paste action without starting an interpreter.
     * @throws Exception if the UI or connector fails
     */
    @Test
    @org.junit.jupiter.api.Tag("INPUT-04")
    void exactPasteBytes() throws Exception {
        boolean windows = com.techsenger.jeditermfx.core.util.Platform.isWindows();
        boolean nativeClipboard = windows && Boolean.getBoolean("jediterm.disposableClipboard");
        var connector = new RecordingTtyConnector();
        var input = new java.util.concurrent.atomic.AtomicReference<String>();
        var clipboard = new TerminalCopyPasteHandler() {
            /** {@inheritDoc} */
            @Override public void setContents(String text, boolean selection) {
                throw new AssertionError("Unexpected clipboard write");
            }

            /** {@inheritDoc} */
            @Override public String getContents(boolean selection) {
                return input.get();
            }
        };
        try (var window = onFxThread(() -> WidgetWindow.open(new JediTermFxWidget(40, 8,
                new DefaultSettingsProvider()) {
            /** {@inheritDoc} */
            @Override protected TerminalPanel createTerminalPanel(
                    com.techsenger.jeditermfx.ui.settings.SettingsProvider settings,
                    com.techsenger.jeditermfx.core.model.StyleState styles,
                    com.techsenger.jeditermfx.core.model.TerminalTextBuffer buffer) {
                return new TerminalPanel(settings, buffer, styles) {
                    /** {@inheritDoc} */
                    @Override protected TerminalCopyPasteHandler createCopyPasteHandler() {
                        return nativeClipboard ? new DefaultTerminalCopyPasteHandler() : clipboard;
                    }
                };
            }
        }))) {
            onFxThread(() -> {
                window.widget().setTtyConnector(connector);
                window.widget().start();
                return null;
            });
            var cases = windows && !nativeClipboard ? List.of("a\nb") : List.of("a\nb", "a\r\nb");
            for (String value : cases) {
                for (boolean brackets : List.of(false, true)) {
                    onFxThread(() -> {
                        if (nativeClipboard) {
                            var handler = new DefaultTerminalCopyPasteHandler();
                            handler.setContents(value, false);
                            assertEquals("a\nb", handler.getContents(false));
                        } else {
                            input.set(value);
                        }
                        var panel = window.widget().getTerminalPanel();
                        panel.setBracketedPasteMode(brackets);
                        panel.handlePaste();
                        return null;
                    });
                    byte[] expected = brackets
                            ? new byte[]{27, 91, 50, 48, 48, 126, 97, 13, 98, 27, 91, 50, 48, 49, 126}
                            : new byte[]{97, 13, 98};
                    assertArrayEquals(expected, connector.awaitWrite());
                }
            }
            assertNull(connector.writes.poll(300, TimeUnit.MILLISECONDS), "Duplicate paste");
        }
    }
}
