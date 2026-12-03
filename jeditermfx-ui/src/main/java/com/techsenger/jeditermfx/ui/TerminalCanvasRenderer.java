package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.Color;
import com.techsenger.jeditermfx.core.CursorShape;
import com.techsenger.jeditermfx.core.HyperlinkStyle;
import com.techsenger.jeditermfx.core.StyledTextConsumer;
import com.techsenger.jeditermfx.core.TerminalColor;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.TextStyle.Option;
import com.techsenger.jeditermfx.core.model.CharBuffer;
import com.techsenger.jeditermfx.core.model.StyleState;
import com.techsenger.jeditermfx.core.model.TerminalSelection;
import com.techsenger.jeditermfx.core.model.TerminalTextBuffer;
import com.techsenger.jeditermfx.core.model.hyperlinks.LinkInfo;
import com.techsenger.jeditermfx.core.util.CharUtils;
import com.techsenger.jeditermfx.core.util.TermSize;
import com.techsenger.jeditermfx.ui.settings.SettingsProvider;
import java.text.BreakIterator;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontSmoothingType;
import kotlin.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Paints terminal cells and overlays on the JavaFX canvas. */
final class TerminalCanvasRenderer {

    /** Focus and visibility of the caret when it is painted. */
    enum TerminalCursorState {
        SHOWING, HIDDEN, NO_FOCUS
    }

    private final TerminalPanel panel;
    private final Canvas canvas;
    private final GraphicsContext graphicsContext;
    private final SettingsProvider mySettingsProvider;
    private final StyleState myStyleState;
    private final Supplier<LinkInfo> hoveredHyperlink;
    private final BlinkingTextTracker myTextBlinkingTracker = new BlinkingTextTracker();

    private int mySpaceBetweenLines;
    private double myDescent;
    private @Nullable TextStyle myCachedSelectionColor;
    private @Nullable TextStyle myCachedFoundPatternColor;

    /**
     * Binds the renderer to the canvas and the panel's overridable font and color hooks.
     *
     * @param panel the owner of the view metrics and rendering hooks
     * @param canvas the surface to paint
     * @param settings the display settings
     * @param styleState the terminal's default and current styles
     * @param hoveredHyperlink supplies the hyperlink the pointer is over
     */
    TerminalCanvasRenderer(TerminalPanel panel, Canvas canvas, SettingsProvider settings,
                           StyleState styleState, Supplier<LinkInfo> hoveredHyperlink) {
        this.panel = panel;
        this.canvas = canvas;
        this.graphicsContext = canvas.getGraphicsContext2D();
        mySettingsProvider = settings;
        myStyleState = styleState;
        this.hoveredHyperlink = hoveredHyperlink;
    }

    /** Applies the configured smoothing to this canvas. */
    void configure() {
        if (mySettingsProvider.useAntialiasing()) {
            //Important! FontSmoothingType.LCD is very slow
            graphicsContext.setFontSmoothingType(FontSmoothingType.GRAY);
            graphicsContext.setImageSmoothing(true);
        } else {
            graphicsContext.setImageSmoothing(false);
        }
    }

    /**
     * Updates the font-dependent spacing used to draw cells.
     *
     * @param spaceBetweenLines the extra pixels between lines
     * @param descent the font descent in pixels
     */
    void setLineMetrics(int spaceBetweenLines, double descent) {
        mySpaceBetweenLines = spaceBetweenLines;
        myDescent = descent;
    }

    /** Advances the text blink state and requests a repaint if it changed. */
    void updateBlinkingState() {
        myTextBlinkingTracker.updateState(mySettingsProvider, panel);
    }

    /** Clears the canvas before painting a new frame. */
    void clearFrame() {
        resetColorCache();
        graphicsContext.setFill(panel.getBackground());
        graphicsContext.fillRect(0, 0, this.canvas.getWidth(), this.canvas.getHeight());
    }

