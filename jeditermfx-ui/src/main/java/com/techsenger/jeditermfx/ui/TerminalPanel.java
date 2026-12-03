package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.Color;
import com.techsenger.jeditermfx.core.CursorShape;
import com.techsenger.jeditermfx.core.RequestOrigin;
import com.techsenger.jeditermfx.core.TerminalCoordinates;
import com.techsenger.jeditermfx.core.TerminalDisplay;
import com.techsenger.jeditermfx.core.TerminalOutputStream;
import com.techsenger.jeditermfx.core.TerminalStarter;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.compatibility.Point;
import com.techsenger.jeditermfx.core.emulator.charset.CharacterSets;
import com.techsenger.jeditermfx.core.emulator.mouse.MouseFormat;
import com.techsenger.jeditermfx.core.emulator.mouse.MouseMode;
import com.techsenger.jeditermfx.core.emulator.mouse.TerminalMouseListener;
import com.techsenger.jeditermfx.core.model.JediTerminal;
import com.techsenger.jeditermfx.core.model.LinesBuffer;
import com.techsenger.jeditermfx.core.model.SelectionUtil;
import com.techsenger.jeditermfx.core.model.StyleState;
import com.techsenger.jeditermfx.core.model.TerminalLine;
import com.techsenger.jeditermfx.core.model.TerminalLineIntervalHighlighting;
import com.techsenger.jeditermfx.core.model.TerminalModelListener;
import com.techsenger.jeditermfx.core.model.TerminalSelection;
import com.techsenger.jeditermfx.core.model.TerminalTextBuffer;
import com.techsenger.jeditermfx.core.model.hyperlinks.LinkInfo;
import com.techsenger.jeditermfx.core.typeahead.TerminalTypeAheadManager;
import com.techsenger.jeditermfx.core.util.TermSize;
import com.techsenger.jeditermfx.ui.settings.SettingsProvider;
import java.awt.Desktop;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Dimension2D;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;
import kotlin.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.techsenger.jeditermfx.ui.TerminalCanvasRenderer.TerminalCursorState;

public class TerminalPanel implements TerminalDisplay, TerminalActionProvider {

    private static final Logger logger = LoggerFactory.getLogger(TerminalPanel.class);

    private static final long serialVersionUID = -1048763516632093014L;

    public static final double SCROLL_SPEED = 0.05;

    private static class CanvasPane extends Pane {

        private final Canvas canvas;

        public CanvasPane(Canvas canvas) {
            this.canvas = canvas;
            getChildren().addAll(canvas);
            canvas.widthProperty().bind(this.widthProperty());
            canvas.heightProperty().bind(this.heightProperty());
        }
    }

    private final Canvas canvas = new Canvas();

    private final CanvasPane canvasPane = new CanvasPane(canvas);

    //we scroll a window [0, terminal_height] in the range [-history_lines_count, terminal_height]
    private final ScrollBar scrollBar = new ScrollBar();

    /** A mouse-transparent overlay sized to the scrollbar's public bounds. */
    private final StackPane findMarkerLayer = new StackPane();

    /**
     * From TerminalTextBuffer: scrollOrigin row where a scrolling window starts, should be in the range
     * [-history_lines_count, 0].
     */
    protected int swingClientScrollOrigin;

    private boolean scrollBarThumbVisible = true;

    private final HBox pane = new HBox(canvasPane, scrollBar, findMarkerLayer);

    /*font related*/
    private Font myNormalFont;

    private Font myItalicFont;

    private Font myBoldFont;

    private Font myBoldItalicFont;

    protected Dimension2D myCharSize;

    private TermSize myTermSize;

    private boolean myInitialSizeSyncDone = false;

    private TerminalStarter myTerminalStarter = null;

    private final ObjectProperty<TerminalSelection> mySelection = new SimpleObjectProperty<>(null);

    private final ReadOnlyStringWrapper selectedText = new ReadOnlyStringWrapper(null);

    /**
     * The value of the selection property has two types: 1)The user selects text with the mouse. 2) The value is set
     * programmatically by a client of this class. In the first case, selectedText is updated only when the user
     * has finished selecting text with the mouse. In the second case, selectedText changes immediately after the
     * selection property is modified. The value of this variable is used to control the timing of the selectedText
     * update.
     */
    private boolean updateSelectedText = true;

    /** Routes canvas events to terminal actions and the attached session. */
    private final TerminalInputHandler input;

    /** Draws the visible cells, cursor and input-method overlay. */
    private final TerminalCanvasRenderer renderer;

    private final SettingsProvider mySettingsProvider;

    private final TerminalTextBuffer myTerminalTextBuffer;

    final private StyleState myStyleState;

    /*scroll and cursor*/
    final private TerminalCursor myCursor = new TerminalCursor();

    private boolean myScrollingEnabled = true;

    private String myWindowTitle = "Terminal";

    private TerminalActionProvider myNextActionProvider;

    private Timeline myRepaintTimeLine;

    private final AtomicInteger scrollDy = new AtomicInteger(0);

    private final AtomicBoolean myHistoryBufferLineCountChanged = new AtomicBoolean(false);

    private final AtomicBoolean needRepaint = new AtomicBoolean(true);

    private int myMaxFPS = 50;

    private int myBlinkingPeriod = 500;

    private TerminalCoordinates myCoordsAccessor;

    private FindResult myFindResult;

    /** Buffer revision that defines the coordinates of the active matches. */
    private long myFindResultRevision;

    private final BooleanProperty findResultHighlighted = new SimpleBooleanProperty(true);

    private TerminalTypeAheadManager myTypeAheadManager;

