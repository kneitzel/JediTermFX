package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.HyperlinkStyle;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.TextStyle.Option;
import com.techsenger.jeditermfx.core.compatibility.Point;
import com.techsenger.jeditermfx.core.emulator.mouse.MouseMode;
import com.techsenger.jeditermfx.core.emulator.mouse.TerminalMouseListener;
import com.techsenger.jeditermfx.core.model.SelectionUtil;
import com.techsenger.jeditermfx.core.model.TerminalSelection;
import com.techsenger.jeditermfx.core.model.TerminalTextBuffer;
import com.techsenger.jeditermfx.core.model.hyperlinks.LinkInfo;
import com.techsenger.jeditermfx.ui.hyperlinks.LinkInfoEx;
import com.techsenger.jeditermfx.ui.input.FxMouseEvent;
import com.techsenger.jeditermfx.ui.input.FxMouseWheelEvent;
import com.techsenger.jeditermfx.ui.settings.SettingsProvider;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ObjectProperty;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ContextMenu;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodRequests;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import kotlin.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.techsenger.jeditermfx.core.util.Platform.isWindows;

/** Handles mouse, keyboard, clipboard and input-method events for a terminal canvas. */
final class TerminalInputHandler {

    private static final Logger logger = LoggerFactory.getLogger(TerminalPanel.class);

    private final TerminalPanel panel;
    private final Canvas canvas;
    private final Pane canvasPane;
    private final SettingsProvider mySettingsProvider;
    private final TerminalTextBuffer myTerminalTextBuffer;
    private final ObjectProperty<TerminalSelection> mySelection;
    private final TerminalCopyPasteHandler myCopyPasteHandler;

    private ContextMenu popup;

    private MouseMode myMouseMode = MouseMode.MOUSE_REPORTING_NONE;

    private Point mySelectionStartPoint = null;

    private String myInputMethodUncommittedChars;

    private LinkInfo myHoveredHyperlink = null;

    private Cursor myCursorType = Cursor.DEFAULT;

    private LinkInfoEx.HoverConsumer myLinkHoverConsumer;

    private volatile boolean myBracketedPasteMode;

    private boolean myIgnoreNextKeyTypedEvent;

    /**
     * Connects the canvas events to the panel, buffer and clipboard.
     *
     * @param panel the owner of the view and terminal session
     * @param canvas the surface that receives events
     * @param canvasPane the popup anchor
     * @param settings the input settings
     * @param buffer the terminal text buffer
     * @param selection the panel's selection property
     * @param clipboard the clipboard handler
     */
    TerminalInputHandler(TerminalPanel panel, Canvas canvas, Pane canvasPane, SettingsProvider settings,
                         TerminalTextBuffer buffer, ObjectProperty<TerminalSelection> selection,
                         TerminalCopyPasteHandler clipboard) {
        this.panel = panel;
        this.canvas = canvas;
        this.canvasPane = canvasPane;
        mySettingsProvider = settings;
        myTerminalTextBuffer = buffer;
        mySelection = selection;
        myCopyPasteHandler = clipboard;
    }