    /**
     * Draws the visible terminal text, search hits and selection while the caller owns the buffer lock.
     *
     * @param textBuffer the locked text buffer
     * @param scrollOrigin the first visible line relative to the screen
     * @param size the dimensions of the terminal in cells
     * @param selection the current selection, if any
     * @param findResult the visible search highlights, if enabled
     * @param fillLineSpacing whether to paint the spaces between lines
     */
    void drawBuffer(TerminalTextBuffer textBuffer, int scrollOrigin, TermSize size,
                    @Nullable TerminalSelection selection, @Nullable FindResult findResult, boolean fillLineSpacing) {
        textBuffer.processHistoryAndScreenLines(scrollOrigin, size.getRows(),
                new StyledTextConsumer() {

                    final int columnCount = size.getColumns();

                    @Override
                    public void consume(int x, int y, @NotNull TextStyle style, @NotNull CharBuffer characters, int startRow) {
                        int row = y - startRow;
                        drawCharacters(x, row, style, characters, fillLineSpacing);
                        if (findResult != null) {
                            List<Pair<Integer, Integer>> ranges = findResult.getRanges(characters);
                            if (ranges != null && !ranges.isEmpty()) {
                                TextStyle foundPatternStyle = getFoundPattern(style);
                                for (Pair<Integer, Integer> range : ranges) {
                                    CharBuffer foundPatternChars = characters.subBuffer(range);
                                    drawCharacters(x + range.getFirst(), row, foundPatternStyle, foundPatternChars);
                                }
                            }
                        }
                        if (selection != null) {
                            Pair<Integer, Integer> interval = selection
                                    .intersect(x, row + scrollOrigin, characters.length());
                            if (interval != null) {
                                TextStyle selectionStyle = getSelectionStyle(style);
                                CharBuffer selectionChars = characters.subBuffer(interval.getFirst() - x, interval.getSecond());

                                drawCharacters(interval.getFirst(), row, selectionStyle, selectionChars);
                            }
                        }
                    }

                    @Override
                    public void consumeNul(int x, int y, int nulIndex, TextStyle style, CharBuffer characters, int startRow) {
                        int row = y - startRow;
                        if (selection != null) {
                            // compute intersection with all NUL areas, non-breaking
                            Pair<Integer, Integer> interval = selection
                                    .intersect(nulIndex, row + scrollOrigin, columnCount - nulIndex);
                            if (interval != null) {
                                TextStyle selectionStyle = getSelectionStyle(style);
                                drawCharacters(x, row, selectionStyle, characters);
                                return;
                            }
                        }
                        drawCharacters(x, row, style, characters);
                    }

                    @Override
                    public void consumeQueue(int x, int y, int nulIndex, int startRow) {
                        if (x < columnCount) {
                            consumeNul(x, y, nulIndex, TextStyle.EMPTY, new CharBuffer(CharUtils.EMPTY_CHAR, columnCount - x), startRow);
                        }
                    }
                });
    }

    /**
     * Paints the text being composed by an input method beside the caret.
     *
     * @param cursorX the caret column
     * @param cursorY the visible caret row
     * @param text the composition to display
     * @param font the normal terminal font
     */
    void drawComposition(int cursorX, int cursorY, String text, Font font) {
        double xCoord = (cursorX + 1) * panel.myCharSize.getWidth() + panel.getInsetX();
        double y = cursorY + 1;
        double yCoord = y * panel.myCharSize.getHeight() - 3;
        double len = text.length() * panel.myCharSize.getWidth();
        graphicsContext.setFill(panel.getBackground());
        graphicsContext.fillRect(xCoord, (y - 1) * panel.myCharSize.getHeight() - 3, len, panel.myCharSize.getHeight());
        graphicsContext.setFill(panel.getForeground());
        graphicsContext.setFont(font);
        graphicsContext.fillText(text, xCoord, yCoord);
        graphicsContext.save();
        graphicsContext.setLineWidth(1);
        graphicsContext.setLineCap(StrokeLineCap.ROUND);
        graphicsContext.setLineJoin(StrokeLineJoin.ROUND);
        graphicsContext.setMiterLimit(0);
        graphicsContext.setLineDashes(0, 2, 0, 2);
        graphicsContext.setLineDashOffset(0);
        graphicsContext.strokeLine(xCoord, yCoord, xCoord + len, yCoord);
        graphicsContext.restore();
    }