    private boolean myUsingAlternateBuffer = false;

    private boolean myFillCharacterBackgroundIncludingLineSpacing;

    public TerminalPanel(@NotNull SettingsProvider settingsProvider, @NotNull TerminalTextBuffer terminalTextBuffer,
                         @NotNull StyleState styleState) {
        mySettingsProvider = settingsProvider;
        myTerminalTextBuffer = terminalTextBuffer;
        myStyleState = styleState;
        myTermSize = new TermSize(terminalTextBuffer.getWidth(), terminalTextBuffer.getHeight());
        myMaxFPS = mySettingsProvider.maxRefreshRate();
        renderer = new TerminalCanvasRenderer(this, canvas, mySettingsProvider, styleState, this::getHoveredHyperlink);
        input = new TerminalInputHandler(this, canvas, canvasPane, mySettingsProvider,
                myTerminalTextBuffer, mySelection, createCopyPasteHandler());
        configureFindMarkerLayer();
        var css = TerminalPanel.class.getResource("terminal-panel.css").toExternalForm();
        this.pane.getStylesheets().add(css);
        setScrollBarRangeProperties(0, 80, 0, 80);
        updateScrolling(true);
        terminalTextBuffer.addModelListener(() -> repaint());
        terminalTextBuffer.addTypeAheadModelListener(() -> repaint());
        terminalTextBuffer.addHistoryBufferListener(() -> myHistoryBufferLineCountChanged.set(true));
        mySelection.addListener((ov, oldV, newV) -> updateSelectedText());
    }

    public ObjectProperty<TerminalSelection> selectionProperty() {
        return mySelection;
    }

    /**
     * Returns selected text property. The text is determined only when the user has finished making a selection.
     * This is done for performance reasons.
     *
     * @return
     */
    public ReadOnlyStringProperty selectedTextProperty() {
        return selectedText.getReadOnlyProperty();
    }

    public BooleanProperty findResultHighlightedProperty() {
        return findResultHighlighted;
    }

    public Pane getPane() {
        return pane;
    }

    public ScrollBar getScrollBar() {
        return this.scrollBar;
    }

    /** Aligns the marker layer with the scrollbar without taking part in layout or input. */
    private void configureFindMarkerLayer() {
        findMarkerLayer.setManaged(false);
        findMarkerLayer.setMouseTransparent(true);
        findMarkerLayer.visibleProperty().bind(scrollBar.visibleProperty());

        var clip = new Rectangle();
        clip.widthProperty().bind(findMarkerLayer.widthProperty());
        clip.heightProperty().bind(findMarkerLayer.heightProperty());
        findMarkerLayer.setClip(clip);
        scrollBar.boundsInParentProperty().addListener((observable, oldBounds, bounds) ->
                findMarkerLayer.resizeRelocate(bounds.getMinX(), bounds.getMinY(),
                        bounds.getWidth(), bounds.getHeight()));
    }

    /**
     * Adds a search marker over the scrollbar.
     *
     * @param marker the marker positioned in the scrollbar's value range
     */
    void attachFindMarker(ScrollBarMark marker) {
        marker.attach(getScrollBar(), findMarkerLayer);
    }

    public Canvas getCanvas() {
        return canvas;
    }

    void setTypeAheadManager(@NotNull TerminalTypeAheadManager typeAheadManager) {
        myTypeAheadManager = typeAheadManager;
    }

    @NotNull
    protected TerminalCopyPasteHandler createCopyPasteHandler() {
        return new DefaultTerminalCopyPasteHandler();
    }

    protected void reinitFontAndResize() {
        initFont();
        sizeTerminalFromComponent();
    }

    protected void initFont() {
        myNormalFont = createFont();
        myBoldFont = Font.font(myNormalFont.getFamily(), FontWeight.BOLD, myNormalFont.getSize());
        myItalicFont = Font.font(myNormalFont.getFamily(), FontPosture.ITALIC, myNormalFont.getSize());
        myBoldItalicFont = Font.font(myNormalFont.getFamily(), FontWeight.BOLD, FontPosture.ITALIC, myNormalFont.getSize());
        establishFontMetrics();
    }

    public void init() {
        initFont();
        HBox.setHgrow(canvasPane, Priority.ALWAYS);
        this.canvasPane.setPrefHeight(getPixelHeight());
        this.canvasPane.setPrefWidth(getPixelWidth());
        this.canvas.setFocusTraversable(true);
        this.canvas.setCache(true);
        this.scrollBar.setOrientation(Orientation.VERTICAL);
        renderer.configure();
        input.installHandlers();
        this.canvasPane.widthProperty().addListener((ov, oldV, newV) -> {
            sizeTerminalFromComponent();
        });
        this.canvasPane.heightProperty().addListener((ov, oldV, newV) -> {
            sizeTerminalFromComponent();
        });
        myFillCharacterBackgroundIncludingLineSpacing
                = mySettingsProvider.shouldFillCharacterBackgroundIncludingLineSpacing();
        this.canvas.focusedProperty().addListener((ov, oldV, newV) -> {
            if (newV) {
                myFillCharacterBackgroundIncludingLineSpacing =
                        mySettingsProvider.shouldFillCharacterBackgroundIncludingLineSpacing();
                myCursor.cursorChanged();
            } else {
                myCursor.cursorChanged();
                //TODO
                //handleHyperlinks(new Point2D(?, ?));
            }
        });
        this.scrollBar.valueProperty().addListener((ov, oldV, newV) -> {
            this.swingClientScrollOrigin = resolveSwingScrollBarValue();
            repaint();
        });
        createRepaintTimer();
    }

