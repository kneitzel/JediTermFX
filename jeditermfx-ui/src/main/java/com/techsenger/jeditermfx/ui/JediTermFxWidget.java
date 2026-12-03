package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.Color;
import com.techsenger.jeditermfx.core.ProcessTtyConnector;
import com.techsenger.jeditermfx.core.Terminal;
import com.techsenger.jeditermfx.core.TerminalDisplay;
import com.techsenger.jeditermfx.core.TerminalExecutorServiceManager;
import com.techsenger.jeditermfx.core.TerminalMode;
import com.techsenger.jeditermfx.core.TerminalStarter;
import com.techsenger.jeditermfx.core.TtyBasedArrayDataStream;
import com.techsenger.jeditermfx.core.TtyConnector;
import com.techsenger.jeditermfx.core.model.JediTermDebouncerImpl;
import com.techsenger.jeditermfx.core.model.JediTerminal;
import com.techsenger.jeditermfx.core.model.StyleState;
import com.techsenger.jeditermfx.core.model.TerminalTextBuffer;
import com.techsenger.jeditermfx.core.model.hyperlinks.HyperlinkFilter;
import com.techsenger.jeditermfx.core.model.hyperlinks.TextProcessing;
import com.techsenger.jeditermfx.core.typeahead.TerminalTypeAheadManager;
import com.techsenger.jeditermfx.core.typeahead.TypeAheadTerminalModel;
import com.techsenger.jeditermfx.ui.model.DefaultTypeAheadTerminalModel;
import com.techsenger.jeditermfx.ui.settings.SettingsProvider;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
import javafx.geometry.Dimension2D;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JediTermFX terminal widget with UI implemented in JavaFX.
 */
public class JediTermFxWidget implements TerminalSession, TerminalWidget, TerminalActionProvider {

    private static final Logger logger = LoggerFactory.getLogger(JediTermFxWidget.class);

    protected final TerminalPanel myTerminalPanel;

    protected final JediTerminal myTerminal;

    /** Serializes session registration and widget disposal. */
    private final Object mySessionLock = new Object();

    /** Active session, published for readers of the widget's session status. */
    private volatile Session myRunningSession;

    /** Whether the widget was disposed, guarded by the session lock. */
    private boolean myClosed;

    private final DefaultTypeAheadTerminalModel myTypeAheadTerminalModel;

    private final TerminalTypeAheadManager myTypeAheadManager;

    private FindComponent myFindComponent;

    /** The only search whose completion may update the widget. */
    private final AtomicReference<Task<TerminalSearchUtil.SearchResult>> myFindSearch = new AtomicReference<>();

    /** Retries a stale search after allowing a burst of terminal output to settle. */
    private final PauseTransition myFindRetry = new PauseTransition(Duration.millis(75));

//TODO
//  @SuppressWarnings("removal")
//  private final PreConnectHandler myPreConnectHandler;

    private TtyConnector myTtyConnector;

    private TerminalStarter myTerminalStarter;

    private final CompletableFuture<TerminalStarter> myTerminalStarterFuture = new CompletableFuture<>();

    protected final SettingsProvider mySettingsProvider;

    private TerminalActionProvider myNextActionProvider;

    private final StackPane myInnerPanel;

    private final TextProcessing myTextProcessing;

    private final List<TerminalWidgetListener> myListeners = new CopyOnWriteArrayList<>();

    private final Object myExecutorServiceManagerLock = new Object();

    private volatile TerminalExecutorServiceManager myExecutorServiceManager;

    private final Set<ScrollBarMark> findResultMarkers = new HashSet<>();

    public JediTermFxWidget(@NotNull SettingsProvider settingsProvider) {
        this(80, 24, settingsProvider);
    }