    /**
     * Paints the caret over a visible terminal cell.
     *
     * @param c the cell text under the caret
     * @param style the underlying cell style
     * @param x the caret column
     * @param y the visible caret row
     * @param state the caret's focus and blink state
     * @param shape supplies the configured caret shape
     */
    void drawCursor(String c, TextStyle style, int x, int y, TerminalCursorState state, Supplier<CursorShape> shape) {
        CharBuffer buf = new CharBuffer(c);
        double xCoord = x * panel.myCharSize.getWidth() + panel.getInsetX();
        double yCoord = y * panel.myCharSize.getHeight();
        double textLength = CharUtils.getTextLengthDoubleWidthAware(buf.getBuf(), buf.getStart(), buf.length(),
                mySettingsProvider.ambiguousCharsAreDoubleWidth());
        double height = Math.min(panel.myCharSize.getHeight(), canvas.getHeight() - yCoord);
        double width = Math.min(textLength * panel.myCharSize.getWidth(), canvas.getWidth() - xCoord);
        int lineStrokeSize = 2;
        var fgColor = getEffectiveForeground(style);
        TextStyle inversedStyle = getInversedStyle(style);
        var inverseBg = getEffectiveBackground(inversedStyle);
        switch (shape.get()) {
            case BLINK_BLOCK:
            case STEADY_BLOCK:
                if (state == TerminalCursorState.SHOWING) {
                    graphicsContext.setFill(inverseBg);
                    graphicsContext.fillRect(xCoord, yCoord, width, height);
                    drawCharacters(x, y, inversedStyle, buf);
                } else {
                    graphicsContext.setStroke(fgColor);
                    graphicsContext.setLineWidth(1.0);
                    graphicsContext.strokeRect(xCoord, yCoord, width, height);
                }
                break;
            case BLINK_UNDERLINE:
            case STEADY_UNDERLINE:
                graphicsContext.setFill(fgColor);
                graphicsContext.fillRect(xCoord, yCoord + height, width, lineStrokeSize);
                break;
            case BLINK_VERTICAL_BAR:
            case STEADY_VERTICAL_BAR:
                graphicsContext.setFill(fgColor);
                graphicsContext.fillRect(xCoord, yCoord, lineStrokeSize, height);
                break;
        }
    }

    /** Clears selection and search colors cached for one frame. */
    void resetColorCache() {
        myCachedSelectionColor = null;
        myCachedFoundPatternColor = null;
    }

    @NotNull
    TextStyle getSelectionStyle(@NotNull TextStyle style) {
        if (mySettingsProvider.useInverseSelectionColor()) {
            return getInversedStyle(style);
        }
        TextStyle.Builder builder = style.toBuilder();
        TextStyle selectionStyle = getSelectionColor();
        builder.setBackground(selectionStyle.getBackground());
        builder.setForeground(selectionStyle.getForeground());
        if (builder instanceof HyperlinkStyle.Builder) {
            return ((HyperlinkStyle.Builder) builder).build(true);
        }
        return builder.build();
    }

    private @NotNull TextStyle getSelectionColor() {
        TextStyle selectionColor = myCachedSelectionColor;
        if (selectionColor == null) {
            selectionColor = mySettingsProvider.getSelectionColor();
            myCachedSelectionColor = selectionColor;
        }
        return selectionColor;
    }

    private @NotNull TextStyle getFoundPatternColor() {
        TextStyle foundPatternColor = myCachedFoundPatternColor;
        if (foundPatternColor == null) {
            foundPatternColor = mySettingsProvider.getFoundPatternColor();
            myCachedFoundPatternColor = foundPatternColor;
        }
        return foundPatternColor;
    }

    @NotNull
    private TextStyle getFoundPattern(@NotNull TextStyle style) {
        TextStyle.Builder builder = style.toBuilder();
        TextStyle foundPattern = getFoundPatternColor();
        builder.setBackground(foundPattern.getBackground());
        builder.setForeground(foundPattern.getForeground());
        return builder.build();
    }

    private @NotNull javafx.scene.paint.Color getEffectiveForeground(@NotNull TextStyle style) {
        Color color = style.hasOption(Option.INVERSE) ? getBackground(style) : getForeground(style);
        return FxTransformers.toFxColor(color);
    }

    private @NotNull javafx.scene.paint.Color getEffectiveBackground(@NotNull TextStyle style) {
        Color color = style.hasOption(Option.INVERSE) ? getForeground(style) : getBackground(style);
        return FxTransformers.toFxColor(color);
    }