    /**
     * There is a difference between JavaFX ScrollBar.value Swing JScrollBar.value. In JavaFX value is calculated
     * in range [min, max], but in Swing in range [min, max - extent]
     */
    private int resolveSwingScrollBarValue() {
        var normalizedValue = (scrollBar.getValue() - scrollBar.getMin())
                / (scrollBar.getMax() - scrollBar.getMin());
        var swingValue = scrollBar.getMin()
                + normalizedValue * (scrollBar.getMax() - scrollBar.getVisibleAmount() - scrollBar.getMin());
        return (int) Math.round(swingValue);
    }

    private double resolveJavaFxScrollBarValue(int swingValue) {
        var normalizedValue = (swingValue - scrollBar.getMin())
                / ((scrollBar.getMax() - scrollBar.getVisibleAmount()) - scrollBar.getMin());
        var fxValue = scrollBar.getMin() + normalizedValue * (scrollBar.getMax() - scrollBar.getMin());
        return fxValue;
    }

    protected void handleMouseWheelEvent(@NotNull ScrollEvent e) {
        input.handleMouseWheelEvent(e);
    }

    /** @return the hyperlink the renderer should treat as hovered */
    private @Nullable LinkInfo getHoveredHyperlink() {
        return input.getHoveredHyperlink();
    }

    public void repaint() {
        this.needRepaint.set(true);
    }

    private void createRepaintTimer() {
        if (myRepaintTimeLine != null) {
            myRepaintTimeLine.stop();
        }
        myRepaintTimeLine = new Timeline(new KeyFrame(Duration.millis(1000 / myMaxFPS), new WeakRedrawTimer(this)));
        myRepaintTimeLine.setCycleCount(Timeline.INDEFINITE);
        myRepaintTimeLine.play();
    }

    public boolean isLocalMouseAction(MouseEvent e) {
        return input.isLocalMouseAction(e);
    }

    public boolean isLocalMouseAction(ScrollEvent e) {
        return input.isLocalMouseAction(e);
    }

    public boolean isRemoteMouseAction(MouseEvent e) {
        return input.isRemoteMouseAction(e);
    }

    public boolean isRemoteMouseAction(ScrollEvent e) {
        return input.isRemoteMouseAction(e);
    }

    public void setBlinkingPeriod(int blinkingPeriod) {
        myBlinkingPeriod = blinkingPeriod;
    }

    public void setCoordAccessor(TerminalCoordinates coordAccessor) {
        myCoordsAccessor = coordAccessor;
    }

    public void setFindResult(@Nullable FindResult findResult) {
        myFindResult = findResult;
        myFindResultRevision = myTerminalTextBuffer.getContentRevision();
        if (myFindResult != null && !myFindResult.getItems().isEmpty()) {
            selectFindResultItem(myFindResult.selectedItem());
        }
        repaint();
    }

    public FindResult getFindResult() {
        return myFindResult;
    }

    public @Nullable FindResult selectPrevFindResultItem() {
        return selectPrevOrNextFindResultItem(false);
    }

    public @Nullable FindResult selectNextFindResultItem() {
        return selectPrevOrNextFindResultItem(true);
    }

    protected @Nullable FindResult selectPrevOrNextFindResultItem(boolean next) {
        if (!myTerminalTextBuffer.tryLock()) {
            return null;
        }
        try {
            if (myFindResult == null || myFindResult.getItems().isEmpty() || hasOutdatedFindResult()) {
                return null;
            }
            FindResult.FindItem item = next ? myFindResult.nextFindItem() : myFindResult.prevFindItem();
            selectFindResultItem(item);
            repaint();
            return myFindResult;
        } finally {
            myTerminalTextBuffer.unlock();
        }
    }

    /**
     * Checks whether the active result uses obsolete coordinates.
     *
     * @return whether the current matches refer to an older buffer revision
     */
    boolean hasOutdatedFindResult() {
        return myFindResult != null && myFindResultRevision != myTerminalTextBuffer.getContentRevision();
    }

    protected void selectFindResultItem(FindResult.FindItem item) {
        int historyLineCount = getTerminalTextBuffer().getHistoryLinesCount();
        int screenLineCount = getTerminalTextBuffer().getScreenLinesCount();
        var selection = new TerminalSelection(new Point(item.getStart().x,
                    item.getStart().y - myTerminalTextBuffer.getHistoryLinesCount()),
                    new Point(item.getEnd().x, item.getEnd().y - myTerminalTextBuffer.getHistoryLinesCount()));
        updateSelection(selection, true);
        logger.debug("Find selection start: {} / {}, end: {} / {}", item.getStart().x, item.getStart().y,
                item.getEnd().x, item.getEnd().y);
        if (mySelection.get().getStart().y < getTerminalTextBuffer().getHeight() / 2) {
            var value = FxScrollBarUtils.getValueFor(item.getStart().y, historyLineCount + screenLineCount,
                    scrollBar.getMin(), scrollBar.getMax());
            this.scrollBar.setValue(value);
        } else {
            this.scrollBar.setValue(this.scrollBar.getMax());
        }
    }

    static class WeakRedrawTimer implements EventHandler<ActionEvent> {

        private WeakReference<TerminalPanel> ref;

        public WeakRedrawTimer(TerminalPanel terminalPanel) {
            this.ref = new WeakReference<TerminalPanel>(terminalPanel);
        }

