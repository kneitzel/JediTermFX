package com.techsenger.jeditermfx.ui;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.input.ClipboardContent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Checks clipboard routing without replacing the desktop clipboard contents. */
class DefaultTerminalCopyPasteHandlerTest {

    /** Creates the isolated clipboard test fixture. */
    DefaultTerminalCopyPasteHandlerTest() {
    }

    /**
     * Standard copy and paste use JavaFX text content. The primary selection stays independent
     * when available and falls back to the standard clipboard when absent.
     *
     * @throws Exception if the simulated primary clipboard cannot supply text
     */
    @Test
    void keepsPrimarySelectionSeparateAndFallsBackToJavaFxClipboard() throws Exception {
        var standard = new AtomicReference<>(new ClipboardContent());
        var primary = new Clipboard("terminal primary selection");
        var selection = new AtomicReference<>(primary);
        var handler = new DefaultTerminalCopyPasteHandler(
                standard::set, () -> standard.get().getString(), selection::get);

        handler.setContents("standard text", false);
        assertEquals("standard text", standard.get().getString());
        assertNull(handler.getContents(true), "An available but empty primary selection stays empty");

        handler.setContents("selected text", true);
        assertEquals("selected text", primary.getData(DataFlavor.stringFlavor));
        assertEquals("selected text", handler.getContents(true));
        assertEquals("standard text", handler.getContents(false));

        selection.set(null);
        assertEquals("standard text", handler.getContents(true));
        handler.setContents("fallback text", true);
        assertEquals("fallback text", standard.get().getString());
        assertEquals("fallback text", handler.getContents(false));
        assertEquals("selected text", primary.getData(DataFlavor.stringFlavor));
    }
}