    private @NotNull Color getForeground(@NotNull TextStyle style) {
        TerminalColor foreground = style.getForeground();
        return foreground != null ? toForeground(foreground) : panel.getWindowForeground();
    }

    private @NotNull Color getBackground(@NotNull TextStyle style) {
        TerminalColor background = style.getBackground();
        return background != null ? toBackground(background) : panel.getWindowBackground();
    }

    /** @return the configured default foreground resolved through the palette */
    @NotNull Color getDefaultForeground() {
        return toForeground(mySettingsProvider.getDefaultForeground());
    }

    /** @return the configured default background resolved through the palette */
    @NotNull Color getDefaultBackground() {
        return toBackground(mySettingsProvider.getDefaultBackground());
    }

    /**
     * Resolves the palette entry or a direct RGB foreground.
     *
     * @param color the terminal foreground color
     * @return the concrete color
     */
    private @NotNull Color toForeground(@NotNull TerminalColor color) {
        if (color.isIndexed()) {
            return mySettingsProvider.getTerminalColorPalette().getForeground(color);
        }
        return color.toColor();
    }

    /**
     * Resolves the palette entry or a direct RGB background.
     *
     * @param color the terminal background color
     * @return the concrete color
     */
    private @NotNull Color toBackground(@NotNull TerminalColor color) {
        if (color.isIndexed()) {
            return mySettingsProvider.getTerminalColorPalette().getBackground(color);
        }
        return color.toColor();
    }

    @NotNull
    private TextStyle getInversedStyle(@NotNull TextStyle style) {
        TextStyle.Builder builder = new TextStyle.Builder(style);
        builder.setOption(Option.INVERSE, !style.hasOption(Option.INVERSE));
        if (style.getForeground() == null) {
            builder.setForeground(myStyleState.getDefaultForeground());
        }
        if (style.getBackground() == null) {
            builder.setBackground(myStyleState.getDefaultBackground());
        }
        return builder.build();
    }

    private void drawCharacters(int x, int y, TextStyle style, CharBuffer buf) {
        drawCharacters(x, y, style, buf, true);
    }

    private void drawCharacters(int x, int y, TextStyle style, CharBuffer buf, boolean includeSpaceBetweenLines) {
        if (myTextBlinkingTracker.shouldBlinkNow(style)) {
            style = getInversedStyle(style);
        }
        double xCoord = x * panel.myCharSize.getWidth() + panel.getInsetX();
        double yCoord = y * panel.myCharSize.getHeight() + (includeSpaceBetweenLines ? 0 : mySpaceBetweenLines / 2);
        if (xCoord < 0 || xCoord > this.canvas.getWidth() || yCoord < 0 || yCoord > this.canvas.getHeight()) {
            return;
        }
        int textLength = CharUtils.getTextLengthDoubleWidthAware(buf.getBuf(), buf.getStart(), buf.length(),
                mySettingsProvider.ambiguousCharsAreDoubleWidth());
        double height = Math.min(panel.myCharSize.getHeight() - (includeSpaceBetweenLines ? 0 : mySpaceBetweenLines),
                this.canvas.getHeight() - yCoord);
        double width = Math.min(textLength * panel.myCharSize.getWidth(), this.canvas.getWidth() - xCoord);
        boolean shouldUnderline = style.hasOption(Option.UNDERLINED);
        if (style instanceof HyperlinkStyle) {
            HyperlinkStyle hyperlinkStyle = (HyperlinkStyle) style;
            switch (mySettingsProvider.getHyperlinkHighlightingMode()) {
                case ALWAYS_WITH_ORIGINAL_COLOR:
                    style = provideOriginalStyle(hyperlinkStyle);
                    shouldUnderline = true;
                    break;
                case ALWAYS_WITH_CUSTOM_COLOR:
                    style = hyperlinkStyle.getCustomStyle();
                    shouldUnderline = true;
                    break;
                case NEVER_WITH_ORIGINAL_COLOR:
                    style = provideOriginalStyle(hyperlinkStyle);
                    shouldUnderline = style.hasOption(Option.UNDERLINED);
                    break;
                case NEVER_WITH_CUSTOM_COLOR:
                    style = hyperlinkStyle.getCustomStyle();
                    shouldUnderline = hyperlinkStyle.getPrevTextStyle().hasOption(Option.UNDERLINED);
                    break;
                case HOVER_WITH_ORIGINAL_COLOR:
                    style = provideOriginalStyle(hyperlinkStyle);
                    shouldUnderline = (isHoveredHyperlink(hyperlinkStyle)) ? true : false;
                    break;
                case HOVER_WITH_CUSTOM_COLOR:
                    style = hyperlinkStyle.getCustomStyle();
                    shouldUnderline = (isHoveredHyperlink(hyperlinkStyle)) ? true : false;
                    break;
                case HOVER_WITH_BOTH_COLORS:
                    if (isHoveredHyperlink(hyperlinkStyle)) {
                        style = hyperlinkStyle.getCustomStyle();
                        shouldUnderline = true;
                    } else {
                        style = provideOriginalStyle(hyperlinkStyle);
                        shouldUnderline = false;
                    }
                    break;
                default:
                    throw new AssertionError();
            }
        }
        javafx.scene.paint.Color backgroundColor = getEffectiveBackground(style);
        graphicsContext.setFill(backgroundColor);
        graphicsContext.fillRect(xCoord, yCoord, width, height);
        if (buf.isNul()) {
            return; // nothing more to do
        }
        var color = getStyleForeground(style);
        graphicsContext.setFill(color);
        graphicsContext.setStroke(color);
        drawChars(x, y, buf, style);
        if (shouldUnderline) {
            double baseLine = (y + 1) * panel.myCharSize.getHeight() - mySpaceBetweenLines / 2 - myDescent;
            double lineY = baseLine + 3;
            graphicsContext.setLineWidth(1.0);
            graphicsContext.strokeLine(xCoord, lineY, (x + textLength) * panel.myCharSize.getWidth() + panel.getInsetX(), lineY);
        }
    }