        @Override
        public void handle(ActionEvent e) {
            TerminalPanel terminalPanel = ref.get();
            if (terminalPanel != null) {
                terminalPanel.myCursor.changeStateIfNeeded();
                terminalPanel.renderer.updateBlinkingState();
                terminalPanel.updateScrolling(false);
                if (terminalPanel.needRepaint.getAndSet(false)) {
                    try {
                        terminalPanel.doRepaint();
                    } catch (Exception ex) {
                        logger.error("Error while terminal panel redraw", ex);
                    }
                }
            } else { // terminalPanel was garbage collected
                Timeline timeline = (Timeline) e.getSource();
                //TODO???
                //timeline.removeActionListener(this);
                timeline.stop();
            }
        }
    }

    @Override
    public void terminalMouseModeSet(@NotNull MouseMode mouseMode) {
        input.setMouseMode(mouseMode);
    }

    @Override
    public void setMouseFormat(@NotNull MouseFormat mouseFormat) {
    }

    /**
     * Scroll to bottom to ensure the cursor will be visible.
     */
    void scrollToBottom() {
        // Scroll to bottom even if the cursor is on the last line, i.e. it's currently visible.
        // This will address the cases when the scroll is fixed to show some history lines, Enter is hit and after
        // Enter processing, the cursor will be pushed out of visible area unless scroll is reset to screen buffer.
        int delta = 1;
        int zeroBasedCursorY = myCursor.myCursorCoordinates.y - 1;
        if (zeroBasedCursorY + delta >= swingClientScrollOrigin + scrollBar.getVisibleAmount()) {
            scrollBar.setValue(scrollBar.getMax());
        }
    }

    public void pageUp() {
        moveScrollBar(-myTermSize.getRows());
    }

    public void pageDown() {
        moveScrollBar(myTermSize.getRows());
    }

    public void scrollUp() {
        moveScrollBar(-1);
    }

    public void scrollDown() {
        moveScrollBar(1);
    }

    void moveScrollBar(int k) {
        var newValue = resolveJavaFxScrollBarValue(swingClientScrollOrigin + k);
        if (newValue < scrollBar.getMin()) {
            scrollBar.setValue(scrollBar.getMin());
        } else if (newValue > scrollBar.getMax()) {
            scrollBar.setValue(scrollBar.getMax());
        } else {
            scrollBar.setValue(newValue);
        }
    }

    protected Font createFont() {
        return mySettingsProvider.getTerminalFont();
    }

    @NotNull Cell panelPointToCell(@NotNull Point2D p) {
        int xDiff = (int) Math.round(p.getX()) - getInsetX();
        int x = Math.min(xDiff / (int) Math.round(myCharSize.getWidth()), getColumnCount() - 1);
        x = Math.max(0, x);
        int y = Math.min((int) Math.round(p.getY()) / (int) Math.round(myCharSize.getHeight()), getRowCount() - 1)
                + swingClientScrollOrigin;
        return new Cell(y, x);
    }

    public @Nullable TermSize getTerminalSizeFromComponent() {
        int columns = ((int) Math.round(this.canvasPane.getWidth()) - getInsetX())
                / (int) Math.round(myCharSize.getWidth());
        int rows = (int) Math.round(this.canvasPane.getHeight()) / (int) Math.round(myCharSize.getHeight());
        return rows > 0 && columns > 0 ? new TermSize(columns, rows) : null;
    }

    private void sizeTerminalFromComponent() {
        if (myTerminalStarter != null) {
            TermSize newSize = getTerminalSizeFromComponent();
            if (newSize != null) {
                newSize = JediTerminal.ensureTermMinimumSize(newSize);
                if (!myTermSize.equals(newSize) || !myInitialSizeSyncDone) {
                    myTermSize = newSize;
                    myInitialSizeSyncDone = true;
                    myTypeAheadManager.onResize();
                    myTerminalStarter.postResize(newSize, RequestOrigin.User);
                }
            }
        }
    }

    public void setTerminalStarter(final TerminalStarter terminalStarter) {
        myTerminalStarter = terminalStarter;
        sizeTerminalFromComponent();
    }

    /** @return the configured starter used to send input */
    TerminalStarter getTerminalStarter() {
        return myTerminalStarter;
    }

    /** @return the visible caret position in canvas coordinates for the input method */
    Point2D getInputMethodCaretPosition() {
        var x = myCursor.getCoordX() * myCharSize.getWidth() + getInsetX();
        var y = (myCursor.getCoordY() + 1) * myCharSize.getHeight();
        return new Point2D(x, y);
    }

    @Override
    public void onResize(@NotNull TermSize newTermSize, @NotNull RequestOrigin origin) {
        myTermSize = newTermSize;
        this.canvasPane.setPrefHeight(getPixelHeight());
        this.canvasPane.setPrefWidth(getPixelWidth());
        Platform.runLater(() -> updateScrolling(true));
    }

    private void establishFontMetrics() {
        var fontMetrics = FxFontMetrics.create(myNormalFont, "W");
        final float lineSpacing = getLineSpacing();
        double fontMetricsHeight = fontMetrics.getHeight();
        myCharSize = new Dimension2D(Math.round(fontMetrics.getWidth()), Math.round(Math.ceil(fontMetricsHeight * lineSpacing)));
        int spaceBetweenLines = Math.max(0, (int) Math.round(((myCharSize.getHeight() - fontMetricsHeight) / 2) * 2));
        fontMetrics = FxFontMetrics.create(myNormalFont, "qpjg");
        double descent = fontMetrics.getDescent();
        renderer.setLineMetrics(spaceBetweenLines, descent);
        if (logger.isDebugEnabled()) {
            // The magic +2 here is to give lines a tiny bit of extra height to avoid clipping when rendering some Apple
            // emoji, which are slightly higher than the font metrics reported character height :(
            double oldCharHeight = fontMetricsHeight + (int) (lineSpacing * 2) + 2;
            double oldDescent = fontMetrics.getDescent() + (int) lineSpacing;
            logger.debug("charHeight=" + oldCharHeight + "->" + myCharSize.getHeight() +
                    ", descent=" + oldDescent + "->" + descent);
        }
//TODO
//    var myMonospaced = isMonospaced(fo);
//    if (!myMonospaced) {
//      logger.info("WARNING: Font " + myNormalFont.getName() + " is non-monospaced");
//    }
    }