    public JediTermFxWidget(int columns, int lines, SettingsProvider settingsProvider) {
        mySettingsProvider = settingsProvider;
        StyleState styleState = createDefaultStyle();
        myTextProcessing = new TextProcessing(settingsProvider.getHyperlinkColor(),
                settingsProvider.getHyperlinkHighlightingMode());
        TerminalTextBuffer terminalTextBuffer = new TerminalTextBuffer(columns, lines, styleState,
                settingsProvider.getBufferMaxLinesCount(), myTextProcessing);
        myTextProcessing.setTerminalTextBuffer(terminalTextBuffer);
        myTerminalPanel = createTerminalPanel(mySettingsProvider, styleState, terminalTextBuffer);
        myTerminal = createTerminal(myTerminalPanel, terminalTextBuffer, styleState);
        myTypeAheadTerminalModel = new DefaultTypeAheadTerminalModel(myTerminal, terminalTextBuffer, settingsProvider);
        myTypeAheadManager = new TerminalTypeAheadManager(myTypeAheadTerminalModel);
        JediTermDebouncerImpl typeAheadDebouncer =
                new JediTermDebouncerImpl(myTypeAheadManager::debounce, TerminalTypeAheadManager.MAX_TERMINAL_DELAY,
                        getExecutorServiceManager());
        myTypeAheadManager.setClearPredictionsDebouncer(typeAheadDebouncer);
        myTerminalPanel.setTypeAheadManager(myTypeAheadManager);
        myTerminal.setModeEnabled(TerminalMode.AltSendsEscape, mySettingsProvider.altSendsEscape());
        myTerminalPanel.addTerminalMouseListener(myTerminal);
        myTerminalPanel.setNextProvider(this);
        myTerminalPanel.setCoordAccessor(myTerminal);
//TODO
//    myPreConnectHandler = createPreConnectHandler(myTerminal);
//    myTerminalPanel.addCustomKeyListener(myPreConnectHandler);
        myInnerPanel = new StackPane();
        myInnerPanel.setFocusTraversable(false);
        var canvasPane = myTerminalPanel.getPane();
        VBox.setVgrow(canvasPane, Priority.ALWAYS);
        myInnerPanel.getChildren().addAll(canvasPane);
        myInnerPanel.addEventFilter(KeyEvent.KEY_PRESSED, (e) -> {
            if (this.myFindComponent != null && e.getCode() == KeyCode.ESCAPE) {
                hideFindComponent();
                e.consume();
            }
        });
        myTerminalPanel.init();
    }

    @Override
    public Node getPreferredFocusableNode() {
        return this.myTerminalPanel.getPane();
    }

    @Override
    public Dimension2D getPreferredSize() {
        return new Dimension2D(this.myInnerPanel.getWidth(), this.myInnerPanel.getHeight());
    }

    protected ScrollBar createScrollBar() {
        var scrollBar = new ScrollBar();
        return scrollBar;
    }

    protected StyleState createDefaultStyle() {
        StyleState styleState = new StyleState();
        styleState.setDefaultStyle(mySettingsProvider.getDefaultStyle());
        return styleState;
    }

    protected TerminalPanel createTerminalPanel(@NotNull SettingsProvider settingsProvider,
                @NotNull StyleState styleState, @NotNull TerminalTextBuffer terminalTextBuffer) {
        return new TerminalPanel(settingsProvider, terminalTextBuffer, styleState);
    }

    protected @NotNull JediTerminal createTerminal(@NotNull TerminalDisplay display,
                @NotNull TerminalTextBuffer textBuffer, @NotNull StyleState initialStyleState) {
        return new JediTerminal(display, textBuffer, initialStyleState);
    }

    @SuppressWarnings({"removal", "DeprecatedIsStillUsed"})
    @Deprecated(forRemoval = true)
    private PreConnectHandler createPreConnectHandler(JediTerminal terminal) {
        return new PreConnectHandler(terminal);
    }

    public TerminalDisplay getTerminalDisplay() {
        return getTerminalPanel();
    }

    public TerminalPanel getTerminalPanel() {
        return myTerminalPanel;
    }

    public final @NotNull TerminalExecutorServiceManager getExecutorServiceManager() {
        TerminalExecutorServiceManager manager = myExecutorServiceManager;
        if (manager != null) return manager;
        synchronized (myExecutorServiceManagerLock) {
            manager = myExecutorServiceManager;
            if (manager == null) {
                manager = createExecutorServiceManager();
                myExecutorServiceManager = manager;
            }
            return manager;
        }
    }

    protected @NotNull TerminalExecutorServiceManager createExecutorServiceManager() {
        return new DefaultTerminalExecutorServiceManager();
    }

    @SuppressWarnings("unused")
    public TerminalTypeAheadManager getTypeAheadManager() {
        return myTypeAheadManager;
    }

