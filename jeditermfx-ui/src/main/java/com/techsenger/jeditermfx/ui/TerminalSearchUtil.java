package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.StyledTextConsumer;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.model.CharBuffer;
import com.techsenger.jeditermfx.core.model.SubCharBuffer;
import com.techsenger.jeditermfx.core.model.TerminalTextBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Searches a stable copy of the visible screen and its scrollback. */
final class TerminalSearchUtil {

    /** Prevents construction of this utility. */
    private TerminalSearchUtil() {
    }

    /**
     * Captures styled runs under the model lock and matches their text after releasing it.
     *
     * @param textBuffer the buffer to search
     * @param pattern the literal query
     * @param ignoreCase whether to match without regard to case
     * @return the matches, or null for an empty query
     * @throws CancellationException if matching is interrupted
     */
    static @Nullable FindResult searchInTerminalTextBuffer(@NotNull TerminalTextBuffer textBuffer,
                                                           @NotNull String pattern, boolean ignoreCase) {
        if (pattern.isEmpty()) {
            return null;
        }
        var copies = new IdentityHashMap<CharBuffer, CharBuffer>();
        var runs = snapshot(textBuffer, copies);
        var finder = new SubstringFinder(pattern, ignoreCase);
        for (var run : runs) {
            checkCancelled();
            int end = run.offset() + run.length();
            for (int i = run.offset(); i < end; i++) {
                if ((i & 255) == 0) {
                    checkCancelled();
                }
                finder.nextChar(run.column(), run.row(), run.text(), i);
            }
        }
        checkCancelled();
        var result = finder.getResult();
        result.useOriginalBuffersForHighlights(copies);
        return result;
    }

    /**
     * Collects styled runs in their original traversal order.
     *
     * @param textBuffer the terminal model
     * @param copies receives the mapping from live buffers to copied text
     * @return the ordered snapshot runs
     */
    private static List<SearchRun> snapshot(TerminalTextBuffer textBuffer, Map<CharBuffer, CharBuffer> copies) {
        var runs = new ArrayList<SearchRun>();
        checkCancelled();
        textBuffer.lock();
        try {
            textBuffer.processHistoryAndScreenLines(-textBuffer.getHistoryLinesCount(), -1, new StyledTextConsumer() {
                /** {@inheritDoc} */
                @Override
                public void consume(int x, int y, @NotNull TextStyle style, @NotNull CharBuffer characters, int startRow) {
                    checkCancelled();
                    int length = characters.length();
                    int offset = 0;
                    if (characters instanceof SubCharBuffer subBuffer) {
                        characters = subBuffer.getParent();
                        offset = subBuffer.getOffset();
                    }
                    var text = copies.computeIfAbsent(characters, CharBuffer::clone);
                    runs.add(new SearchRun(x, y - startRow, text, offset, length));
                }

                /** {@inheritDoc} */
                @Override
                public void consumeNul(int x, int y, int nulIndex, @NotNull TextStyle style,
                                       @NotNull CharBuffer characters, int startRow) {
                    checkCancelled();
                }

                /** {@inheritDoc} */
                @Override
                public void consumeQueue(int x, int y, int nulIndex, int startRow) {
                    checkCancelled();
                }
            });
        } finally {
            textBuffer.unlock();
        }
        return runs;
    }

    /** Stops work promptly when a newer query cancels the thread's current search. */
    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    /**
     * A portion of copied terminal text and its location in the scrollback.
     *
     * @param column the column passed to the finder
     * @param row the row relative to the beginning of the scrollback
     * @param text the copied text buffer containing the run
     * @param offset the start of the run within the copied buffer
     * @param length the number of characters in the run
     */
    private record SearchRun(int column, int row, CharBuffer text, int offset, int length) {
    }
}