    private float getLineSpacing() {
        if (myTerminalTextBuffer.isUsingAlternateBuffer()
                && mySettingsProvider.shouldDisableLineSpacingForAlternateScreenBuffer()) {
            return 1.0f;
        }
        return mySettingsProvider.getLineSpacing();
    }

//TODO
//  private static boolean isMonospaced(FontMetrics fontMetrics) {
//    boolean isMonospaced = true;
//    int charWidth = -1;
//    for (int codePoint = 0; codePoint < 128; codePoint++) {
//      if (Character.isValidCodePoint(codePoint)) {
//        char character = (char) codePoint;
//        if (isWordCharacter(character)) {
//          int w = fontMetrics.charWidth(character);
//          if (charWidth != -1) {
//            if (w != charWidth) {
//              isMonospaced = false;
//              break;
//            }
//          } else {
//            charWidth = w;
//          }
//        }
//      }
//    }
//    return isMonospaced;
//  }

    private static boolean isWordCharacter(char character) {
        return Character.isLetterOrDigit(character);
    }

    public @NotNull javafx.scene.paint.Color getBackground() {
        return FxTransformers.toFxColor(getWindowBackground());
    }

    public @NotNull javafx.scene.paint.Color getForeground() {
        return FxTransformers.toFxColor(getWindowForeground());
    }

    private void doRepaint() {
        if (!myTerminalTextBuffer.tryLock()) {
            repaint();
            return;
        }
        try {
            renderer.clearFrame();
            fixScrollBarThumbVisibility();
            // update myClientScrollOrigin as scrollArea might have been invoked after last WeakRedrawTimer action
            updateScrolling(false);
            renderer.drawBuffer(myTerminalTextBuffer, swingClientScrollOrigin, myTermSize,
                    mySelection.get(), findResultHighlighted.get() ? myFindResult : null,
                    myFillCharacterBackgroundIncludingLineSpacing);
            int cursorY = myCursor.getCoordY();
            if (cursorY < getRowCount() && !input.hasUncommittedChars()) {
                int cursorX = myCursor.getCoordX();
                Pair<Character, TextStyle> sc = myTerminalTextBuffer.getStyledCharAt(cursorX, cursorY);
                String cursorChar = "" + sc.getFirst();
                if (Character.isHighSurrogate(sc.getFirst())) {
                    cursorChar += myTerminalTextBuffer.getStyledCharAt(cursorX + 1, cursorY).getFirst();
                }
                TextStyle normalStyle = sc.getSecond() != null ? sc.getSecond() : myStyleState.getCurrent();
                TextStyle cursorStyle;
                if (inSelection(cursorX, cursorY)) {
                    cursorStyle = renderer.getSelectionStyle(normalStyle);
                } else {
                    cursorStyle = normalStyle;
                }
                myCursor.drawCursor(cursorChar, cursorStyle);
            }
        } finally {
            myTerminalTextBuffer.unlock();
        }
        renderer.resetColorCache();
        if (input.hasUncommittedChars()) {
            renderer.drawComposition(myCursor.getCoordX(), myCursor.getCoordY(), input.getUncommittedChars(), myNormalFont);
        }
        renderer.drawMargins();
    }

    /**
     * Hides/shows thumb in scroll bar.
     */
    private void fixScrollBarThumbVisibility() {
        if (scrollBarThumbVisible && myTerminalTextBuffer.getHistoryLinesCount() == 0) {
            this.scrollBar.getStyleClass().add("no-thumb");
            scrollBarThumbVisible = false;
        } else if (!scrollBarThumbVisible && myTerminalTextBuffer.getHistoryLinesCount() != 0) {
            this.scrollBar.getStyleClass().remove("no-thumb");
            scrollBarThumbVisible = true;
        }
    }

    private boolean inSelection(int x, int y) {
        return mySelection.get() != null && mySelection.get().contains(new Point(x, y));
    }

    public int getPixelWidth() {
        return (int) Math.round(myCharSize.getWidth() * myTermSize.getColumns() + getInsetX());
    }

    public int getPixelHeight() {
        return (int) Math.round(myCharSize.getHeight() * myTermSize.getRows());
    }

    int getColumnCount() {
        return myTermSize.getColumns();
    }

    private int getRowCount() {
        return myTermSize.getRows();
    }

    public String getWindowTitle() {
        return myWindowTitle;
    }

    @Override
    public @NotNull Color getWindowForeground() {
        return renderer.getDefaultForeground();
    }

    @Override
    public @NotNull Color getWindowBackground() {
        return renderer.getDefaultBackground();
    }

    protected int getInsetX() {
        return 4;
    }

    public void addTerminalMouseListener(final TerminalMouseListener listener) {
        input.addTerminalMouseListener(listener);
    }

    private class TerminalCursor {

        // cursor state
        private boolean myCursorIsShown; // blinking state

        private final Point myCursorCoordinates = new Point();

        private @Nullable CursorShape myShape;

        // terminal modes
        private boolean myShouldDrawCursor = true;