    public void setTtyConnector(@NotNull TtyConnector ttyConnector) {
        myTtyConnector = ttyConnector;
        TypeAheadTerminalModel.ShellType shellType;
        if (ttyConnector instanceof ProcessTtyConnector) {
            List<String> commandLine = ((ProcessTtyConnector) myTtyConnector).getCommandLine();
            shellType = TypeAheadTerminalModel.commandLineToShellType(commandLine);
        } else {
            shellType = TypeAheadTerminalModel.ShellType.Unknown;
        }
        myTypeAheadTerminalModel.setShellType(shellType);
        myTerminalStarter = createTerminalStarter(myTerminal, myTtyConnector);
        myTerminalStarterFuture.complete(myTerminalStarter);
        myTerminalPanel.setTerminalStarter(myTerminalStarter);
    }

    protected TerminalStarter createTerminalStarter(@NotNull JediTerminal terminal, @NotNull TtyConnector connector) {
        return new TerminalStarter(terminal, connector,
                new TtyBasedArrayDataStream(connector, myTypeAheadManager::onTerminalStateChanged), myTypeAheadManager,
                getExecutorServiceManager());
    }

    @Override
    public TtyConnector getTtyConnector() {
        return myTtyConnector;
    }

    @Override
    public Terminal getTerminal() {
        return myTerminal;
    }

    /** Starts the configured terminal session when the widget is open and idle. */
    public void start() {
        synchronized (mySessionLock) {
            if (myClosed || myRunningSession != null) {
                logger.error("Should not try to start session again at this point... ");
                return;
            }
            Session session = new Session(Objects.requireNonNull(myTerminalStarter));
            myRunningSession = session;
            try {
                getExecutorServiceManager().getUnboundedExecutorService().execute(session.mySessionFuture);
            } catch (RejectedExecutionException rejected) {
                myRunningSession = null;
                throw rejected;
            }
        }
    }

    /**
     * @deprecated use {@link #close()} instead
     */
    @Deprecated
    public void stop() {
        stopRunningSession();
    }

    private void stopRunningSession() {
        Session session = myRunningSession;
        if (session != null) {
            session.stop();
        }
    }

    public boolean isSessionRunning() {
        return myRunningSession != null;
    }

    @Override
    public TerminalTextBuffer getTerminalTextBuffer() {
        return myTerminalPanel.getTerminalTextBuffer();
    }

    public boolean canOpenSession() {
        return !isSessionRunning();
    }

    @Override
    public JediTermFxWidget createTerminalSession(TtyConnector ttyConnector) {
        setTtyConnector(ttyConnector);
        return this;
    }

    @Override
    public Pane getPane() {
        return this.myInnerPanel;
    }

    /** Disposes the widget and requests closure of its active or configured connector. */
    @Override
    public void close() {
        Session session;
        TerminalStarter starter;
        synchronized (mySessionLock) {
            if (myClosed) {
                return;
            }
            myClosed = true;
            session = myRunningSession;
            starter = myTerminalStarter;
        }
        cancelFindSearch();
        if (session != null) {
            session.stop();
        }
        if (starter != null && (session == null || starter != session.myStarter)) {
            starter.close();
        }
        myTerminalPanel.dispose();
        getExecutorServiceManager().shutdownWhenAllExecuted();
    }

    @Override
    public List<TerminalAction> getActions() {
        return List.of(new TerminalAction(mySettingsProvider.getFindActionPresentation(),
                keyEvent -> {
                    showFindComponent();
                    return true;
                }).withMnemonicKey(KeyCode.F));
    }

    protected void showFindComponent() {
        if (myFindComponent == null) {
            var findComponent = createFindComponent();
            myFindComponent = findComponent;
            final Pane pane = findComponent.getPane();
            StackPane.setAlignment(pane, Pos.TOP_RIGHT);
            ScrollBar scrollBar = myTerminalPanel.getScrollBar();
            StackPane.setMargin(pane, new Insets(0, scrollBar.getWidth(), 0, 0));
            myInnerPanel.getChildren().add(pane);
            pane.requestFocus();
            findComponent.getTextField()
                    .textProperty().addListener((ov, oldV, newV) -> requestFindResults(findComponent));
            findComponent.getIgnoreCaseCheckBox()
                    .selectedProperty().addListener((ov, oldV, newV) -> requestFindResults(findComponent));
            findComponent.getTextField().setOnKeyPressed((keyEvent) -> {
                if (keyEvent.getCode() == KeyCode.ESCAPE) {
                    hideFindComponent();
                } else if (keyEvent.getCode() == KeyCode.ENTER || keyEvent.getCode() == KeyCode.DOWN) {
                    navigateFindResults(true);
                } else if (keyEvent.getCode() == KeyCode.UP) {
                    navigateFindResults(false);
                }
            });
        } else {
            myFindComponent.getPane().requestFocus();
        }
    }