    /**
     * When selection original style = null.
     * @param link
     * @return
     */
    private @NotNull TextStyle provideOriginalStyle(@NotNull HyperlinkStyle link) {
        if (link.getOriginalStyle() != null) {
            return link.getOriginalStyle();
        } else {
            return link;
        }
    }

    private boolean isHoveredHyperlink(@NotNull HyperlinkStyle link) {
        return hoveredHyperlink.get() == link.getLinkInfo();
    }

    /**
     * Draw every char in separate terminal cell to guaranty equal width for different lines.
     * Nevertheless, to improve kerning we draw word characters as one block for monospaced fonts.
     */
    private void drawChars(int x, int y, @NotNull CharBuffer buf, @NotNull TextStyle style) {
        // workaround to fix Swing bad rendering of bold special chars on Linux
        // TODO required for italic?
        CharBuffer renderingBuffer;
        if (mySettingsProvider.DECCompatibilityMode() && style.hasOption(TextStyle.Option.BOLD)) {
            renderingBuffer = CharUtils.heavyDecCompatibleBuffer(buf);
        } else {
            renderingBuffer = buf;
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance();
        char[] text = renderingBuffer.clone().getBuf();
        iterator.setText(new String(text));
        int endOffset;
        int startOffset = 0;
        while ((endOffset = iterator.next()) != BreakIterator.DONE) {
            endOffset = extendEndOffset(text, iterator, startOffset, endOffset);
            int effectiveEndOffset = shiftDwcToEnd(text, startOffset, endOffset);
            if (effectiveEndOffset == startOffset) {
                startOffset = endOffset;
                continue; // nothing to draw
            }
            Font font = panel.getFontToDisplay(text, startOffset, effectiveEndOffset, style);
            graphicsContext.setFont(font);
            var str = new String(text, startOffset, effectiveEndOffset - startOffset);
            //var fontMetrics = FxFontMetrics.create(font, str);
            //double descent = fontMetrics.getDescent();
            double descent = myDescent;
            double baseLine = (y + 1) * panel.myCharSize.getHeight() - mySpaceBetweenLines / 2 - descent;
            double charWidth = panel.myCharSize.getWidth();
            double xCoord = (x + startOffset) * charWidth + panel.getInsetX();
            double yCoord = y * panel.myCharSize.getHeight() + mySpaceBetweenLines / 2;
            graphicsContext.save();
            graphicsContext.beginPath();
            //Important! JavaFX clip bug. It is necessary to use integers for setting clip shape otherwise clip will be slow
            //see https://bugs.openjdk.org/browse/JDK-8335184
            graphicsContext.rect(
                    Math.round(xCoord),
                    Math.round(yCoord),
                    Math.round(this.canvas.getWidth() - xCoord),
                    Math.round(this.canvas.getHeight() - yCoord));
            graphicsContext.closePath();
            graphicsContext.clip();
            int emptyCells = endOffset - startOffset;
            if (emptyCells >= 2) {
                //int drawnWidth = gfx.getFontMetrics(font).charsWidth(text, startOffset, effectiveEndOffset - startOffset);
                //double drawnWidth = fontMetrics.getWidth();
                double drawnWidth = panel.myCharSize.getWidth();
                double emptySpace = Math.max(0, emptyCells * charWidth - drawnWidth);
                // paint a Unicode symbol closer to the center
                xCoord += emptySpace / 2;
            }
            xCoord = Math.round(xCoord);
            baseLine = Math.round(baseLine);
            //logger.debug("Drawing {} at {}:{}", str, xCoord, baseLine);
            graphicsContext.fillText(str, xCoord, baseLine);
            graphicsContext.restore();
            startOffset = endOffset;
        }

    }

    private static int shiftDwcToEnd(char[] text, int startOffset, int endOffset) {
        int ind = startOffset;
        for (int i = startOffset; i < endOffset; i++) {
            if (text[i] != CharUtils.DWC) {
                text[ind++] = text[i];
            }
        }
        Arrays.fill(text, ind, endOffset, CharUtils.DWC);
        return ind;
    }

    private static int extendEndOffset(char[] text, @NotNull BreakIterator iterator, int startOffset, int endOffset) {
        while (shouldExtend(text, startOffset, endOffset)) {
            int newEndOffset = iterator.next();
            if (newEndOffset == BreakIterator.DONE) {
                break;
            }
            if (newEndOffset - endOffset == 1 && !isUnicodePart(text, endOffset)) {
                iterator.previous(); // do not eat a plain char following Unicode symbol
                break;
            }
            startOffset = endOffset;
            endOffset = newEndOffset;
        }
        return endOffset;
    }

    private static boolean shouldExtend(char[] text, int startOffset, int endOffset) {
        if (endOffset - startOffset > 1) {
            return true;
        }
        if (isFormatChar(text, startOffset, endOffset)) {
            return true;
        }
        return endOffset < text.length && text[endOffset] == CharUtils.DWC;
    }

    private static boolean isUnicodePart(char[] text, int ind) {
        if (isFormatChar(text, ind, ind + 1)) {
            return true;
        }
        if (text[ind] == CharUtils.DWC) {
            return true;
        }
        return Character.UnicodeBlock.of(text[ind]) == Character.UnicodeBlock.MISCELLANEOUS_SYMBOLS_AND_ARROWS;
    }

    private static boolean isFormatChar(char[] text, int start, int end) {
        if (end - start == 1) {
            int charCode = text[start];
            // From CMap#getFormatCharGlyph
            if (charCode >= 0x200c) {
                //noinspection RedundantIfStatement
                if ((charCode <= 0x200f) ||
                        (charCode >= 0x2028 && charCode <= 0x202e) ||
                        (charCode >= 0x206a && charCode <= 0x206f)) {
                    return true;
                }
            }
        }
        return false;
    }

    private @NotNull javafx.scene.paint.Color getStyleForeground(@NotNull TextStyle style) {
        javafx.scene.paint.Color foreground = getEffectiveForeground(style);
        if (style.hasOption(Option.DIM)) {
            javafx.scene.paint.Color background = getEffectiveBackground(style);
            foreground = new javafx.scene.paint.Color((foreground.getRed() + background.getRed()) / 2,
                    (foreground.getGreen() + background.getGreen()) / 2,
                    (foreground.getBlue() + background.getBlue()) / 2,
                    foreground.getOpacity());
        }
        return foreground;
    }

    /** Applies the existing canvas margin fill after the terminal overlays. */
    void drawMargins() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        //TODO
        graphicsContext.setFill(panel.getBackground());
        graphicsContext.fillRect(0, height, this.canvas.getWidth(), this.canvas.getHeight() - height);
        graphicsContext.fillRect(width, 0, this.canvas.getWidth() - width, this.canvas.getHeight());
    }

}