        private long myLastCursorChange;

        private boolean myCursorHasChanged;

        public void setX(int x) {
            myCursorCoordinates.x = x;
            cursorChanged();
        }

        public void setY(int y) {
            myCursorCoordinates.y = y;
            cursorChanged();
        }

        public int getCoordX() {
            if (myTypeAheadManager != null) {
                return myTypeAheadManager.getCursorX() - 1;
            }
            return myCursorCoordinates.x;
        }

        public int getCoordY() {
            return myCursorCoordinates.y - 1 - swingClientScrollOrigin;
        }

        public void setShouldDrawCursor(boolean shouldDrawCursor) {
            myShouldDrawCursor = shouldDrawCursor;
        }

        public boolean isBlinking() {
            return getEffectiveShape().isBlinking() && (getBlinkingPeriod() > 0);
        }

        public void cursorChanged() {
            myCursorHasChanged = true;
            myLastCursorChange = System.currentTimeMillis();
            repaint();
        }

        private boolean cursorShouldChangeBlinkState(long currentTime) {
            return currentTime - myLastCursorChange > getBlinkingPeriod();
        }

        public void changeStateIfNeeded() {
            if (!canvas.isFocused()) {
                return;
            }
            long currentTime = System.currentTimeMillis();
            if (cursorShouldChangeBlinkState(currentTime)) {
                myCursorIsShown = !myCursorIsShown;
                myLastCursorChange = currentTime;
                myCursorHasChanged = false;
                repaint();
            }
        }

        private TerminalCursorState computeBlinkingState() {
            if (!isBlinking() || myCursorHasChanged || myCursorIsShown) {
                return TerminalCursorState.SHOWING;
            }
            return TerminalCursorState.HIDDEN;
        }

        private TerminalCursorState computeCursorState() {
            if (!myShouldDrawCursor) {
                return TerminalCursorState.HIDDEN;
            }
            if (!canvas.isFocused()) {
                return TerminalCursorState.NO_FOCUS;
            }
            return computeBlinkingState();
        }

        /** Draws the caret in its current focus and blink state. */
        void drawCursor(String text, TextStyle style) {
            TerminalCursorState state = computeCursorState();
            if (state == TerminalCursorState.HIDDEN) {
                return;
            }
            int x = getCoordX();
            int y = getCoordY();
            if (y < 0 || y >= myTermSize.getRows()) {
                return;
            }
            renderer.drawCursor(text, style, x, y, state, this::getEffectiveShape);
        }

        void setShape(@Nullable CursorShape shape) {
            myShape = shape;
        }

        @NotNull
        CursorShape getEffectiveShape() {
            return Objects.requireNonNullElse(myShape, CursorShape.BLINK_BLOCK);
        }
    }

    private int getBlinkingPeriod() {
        if (myBlinkingPeriod != mySettingsProvider.caretBlinkingMs()) {
            setBlinkingPeriod(mySettingsProvider.caretBlinkingMs());
        }
        return myBlinkingPeriod;
    }

    protected @NotNull Font getFontToDisplay(char[] text, int start, int end, @NotNull TextStyle style) {
        boolean bold = style.hasOption(TextStyle.Option.BOLD);
        boolean italic = style.hasOption(TextStyle.Option.ITALIC);
        // workaround to fix Swing bad rendering of bold special chars on Linux
        if (bold && mySettingsProvider.DECCompatibilityMode() && CharacterSets.isDecBoxChar(text[start])) {
            return myNormalFont;
        }
        return bold ? (italic ? myBoldItalicFont : myBoldFont)
                : (italic ? myItalicFont : myNormalFont);
    }

    // Called in a background thread with myTerminalTextBuffer.lock() acquired
    @Override
    public void scrollArea(final int scrollRegionTop, final int scrollRegionSize, int dy) {
        scrollDy.addAndGet(dy);
        updateSelection(null, true);
    }

    // should be called on EDT
    public void scrollToShowAllOutput() {
        myTerminalTextBuffer.lock();
        try {
            int historyLines = myTerminalTextBuffer.getHistoryLinesCount();
            if (historyLines > 0) {
                int termHeight = myTermSize.getRows();
                setScrollBarRangeProperties(-historyLines, historyLines + termHeight, -historyLines, termHeight);
                TerminalModelListener modelListener = new TerminalModelListener() {
                    @Override
                    public void modelChanged() {
                        int zeroBasedCursorY = myCursor.myCursorCoordinates.y - 1;
                        if (zeroBasedCursorY + historyLines >= termHeight) {
                            myTerminalTextBuffer.removeModelListener(this);
                            Platform.runLater(() -> {
                                myTerminalTextBuffer.lock();
                                try {
                                    setScrollBarRangeProperties(0, myTermSize.getRows(),
                                            -myTerminalTextBuffer.getHistoryLinesCount(), myTermSize.getRows());
                                } finally {
                                    myTerminalTextBuffer.unlock();
                                }
                            });
                        }
                    }
                };
                myTerminalTextBuffer.addModelListener(modelListener);
                //we use listener only for value, because it is changed always (when min, max, visibleAmount) change
                scrollBar.valueProperty().addListener(new ChangeListener<Number>() {
                    @Override
                    public void changed(ObservableValue<? extends Number> ov, Number t, Number t1) {
                        scrollBar.valueProperty().removeListener(this);
                        myTerminalTextBuffer.removeModelListener(modelListener);
                    }
                });
            }
        } finally {
            myTerminalTextBuffer.unlock();
        }
    }