    /**
     * Selects another match or refreshes the query if the buffer changed.
     *
     * @param next whether to select the next match
     */
    void navigateFindResults(boolean next) {
        if (myFindComponent == null) {
            return;
        }
        FindResult result = next ? myTerminalPanel.selectNextFindResultItem()
                : myTerminalPanel.selectPrevFindResultItem();
        if (result != null) {
            myFindComponent.onResultUpdated(result);
        } else if (myTerminalPanel.hasOutdatedFindResult()) {
            requestFindResults(myFindComponent);
        }
    }

    /**
     * Clears obsolete matches and schedules a search for the captured query.
     *
     * @param findComponent the open search bar supplying the query
     */
    private void requestFindResults(FindComponent findComponent) {
        synchronized (mySessionLock) {
            if (myClosed || myFindComponent != findComponent) {
                return;
            }
        }
        myFindRetry.stop();
        cancelFindSearch();
        removeFindResultMarkers();
        myTerminalPanel.setFindResult(null);
        findComponent.onResultUpdated(null);

        String pattern = findComponent.getTextField().getText();
        if (pattern.isEmpty()) {
            return;
        }
        boolean ignoreCase = findComponent.getIgnoreCaseCheckBox().isSelected();
        TerminalTextBuffer buffer = getTerminalTextBuffer();
        var task = new Task<TerminalSearchUtil.SearchResult>() {
            /** {@inheritDoc} */
            @Override
            protected TerminalSearchUtil.SearchResult call() {
                return TerminalSearchUtil.searchInTerminalTextBuffer(buffer, pattern, ignoreCase);
            }
        };
        task.setOnSucceeded(event -> {
            if (myFindSearch.compareAndSet(task, null) && myFindComponent == findComponent) {
                publishFindResults(buffer, task.getValue(), findComponent);
            }
        });
        task.setOnFailed(event -> {
            if (myFindSearch.compareAndSet(task, null)) {
                logger.warn("Cannot search terminal scrollback", task.getException());
            }
        });
        synchronized (mySessionLock) {
            if (myClosed) {
                return;
            }
            myFindSearch.set(task);
            try {
                getExecutorServiceManager().getUnboundedExecutorService().execute(task);
            } catch (RejectedExecutionException rejected) {
                myFindSearch.compareAndSet(task, null);
                logger.warn("Cannot start terminal search", rejected);
            }
        }
    }

    /**
     * Publishes current matches or retries the active query when the buffer changes.
     *
     * @param buffer the terminal model searched by the worker
     * @param search the matches and their buffer revision
     * @param findComponent the search bar awaiting these matches
     */
    private void publishFindResults(TerminalTextBuffer buffer, TerminalSearchUtil.SearchResult search,
                                    FindComponent findComponent) {
        if (buffer.tryLock()) {
            try {
                if (buffer.getContentRevision() == search.revision()) {
                    myTerminalPanel.setFindResult(search.matches());
                    findComponent.onResultUpdated(search.matches());
                    addFindResultMarkers();
                    return;
                }
            } finally {
                buffer.unlock();
            }
        }
        myFindRetry.setOnFinished(event -> requestFindResults(findComponent));
        myFindRetry.playFromStart();
    }

    /** Invalidates the current search before asking its worker to stop. */
    private void cancelFindSearch() {
        var task = myFindSearch.getAndSet(null);
        if (task != null) {
            task.cancel(true);
        }
    }

    protected void hideFindComponent() {
        myFindRetry.stop();
        cancelFindSearch();
        myInnerPanel.getChildren().remove(myFindComponent.getPane());
        removeFindResultMarkers();
        myFindComponent = null;
        myTerminalPanel.setFindResult(null);
        myTerminalPanel.getCanvas().requestFocus();
    }

    protected @NotNull FindComponent createFindComponent() {
        return new FindComponent(this);
    }