    /** Installs the JavaFX handlers in their dispatch order. */
    void installHandlers() {
        this.canvas.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.isConsumed()) {
                return;
            }
            myIgnoreNextKeyTypedEvent = false;
            if (TerminalAction.processEvent(panel, e) || processTerminalKeyPressed(e)) {
                e.consume();
                myIgnoreNextKeyTypedEvent = true;
            }
        });
        this.canvas.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            if (e.isConsumed()) {
                return;
            }
            if (myIgnoreNextKeyTypedEvent || processTerminalKeyTyped(e)) {
                e.consume();
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_MOVED, (e) -> {
            handleHyperlinks(createPoint(e));
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, e -> {
            doOnMouseDragged(e);
        });
        this.canvas.addEventHandler(ScrollEvent.SCROLL, e -> {
            if (panel.isLocalMouseAction(e)) {
                panel.handleMouseWheelEvent(e);
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            if (myLinkHoverConsumer != null) {
                myLinkHoverConsumer.onMouseExited();
                myLinkHoverConsumer = null;
            }
            updateHoveredHyperlink(null);
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                if (e.getClickCount() == 1) {
                    mySelectionStartPoint = panelToCharCoords(createPoint(e));
                    panel.updateSelection(null, true);
                    panel.repaint();
                }
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_RELEASED, e -> {
            this.canvas.requestFocus();
            if (mySelection.get() != null) {
                panel.updateSelectedText();
            }
            panel.repaint();
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            doOnMouseClicked(e);
        });
        this.canvas.inputMethodRequestsProperty().set(new MyInputMethodRequests());
        this.canvas.setOnInputMethodTextChanged(e -> processInputMethodEvent(e));
    }

    /** @param mode the mouse-reporting mode requested by the terminal */
    void setMouseMode(MouseMode mode) {
        myMouseMode = mode;
    }

    /** @param enabled whether pasted text should be wrapped in bracketed-paste markers */
    void setBracketedPasteMode(boolean enabled) {
        myBracketedPasteMode = enabled;
    }

    /** @return the hyperlink currently under the pointer */
    @Nullable LinkInfo getHoveredHyperlink() {
        return myHoveredHyperlink;
    }

    /** @return the current input-method composition, if present */
    @Nullable String getUncommittedChars() {
        return myInputMethodUncommittedChars;
    }

    /** @return whether the input method is composing text */
    boolean hasUncommittedChars() {
        return myInputMethodUncommittedChars != null && myInputMethodUncommittedChars.length() > 0;
    }

    private void doOnMouseDragged(MouseEvent e) {
        if (!panel.isLocalMouseAction(e)) {
            return;
        }
        final Point charCoords = panelToCharCoords(createPoint(e));
        if (mySelection.get() == null) {
            // prevent unlikely case where drag started outside terminal panel
            if (mySelectionStartPoint == null) {
                mySelectionStartPoint = charCoords;
            }
            panel.updateSelection(new TerminalSelection(new Point(mySelectionStartPoint)), false);
        }
        panel.repaint();
        mySelection.get().updateEnd(charCoords);
        if (mySettingsProvider.copyOnSelect()) {
            handleCopyOnSelect();
        }
        if (e.getY() < 0) {
            panel.moveScrollBar((int) ((e.getY()) * TerminalPanel.SCROLL_SPEED));
        }
        if (e.getY() > panel.getPixelHeight()) {
            panel.moveScrollBar((int) ((e.getY() - panel.getPixelHeight()) * TerminalPanel.SCROLL_SPEED));
        }
    }

    private void doOnMouseClicked(MouseEvent e) {
        this.canvas.requestFocus();
        if (this.popup != null && e.getButton() == MouseButton.PRIMARY) {
            this.popup.hide();
            return;
        }
        var point = createPoint(e);
        HyperlinkStyle hyperlink = isFollowLinkEvent(e) ? findHyperlink(point) : null;
        if (hyperlink != null) {
            hyperlink.getLinkInfo().navigate();
        } else if (e.getButton() == MouseButton.PRIMARY && panel.isLocalMouseAction(e)) {
            int count = e.getClickCount();
            if (count == 1) {
                // do nothing
            } else if (count == 2) {
                // select word
                final Point charCoords = panelToCharCoords(point);
                Point start = SelectionUtil.getPreviousSeparator(charCoords, myTerminalTextBuffer);
                Point stop = SelectionUtil.getNextSeparator(charCoords, myTerminalTextBuffer);
                var sel = new TerminalSelection(start);
                sel.updateEnd(stop);
                panel.updateSelection(sel, true);
                if (mySettingsProvider.copyOnSelect()) {
                    handleCopyOnSelect();
                }
            } else if (count == 3) {
                // select line
                final Point charCoords = panelToCharCoords(point);
                int startLine = charCoords.y;
                while (startLine > -panel.getScrollBuffer().getLineCount()
                        && myTerminalTextBuffer.getLine(startLine - 1).isWrapped()) {
                    startLine--;
                }
                int endLine = charCoords.y;
                while (endLine < myTerminalTextBuffer.getHeight()
                        && myTerminalTextBuffer.getLine(endLine).isWrapped()) {
                    endLine++;
                }
                var sel = new TerminalSelection(new Point(0, startLine));
                sel.updateEnd(new Point(panel.getColumnCount(), endLine));
                panel.updateSelection(sel, true);
                if (mySettingsProvider.copyOnSelect()) {
                    handleCopyOnSelect();
                }
            }
        } else if (e.getButton() == MouseButton.MIDDLE && mySettingsProvider.pasteOnMiddleMouseClick()
                && panel.isLocalMouseAction(e)) {
            handlePasteSelection();
        } else if (e.getButton() == MouseButton.SECONDARY) {
            HyperlinkStyle contextHyperlink = findHyperlink(point);
            TerminalActionProvider provider =
                    getTerminalActionProvider(contextHyperlink != null ? contextHyperlink.getLinkInfo() : null, e);
            popup = panel.createPopupMenu(provider);
            popup.setOnHidden(popupEvent -> {
                popup = null;
            });
            popup.show(this.canvasPane, e.getScreenX(), e.getScreenY());
        }
        panel.repaint();
    }

    private boolean isFollowLinkEvent(@NotNull MouseEvent e) {
        return myCursorType == Cursor.HAND && e.getButton() == MouseButton.PRIMARY;
    }

    private Point2D createPoint(MouseEvent e) {
        return new Point2D(e.getX(), e.getY());
    }

    private Point2D createPoint(ScrollEvent e) {
        return new Point2D(e.getX(), e.getY());
    }

    private void handleHyperlinks(@NotNull Point2D panelPoint) {
        Cell cell = panel.panelPointToCell(panelPoint);
        HyperlinkStyle linkStyle = findHyperlink(cell);
        LinkInfo linkInfo = linkStyle != null ? linkStyle.getLinkInfo() : null;
        LinkInfoEx.HoverConsumer linkHoverConsumer = LinkInfoEx.getHoverConsumer(linkInfo);
        if (linkHoverConsumer != myLinkHoverConsumer) {
            if (myLinkHoverConsumer != null) {
                myLinkHoverConsumer.onMouseExited();
            }
            if (linkHoverConsumer != null) {
                LineCellInterval lineCellInterval = findIntervalWithStyle(cell, linkStyle);
                linkHoverConsumer.onMouseEntered(this.canvas, panel.getBounds(lineCellInterval));
            }
        }
        myLinkHoverConsumer = linkHoverConsumer;
        if (linkStyle != null
                && linkStyle.getHighlightMode() != HyperlinkStyle.HighlightMode.NEVER_WITH_ORIGINAL_COLOR
                && linkStyle.getHighlightMode() != HyperlinkStyle.HighlightMode.NEVER_WITH_CUSTOM_COLOR) {
            updateHoveredHyperlink(linkStyle.getLinkInfo());
        } else {
            updateHoveredHyperlink(null);
        }
    }

    private void updateHoveredHyperlink(@Nullable LinkInfo hoveredHyperlink) {
        if (myHoveredHyperlink != hoveredHyperlink) {
            updateCursor(hoveredHyperlink != null ? Cursor.HAND : Cursor.DEFAULT);
            myHoveredHyperlink = hoveredHyperlink;
            panel.repaint();
        }
    }

    private @NotNull LineCellInterval findIntervalWithStyle(@NotNull Cell initialCell, @NotNull HyperlinkStyle style) {
        int startColumn = initialCell.getColumn();
        while (startColumn > 0 && style == myTerminalTextBuffer.getStyleAt(startColumn - 1, initialCell.getLine())) {
            startColumn--;
        }
        int endColumn = initialCell.getColumn();
        while (endColumn < myTerminalTextBuffer.getWidth() - 1 && style ==
                myTerminalTextBuffer.getStyleAt(endColumn + 1, initialCell.getLine())) {
            endColumn++;
        }
        return new LineCellInterval(initialCell.getLine(), startColumn, endColumn);
    }

    private @Nullable HyperlinkStyle findHyperlink(@NotNull Point2D p) {
        return findHyperlink(panel.panelPointToCell(p));
    }

    private @Nullable HyperlinkStyle findHyperlink(@Nullable Cell cell) {
        if (cell != null && cell.getColumn() >= 0 && cell.getColumn() < myTerminalTextBuffer.getWidth()
                && cell.getLine() >= -myTerminalTextBuffer.getHistoryLinesCount()
                && cell.getLine() <= myTerminalTextBuffer.getHeight()) {
            TextStyle style = myTerminalTextBuffer.getStyleAt(cell.getColumn(), cell.getLine());
            if (style instanceof HyperlinkStyle) {
                return (HyperlinkStyle) style;
            }
        }
        return null;
    }

    private void updateCursor(Cursor cursorType) {
        if (cursorType != myCursorType) {
            myCursorType = cursorType;
            this.canvas.setCursor(myCursorType);
        }
    }

    boolean isLocalMouseAction(MouseEvent e) {
        return mySettingsProvider.forceActionOnMouseReporting() || (isMouseReporting() == e.isShiftDown());
    }

    boolean isLocalMouseAction(ScrollEvent e) {
        return mySettingsProvider.forceActionOnMouseReporting() || (isMouseReporting() == e.isShiftDown());
    }

    boolean isRemoteMouseAction(MouseEvent e) {
        return isMouseReporting() && !e.isShiftDown();
    }

    boolean isRemoteMouseAction(ScrollEvent e) {
        return isMouseReporting() && !e.isShiftDown();
    }

    private boolean isMouseReporting() {
        return myMouseMode != MouseMode.MOUSE_REPORTING_NONE;
    }

    private @NotNull Point panelToCharCoords(final Point2D p) {
        Cell cell = panel.panelPointToCell(p);
        return new Point(cell.getColumn(), cell.getLine());
    }

    private void copySelection(@Nullable Point selectionStart,
                               @Nullable Point selectionEnd,
                               boolean useSystemSelectionClipboardIfAvailable) {
        if (selectionStart == null || selectionEnd == null) {
            return;
        }
        String selectedText = SelectionUtil.getSelectedText(selectionStart, selectionEnd, myTerminalTextBuffer);
        if (selectedText.length() != 0) {
            myCopyPasteHandler.setContents(selectedText, useSystemSelectionClipboardIfAvailable);
        }
    }

    private void pasteFromClipboard(boolean useSystemSelectionClipboardIfAvailable) {
        String text = myCopyPasteHandler.getContents(useSystemSelectionClipboardIfAvailable);
        if (text == null) {
            return;
        }
        try {
            // Sanitize clipboard text to use CR as the line separator.
            // See https://github.com/JetBrains/jediterm/issues/136.
            if (!isWindows()) {
                // On Windows, Java automatically does this CRLF->LF sanitization, but
                // other terminals on Unix typically also do this sanitization, so
                // maybe JediTerm also should.
                text = text.replace("\r\n", "\n");
            }
            text = text.replace('\n', '\r');
            if (myBracketedPasteMode) {
                text = "\u001b[200~" + text + "\u001b[201~";
            }
            panel.getTerminalStarter().sendString(text, true);
        } catch (RuntimeException e) {
            logger.info("", e);
        }
    }

    @Nullable
    String getClipboardString() {
        return myCopyPasteHandler.getContents(false);
    }

    void addTerminalMouseListener(final TerminalMouseListener listener) {
        this.canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            if (mySettingsProvider.enableMouseReporting() && panel.isRemoteMouseAction(e)) {
                Point p = panelToCharCoords(createPoint(e));
                listener.mousePressed(p.x, p.y, new FxMouseEvent(e));
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_RELEASED, e -> {
            if (mySettingsProvider.enableMouseReporting() && panel.isRemoteMouseAction(e)) {
                Point p = panelToCharCoords(createPoint(e));
                listener.mouseReleased(p.x, p.y, new FxMouseEvent(e));
            }
        });
        this.canvas.addEventHandler(ScrollEvent.SCROLL, e -> {
            if (mySettingsProvider.enableMouseReporting() && panel.isRemoteMouseAction(e)) {
                panel.updateSelection(null, true);
                Point p = panelToCharCoords(createPoint(e));
                listener.mouseWheelMoved(p.x, p.y, new FxMouseWheelEvent(e));
            }
            if (myTerminalTextBuffer.isUsingAlternateBuffer() && mySettingsProvider.sendArrowKeysInAlternativeMode()) {
                //Send Arrow keys instead
                final byte[] arrowKeys;
                if (e.getDeltaY() > 0) {
                    arrowKeys = panel.getTerminalStarter().getTerminal().getCodeForKey(KeyCode.UP.getCode(), 0);
                } else {
                    arrowKeys = panel.getTerminalStarter().getTerminal().getCodeForKey(KeyCode.DOWN.getCode(), 0);
                }
                for (int i = 0; i < Math.abs(getUnitsToScroll(e)); i++) {
                    panel.getTerminalStarter().sendBytes(arrowKeys, false);
                }
                e.consume();
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_MOVED, e -> {
            if (mySettingsProvider.enableMouseReporting() && panel.isRemoteMouseAction(e)) {
                Point p = panelToCharCoords(createPoint(e));
                listener.mouseMoved(p.x, p.y, new FxMouseEvent(e));
            }
        });
        this.canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, e -> {
            if (mySettingsProvider.enableMouseReporting() && panel.isRemoteMouseAction(e)) {
                Point p = panelToCharCoords(createPoint(e));
                listener.mouseDragged(p.x, p.y, new FxMouseEvent(e));
            }
        });
    }

    /**
     * Scrolls the viewport for a local mouse wheel event.
     *
     * @param event the event offered by the panel's scroll hook
     */
    void handleMouseWheelEvent(@NotNull ScrollEvent event) {
        int unitsToScroll = getUnitsToScroll(event);
        if (event.isShiftDown() || unitsToScroll == 0 || Math.abs(event.getDeltaY()) < 0.01) {
            return;
        }
        panel.moveScrollBar(unitsToScroll);
        event.consume();
    }

    private static int getUnitsToScroll(ScrollEvent event) {
        // Assume that each scroll unit corresponds to 40.0 pixels, which is a typical value.
        int unitsToScroll = (int) Math.round(event.getDeltaY() / 40.0);
        return unitsToScroll * -1;
    }

    private @NotNull TerminalActionProvider getTerminalActionProvider(@Nullable LinkInfo linkInfo, @NotNull MouseEvent e) {
        LinkInfoEx.PopupMenuGroupProvider popupMenuGroupProvider = LinkInfoEx.getPopupMenuGroupProvider(linkInfo);
        if (popupMenuGroupProvider != null) {
            return new TerminalActionProvider() {

                @Override
                public List<TerminalAction> getActions() {
                    return new ArrayList<>();//TEMP TEMP TEMP
                    //TODO
                    //return popupMenuGroupProvider.getPopupMenuGroup(e);
                }

                @Override
                public TerminalActionProvider getNextProvider() {
                    return panel;
                }

                @Override
                public void setNextProvider(TerminalActionProvider provider) {
                }
            };
        }
        return panel;
    }

    private static final byte ASCII_NUL = 0;

    private static final byte ASCII_ESC = 27;

    private boolean processTerminalKeyPressed(KeyEvent e) {
        if (hasUncommittedChars()) {
            return false;
        }
        try {
            final KeyCode keycode = e.getCode();
            final char keychar;
            if (!e.getText().isEmpty()) {
                keychar = e.getText().charAt(0);
            } else {
                keychar = '\uffff';
            }
            // numLock does not change the code sent by keypad VK_DELETE
            // although it send the char '.'
            if (keycode == KeyCode.DELETE && keychar == '.') {
                panel.getTerminalStarter().sendBytes(new byte[]{'.'}, true);
                return true;
            }
            // CTRL + Space is not handled in KeyEvent; handle it manually
            if (keychar == ' ' && e.isControlDown()) {
                panel.getTerminalStarter().sendBytes(new byte[]{ASCII_NUL}, true);
                return true;
            }
            final byte[] code = panel.getTerminalStarter().getTerminal().getCodeForKey(e.getCode().getCode(), getModifiersEx(e));
            if (code != null) {
                panel.getTerminalStarter().sendBytes(code, true);
                if (mySettingsProvider.scrollToBottomOnTyping() && isCodeThatScrolls(keycode)) {
                    panel.scrollToBottom();
                }
                return true;
            }
            if (isAltPressedOnly(e) && Character.isDefined(keychar) && mySettingsProvider.altSendsEscape()) {
                // Cannot use e.getKeyChar() on macOS:
                //  Option+f produces e.getKeyChar()='ƒ' (402), but 'f' (102) is needed.
                //  Option+b produces e.getKeyChar()='∫' (8747), but 'b' (98) is needed.
                panel.getTerminalStarter().sendString(new String(new char[]{ASCII_ESC, simpleMapKeyCodeToChar(e)}), true);
                return true;
            }
            if (e.getText().length() > 0 && Character.isISOControl(e.getText().codePointAt(0))) {
                // keys filtered out here will be processed in processTerminalKeyTyped
                return processCharacter(e, keychar);
            }
        } catch (Exception ex) {
            logger.error("Error sending pressed key to emulator", ex);
        }
        return false;
    }

    private static char simpleMapKeyCodeToChar(@NotNull KeyEvent e) {
        // zsh requires proper case of letter
        if (e.isShiftDown()) {
            return Character.toUpperCase(e.getText().charAt(0));
        }
        return Character.toLowerCase(e.getText().charAt(0));
    }

    private static boolean isAltPressedOnly(@NotNull KeyEvent e) {
        return e.isAltDown() && !e.isControlDown() && !e.isShiftDown();
    }

    private boolean processCharacter(@NotNull KeyEvent e, @NotNull char keyChar) {
        if (isAltPressedOnly(e) && mySettingsProvider.altSendsEscape()) {
            return false;
        }
        final char[] obuffer;
        obuffer = new char[]{keyChar};
        if (keyChar == '`' && e.isMetaDown()) {
            // Command + backtick is a short-cut on Mac OSX, so we shouldn't type anything
            return false;
        }
        panel.getTerminalStarter().sendString(new String(obuffer), true);
        if (mySettingsProvider.scrollToBottomOnTyping()) {
            panel.scrollToBottom();
        }
        return true;
    }

    private static boolean isCodeThatScrolls(KeyCode keycode) {
        return keycode == KeyCode.UP
                || keycode == KeyCode.DOWN
                || keycode == KeyCode.LEFT
                || keycode == KeyCode.RIGHT
                || keycode == KeyCode.BACK_SPACE
                || keycode == KeyCode.INSERT
                || keycode == KeyCode.DELETE
                || keycode == KeyCode.ENTER
                || keycode == KeyCode.HOME
                || keycode == KeyCode.END
                || keycode == KeyCode.PAGE_UP
                || keycode == KeyCode.PAGE_DOWN;
    }

    private boolean processTerminalKeyTyped(KeyEvent e) {
        if (hasUncommittedChars()) {
            return false;
        }
        var keyChar = e.getCharacter().charAt(0);
        if (e.getCharacter().length() == 0 || !Character.isISOControl((e.getCharacter().codePointAt(0)))) {
            // keys filtered out here will be processed in processTerminalKeyPressed
            try {
                return processCharacter(e, keyChar);
            } catch (Exception ex) {
                logger.error("Error sending typed key to emulator", ex);
            }
        }
        return false;
    }

    void handlePaste() {
        pasteFromClipboard(false);
    }

    private void handlePasteSelection() {
        pasteFromClipboard(true);
    }

    /**
     * Copies selected text to clipboard.
     *
     * @param unselect                               true to unselect currently selected text
     * @param useSystemSelectionClipboardIfAvailable true to use {@link Toolkit#getSystemSelection()} if available
     */
    void handleCopy(boolean unselect, boolean useSystemSelectionClipboardIfAvailable) {
        if (mySelection.get() != null) {
            Pair<Point, Point> points = mySelection.get().pointsForRun(panel.getColumnCount());
            copySelection(points.getFirst(), points.getSecond(), useSystemSelectionClipboardIfAvailable);
            if (unselect) {
                panel.updateSelection(null, true);
                panel.repaint();
            }
        }
    }

    boolean handleCopy(@Nullable KeyEvent e) {
        boolean ctrlC = e != null && e.getCode() == KeyCode.C && e.isControlDown()
                && !e.isAltDown() && !e.isMetaDown() && !e.isShiftDown();
        boolean sendCtrlC = ctrlC && mySelection.get() == null;
        panel.handleCopy(ctrlC, false);
        return !sendCtrlC;
    }

    private void handleCopyOnSelect() {
        panel.handleCopy(false, true);
    }

    /**
     * InputMethod implementation
     * For details read http://docs.oracle.com/javase/7/docs/technotes/guides/imf/api-tutorial.html
     */
    private void processInputMethodEvent(InputMethodEvent e) {
        if (e.getCommitted() == null) {
            return;
        }
        String committedText = e.getCommitted();
        if (!committedText.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (char c : committedText.toCharArray()) {
                if (c >= 0x20 && c != 0x7F) { // Filtering characters
                    sb.append(c);
                }
            }
            if (sb.length() > 0) {
                // Sending the committed text to myTerminalStarter
                panel.getTerminalStarter().sendString(sb.toString(), true);
            }
        }

        // Handling uncommitted text (in-progress input)
        ObservableList<InputMethodTextRun> composedTextRuns = e.getComposed();
        if (!composedTextRuns.isEmpty()) {
            StringBuilder uncommittedTextBuilder = new StringBuilder();
            for (InputMethodTextRun run : composedTextRuns) {
                uncommittedTextBuilder.append(run.getText()); // Extracting text from the run
            }
            myInputMethodUncommittedChars = uncommittedTextBuilder.toString();
        } else {
            // Reset if there is no uncommitted text
            myInputMethodUncommittedChars = null;
        }
    }

    private class MyInputMethodRequests implements InputMethodRequests {

        @Override
        public Point2D getTextLocation(int i) {
            var caret = panel.getInputMethodCaretPosition();
            var screenBounds = canvas.localToScreen(canvas.getBoundsInLocal());
            double screenX = screenBounds.getMinX();
            double screenY = screenBounds.getMinY();
            //if user enables screen scaling in his operating system we must correct x and y
            Screen screen = resolveScreen();
            var point = new Point2D((caret.getX() + screenX) * screen.getOutputScaleX(), (caret.getY() + screenY) * screen.getOutputScaleY());
            return point;
        }

        @Override
        public int getLocationOffset(int i, int i1) {
            return 0;
        }

        @Override
        public void cancelLatestCommittedText() {

        }

        @Override
        public String getSelectedText() {
            return null;
        }

        /**
         * Returns the screen that shows the top left corner of the window.
         *
         * @return
         */
        private Screen resolveScreen() {
            Stage stage = (Stage) canvas.getScene().getWindow();
            Rectangle2D stageBounds = new Rectangle2D(stage.getX(), stage.getY(), 0, 0);
            var screens = Screen.getScreensForRectangle(stageBounds);
            if (!screens.isEmpty()) {
                return screens.get(0);
            } else {
                return Screen.getPrimary();
            }
        }
    }

    private static int getModifiersEx(KeyEvent event) {
        int modifiers = 0;
        if (event.isShiftDown()) {
            modifiers |= InputEvent.SHIFT_DOWN_MASK;
        }
        if (event.isControlDown()) {
            modifiers |= InputEvent.CTRL_DOWN_MASK;
        }
        if (event.isAltDown()) {
            modifiers |= InputEvent.ALT_DOWN_MASK;
        }
        if (event.isMetaDown()) {
            modifiers |= InputEvent.META_DOWN_MASK;
        }
        return modifiers;
    }

}