    private void updateScrolling(boolean forceUpdate) {
        int dy = scrollDy.getAndSet(0);
        boolean historyBufferLineCountChanged = myHistoryBufferLineCountChanged.getAndSet(false);
        if (dy == 0 && !forceUpdate && !historyBufferLineCountChanged) {
            return;
        }
        if (myScrollingEnabled) {
            int value = swingClientScrollOrigin;
            int historyLineCount = myTerminalTextBuffer.getHistoryLinesCount();
            if (value == 0) {
                setScrollBarRangeProperties(myTermSize.getRows(), myTermSize.getRows(), -historyLineCount, myTermSize.getRows());
            } else {
                // if scrolled to a specific area, update scroll to keep showing this area
                setScrollBarRangeProperties(
                        Math.min(Math.max(value + dy, -historyLineCount), myTermSize.getRows()),
                        myTermSize.getRows(),
                        -historyLineCount,
                        myTermSize.getRows());
            }
        } else {
            setScrollBarRangeProperties(myTermSize.getRows(), myTermSize.getRows(), 0, myTermSize.getRows());
        }
    }

    private void setScrollBarRangeProperties(int value, int extent, int min, int max) {
        this.scrollBar.setVisibleAmount(extent);
        this.scrollBar.setMin(min);
        this.scrollBar.setMax(max);
        //value is updated in the end, because we have listener on value.
        this.scrollBar.setValue(value);
    }

    public void setCursor(final int x, final int y) {
        myCursor.setX(x);
        myCursor.setY(y);
    }

    @Override
    public void setCursorShape(@Nullable CursorShape cursorShape) {
        myCursor.setShape(cursorShape);
    }

    public void beep() {
        if (mySettingsProvider.audibleBell()) {
            Toolkit.getDefaultToolkit().beep();
        }
    }

    public @Nullable Rectangle2D getBounds(@NotNull TerminalLineIntervalHighlighting highlighting) {
        TerminalLine line = highlighting.getLine();
        int index = myTerminalTextBuffer.findScreenLineIndex(line);
        if (index >= 0 && !highlighting.isDisposed()) {
            return getBounds(new LineCellInterval(index, highlighting.getStartOffset(), highlighting.getEndOffset() + 1));
        }
        return null;
    }

    @NotNull Rectangle2D getBounds(@NotNull LineCellInterval cellInterval) {
        var x = cellInterval.getStartColumn() * myCharSize.getWidth() + getInsetX();
        var y = cellInterval.getLine() * myCharSize.getHeight();
        return new Rectangle2D(x, y, myCharSize.getWidth() * cellInterval.getCellCount(), myCharSize.getHeight());
    }

    public TerminalTextBuffer getTerminalTextBuffer() {
        return myTerminalTextBuffer;
    }

    @Override
    public @Nullable TerminalSelection getSelection() {
        return mySelection.get();
    }

    @Override
    public boolean ambiguousCharsAreDoubleWidth() {
        return mySettingsProvider.ambiguousCharsAreDoubleWidth();
    }

    @Override
    public void setBracketedPasteMode(boolean bracketedPasteModeEnabled) {
        input.setBracketedPasteMode(bracketedPasteModeEnabled);
    }

    public LinesBuffer getScrollBuffer() {
        return myTerminalTextBuffer.getHistoryBuffer();
    }

    @Override
    public void setCursorVisible(boolean isCursorVisible) {
        myCursor.setShouldDrawCursor(isCursorVisible);
    }

    protected @NotNull ContextMenu createPopupMenu(@NotNull TerminalActionProvider actionProvider) {
        ContextMenu menu = new ContextMenu();
        TerminalAction.fillMenu(menu, actionProvider);
        return menu;
    }

    @Override
    public void useAlternateScreenBuffer(boolean useAlternateScreenBuffer) {
        myScrollingEnabled = !useAlternateScreenBuffer;
        Platform.runLater(() -> {
            updateScrolling(true);
            if (myUsingAlternateBuffer != myTerminalTextBuffer.isUsingAlternateBuffer()) {
                myUsingAlternateBuffer = myTerminalTextBuffer.isUsingAlternateBuffer();
                if (mySettingsProvider.shouldDisableLineSpacingForAlternateScreenBuffer()) {
                    Timeline timeline = new Timeline(new KeyFrame(Duration.millis(10), e -> {
                        reinitFontAndResize();
                    }));
                    timeline.setCycleCount(1);
                    timeline.play();
                }
            }
        });
    }

    public TerminalOutputStream getTerminalOutputStream() {
        return myTerminalStarter;
    }

    @Override
    public void setWindowTitle(@NotNull String windowTitle) {
        myWindowTitle = windowTitle;
    }