    protected void addFindResultMarkers() {
        FindResult result = myTerminalPanel.getFindResult();
        if (result != null) {
            var scrollBar = myTerminalPanel.getScrollBar();
            int historyLineCount = myTerminalPanel.getTerminalTextBuffer().getHistoryLinesCount();
            int screenLineCount = myTerminalPanel.getTerminalTextBuffer().getScreenLinesCount();
            Color color = mySettingsProvider.getTerminalColorPalette()
                    .getBackground(Objects.requireNonNull(mySettingsProvider.getFoundPatternColor().getBackground()));
            var fxColor = FxTransformers.toFxColor(color);
            for (FindResult.FindItem r : result.getItems()) {
                var marker = new ScrollBarMark(fxColor);
                var position = FxScrollBarUtils.getValueFor(r.getStart().y, screenLineCount + historyLineCount,
                        scrollBar.getMin(), scrollBar.getMax());
                marker.setPosition(position);
                if (this.findResultMarkers.add(marker)) {
                    myTerminalPanel.attachFindMarker(marker);
                }
            }
        }
    }

    protected void removeFindResultMarkers() {
        for (var m : this.findResultMarkers) {
            m.detach();
        }
        this.findResultMarkers.clear();
    }

    @Override
    public TerminalActionProvider getNextProvider() {
        return myNextActionProvider;
    }

    public void setNextProvider(TerminalActionProvider actionProvider) {
        this.myNextActionProvider = actionProvider;
    }

    /** Owns one emulator run and its completion notification. */
    private final class Session {

        /** Starter belonging to this session, even if another connector is configured. */
        private final TerminalStarter myStarter;

        /** Claims responsibility for finishing the session, either in the worker or on early cancellation. */
        private final AtomicBoolean myRunClaimed = new AtomicBoolean();

        /** Task available for cancellation as soon as the session is registered. */
        private final FutureTask<Void> mySessionFuture = new FutureTask<>(this::runEmulator, null);

        /**
         * Creates an emulator session for the configured connector.
         *
         * @param starter the starter bound to this session
         */
        private Session(@NotNull TerminalStarter starter) {
            myStarter = starter;
        }

        /** Runs the emulator and finishes the session when it returns. */
        @SuppressWarnings("removal")
        private void runEmulator() {
            if (!myRunClaimed.compareAndSet(false, true)) {
                return;
            }
            try {
                if (myStarter.getTtyConnector().init(null)) {
                    myStarter.start();
                }
            } catch (Exception e) {
                logger.error("Exception running terminal", e);
            } finally {
                finish();
            }
        }

        /** Cancels the task and closes the connector to release any blocking read. */
        private synchronized void stop() {
            boolean cancelledBeforeStart = myRunClaimed.compareAndSet(false, true);
            myStarter.requestEmulatorStop();
            if (!mySessionFuture.cancel(true)) {
                return;
            }
            if (cancelledBeforeStart) {
                getExecutorServiceManager().getSingleThreadScheduledExecutor().execute(this::finish);
            } else {
                myStarter.close();
            }
        }

        /** Closes the connector and clears the running state before calling listeners. */
        private void finish() {
            try {
                myStarter.closeConnector();
            } finally {
                synchronized (mySessionLock) {
                    if (myRunningSession == this) {
                        myRunningSession = null;
                    }
                }
                for (TerminalWidgetListener listener : myListeners) {
                    try {
                        listener.allSessionsClosed(JediTermFxWidget.this);
                    } catch (Exception e) {
                        logger.error("Unhandled exception when closing terminal", e);
                    }
                }
            }
        }
    }

    /**
     * @deprecated use {@link #getTtyConnector()} to figure out if session started
     */
    @Deprecated
    public @Nullable TerminalStarter getTerminalStarter() {
        return myTerminalStarter;
    }

    protected void doWithTerminalStarter(@NotNull Consumer<TerminalStarter> consumer) {
        myTerminalStarterFuture.thenAccept(consumer);
    }

    public void addHyperlinkFilter(HyperlinkFilter filter) {
        myTextProcessing.addHyperlinkFilter(filter);
    }

    @Override
    public void addListener(TerminalWidgetListener listener) {
        myListeners.add(listener);
    }

    @Override
    public void removeListener(TerminalWidgetListener listener) {
        myListeners.remove(listener);
    }
}