    @Override
    public List<TerminalAction> getActions() {
        return List.of(
                new TerminalAction(mySettingsProvider.getOpenUrlActionPresentation(), input -> {
                    return openSelectedTextAsURL();
                }).withEnabledSupplier(this::isSelectedTextUrl),
                new TerminalAction(mySettingsProvider.getCopyActionPresentation(), input::handleCopy) {
                    @Override
                    public boolean isEnabled(@Nullable KeyEvent e) {
                        return e != null || mySelection.get() != null;
                    }
                }.withMnemonicKey(KeyCode.C),
                new TerminalAction(mySettingsProvider.getPasteActionPresentation(), input -> {
                    handlePaste();
                    return true;
                }).withMnemonicKey(KeyCode.P).withEnabledSupplier(() -> input.getClipboardString() != null),
                new TerminalAction(mySettingsProvider.getSelectAllActionPresentation(), input -> {
                    selectAll();
                    return true;
                }),
                new TerminalAction(mySettingsProvider.getClearBufferActionPresentation(), input -> {
                    clearBuffer();
                    return true;
                }).withMnemonicKey(KeyCode.K).withEnabledSupplier(() ->
                        !myTerminalTextBuffer.isUsingAlternateBuffer()).separatorBefore(true),
                new TerminalAction(mySettingsProvider.getPageUpActionPresentation(), input -> {
                    pageUp();
                    return true;
                }).withEnabledSupplier(() -> !myTerminalTextBuffer.isUsingAlternateBuffer()).separatorBefore(true),
                new TerminalAction(mySettingsProvider.getPageDownActionPresentation(), input -> {
                    pageDown();
                    return true;
                }).withEnabledSupplier(() -> !myTerminalTextBuffer.isUsingAlternateBuffer()),
                new TerminalAction(mySettingsProvider.getLineUpActionPresentation(), input -> {
                    scrollUp();
                    return true;
                }).withEnabledSupplier(() -> !myTerminalTextBuffer.isUsingAlternateBuffer()).separatorBefore(true),
                new TerminalAction(mySettingsProvider.getLineDownActionPresentation(), input -> {
                    scrollDown();
                    return true;
                }));
    }

    public void selectAll() {
        var selection = new TerminalSelection(new Point(0, -myTerminalTextBuffer.getHistoryLinesCount()),
                new Point(myTermSize.getColumns(), myTerminalTextBuffer.getScreenLinesCount()));
        updateSelection(selection, true);
    }

    @NotNull
    public boolean isSelectedTextUrl() {
        String selectedText = getSelectedText();
        if (selectedText != null) {
            try {
                URI uri = new URI(selectedText);
                //noinspection ResultOfMethodCallIgnored
                uri.toURL();
                return true;
            } catch (Exception e) {
                //pass
            }
        }
        return false;
    }

    @Nullable
    private String getSelectedText() {
        if (mySelection.get() != null) {
            Pair<Point, Point> points = mySelection.get().pointsForRun(myTermSize.getColumns());
            if (points.getFirst() != null || points.getSecond() != null) {
                return SelectionUtil
                        .getSelectedText(points.getFirst(), points.getSecond(), myTerminalTextBuffer);
            }
        }
        return null;
    }

    public boolean openSelectedTextAsURL() {
        if (Desktop.isDesktopSupported()) {
            try {
                String selectedText = getSelectedText();
                if (selectedText != null) {
                    EventQueue.invokeLater(() -> {
                        try {
                            Desktop.getDesktop().browse(new URI(selectedText));
                        } catch (Exception ex) {
                            logger.error("Error opening url: {}", selectedText, ex);
                        }
                    });
                }
            } catch (Exception e) {
                //ok then
            }
        }
        return false;
    }

    public void clearBuffer() {
        clearBuffer(true);
    }

    /**
     * @param keepLastLine true to keep last line (e.g. to keep terminal prompt)
     *                     false to clear entire terminal panel (relevant for terminal console)
     */
    protected void clearBuffer(boolean keepLastLine) {
        if (!myTerminalTextBuffer.isUsingAlternateBuffer()) {
            myTerminalTextBuffer.clearHistory();
            if (myCoordsAccessor != null) {
                if (keepLastLine) {
                    if (myCoordsAccessor.getY() > 0) {
                        TerminalLine lastLine = myTerminalTextBuffer.getLine(myCoordsAccessor.getY() - 1);
                        myTerminalTextBuffer.clearScreenBuffer();
                        myCoordsAccessor.setY(0);
                        myCursor.setY(1);
                        myTerminalTextBuffer.addLine(lastLine);
                    }
                } else {
                    myTerminalTextBuffer.clearScreenBuffer();
                    myCoordsAccessor.setX(0);
                    myCoordsAccessor.setY(1);
                    myCursor.setX(0);
                    myCursor.setY(1);
                }
            }
            scrollBar.setValue(scrollBar.getMin());
            updateScrolling(true);
            swingClientScrollOrigin = resolveSwingScrollBarValue();
        }
    }

    @Override
    public TerminalActionProvider getNextProvider() {
        return myNextActionProvider;
    }

    @Override
    public void setNextProvider(TerminalActionProvider provider) {
        myNextActionProvider = provider;
    }

    public void handlePaste() {
        input.handlePaste();
    }

    /**
     * Copies the selection to the clipboard.
     *
     * @param unselect whether to clear the selection after copying
     * @param useSystemSelectionClipboardIfAvailable whether to prefer the system selection clipboard
     */
    public void handleCopy(boolean unselect, boolean useSystemSelectionClipboardIfAvailable) {
        input.handleCopy(unselect, useSystemSelectionClipboardIfAvailable);
    }

    public void dispose() {
        myRepaintTimeLine.stop();
    }

    void logScrollBar() {
        logger.info("ScrollBar value: {}, visibleAmount: {}, min: {}, max: {}", this.scrollBar.getValue(),
                this.scrollBar.getVisibleAmount(), this.scrollBar.getMin(), this.scrollBar.getMax());
    }

    void updateSelection(TerminalSelection selection, boolean updateSelectedText) {
        this.updateSelectedText = updateSelectedText;
        //change listener -> updateSelectedText()
        mySelection.set(selection);
    }

    void updateSelectedText() {
        if (this.updateSelectedText || mySelection.get() == null) {
            selectedText.set(getSelectedText());
        }
        this.updateSelectedText = true;
    }

//    private void doOnTextSelected() {
//        selectedText.set(getSelectedText());
//    }
//
//    private void doOnTextUnselected() {
//        mySelection.set(null);
//        selectedText.set(null);
//    }
}
