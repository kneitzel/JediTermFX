package com.techsenger.jeditermfx.ui;

import com.techsenger.jeditermfx.core.util.Platform;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.scene.input.ClipboardContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Copies terminal text through JavaFX and uses AWT for the optional primary selection.
 * Access to the standard clipboard takes place on the JavaFX application thread.
 */
public class DefaultTerminalCopyPasteHandler implements TerminalCopyPasteHandler, ClipboardOwner {

    /** Reports clipboard access failures. */
    private static final Logger logger = LoggerFactory.getLogger(DefaultTerminalCopyPasteHandler.class);

    /** Writes JavaFX clipboard content to the standard clipboard. */
    private final Consumer<ClipboardContent> writeSystemContent;

    /** Reads plain text from the standard clipboard. */
    private final Supplier<@Nullable String> readSystemText;

    /** Supplies the platform's primary selection when available. */
    private final Supplier<@Nullable Clipboard> primarySelection;

    /** Creates a handler that connects to the desktop clipboards on demand. */
    public DefaultTerminalCopyPasteHandler() {
        this(content -> javafx.scene.input.Clipboard.getSystemClipboard().setContent(content),
                () -> javafx.scene.input.Clipboard.getSystemClipboard().getString(),
                DefaultTerminalCopyPasteHandler::getSystemSelectionClipboard);
    }

    /**
     * Creates a handler with the supplied clipboard operations.
     *
     * @param writeSystemContent the standard clipboard writer
     * @param readSystemText the standard clipboard text reader
     * @param primarySelection the primary selection provider
     */
    DefaultTerminalCopyPasteHandler(Consumer<ClipboardContent> writeSystemContent,
                                    Supplier<@Nullable String> readSystemText,
                                    Supplier<@Nullable Clipboard> primarySelection) {
        this.writeSystemContent = writeSystemContent;
        this.readSystemText = readSystemText;
        this.primarySelection = primarySelection;
    }

    /** {@inheritDoc} */
    @Override
    public void setContents(@NotNull String text, boolean useSystemSelectionClipboardIfAvailable) {
        if (useSystemSelectionClipboardIfAvailable) {
            Clipboard systemSelectionClipboard = primarySelection.get();
            if (systemSelectionClipboard != null) {
                setClipboardContents(new StringSelection(text), systemSelectionClipboard);
                return;
            }
        }
        setSystemClipboardContents(text);
    }

    /** {@inheritDoc} */
    @Nullable
    @Override
    public String getContents(boolean useSystemSelectionClipboardIfAvailable) {
        if (useSystemSelectionClipboardIfAvailable) {
            Clipboard systemSelectionClipboard = primarySelection.get();
            if (systemSelectionClipboard != null) {
                return getClipboardContents(systemSelectionClipboard);
            }
        }
        return getSystemClipboardContents();
    }

    /**
     * Writes plain text to the standard clipboard on the JavaFX application thread.
     *
     * @param text the selected terminal text
     */
    protected void setSystemClipboardContents(@NotNull String text) {
        var content = new ClipboardContent();
        content.putString(text);
        try {
            writeSystemContent.accept(content);
        } catch (IllegalStateException e) {
            logException("Cannot set system clipboard contents", e);
        }
    }

    /** @return the standard clipboard's plain text, if available */
    @Nullable
    private String getSystemClipboardContents() {
        try {
            return readSystemText.get();
        } catch (IllegalStateException e) {
            logException("Cannot get system clipboard contents", e);
            return null;
        }
    }

    /**
     * Writes text to the AWT primary selection.
     *
     * @param contents the text to publish
     * @param clipboard the available primary selection
     */
    private void setClipboardContents(@NotNull Transferable contents, @NotNull Clipboard clipboard) {
        try {
            clipboard.setContents(contents, this);
        } catch (IllegalStateException e) {
            logException("Cannot set system selection contents", e);
        }
    }

    /**
     * Reads plain text from the AWT primary selection.
     *
     * @param clipboard the available primary selection
     * @return the selected text, if available
     */
    @Nullable
    private String getClipboardContents(@NotNull Clipboard clipboard) {
        try {
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                return (String) clipboard.getData(DataFlavor.stringFlavor);
            }
        } catch (Exception e) {
            logException("Cannot get system selection contents", e);
        }
        return null;
    }

    /** @return the native primary selection, or null when the toolkit cannot provide it */
    @Nullable
    private static Clipboard getSystemSelectionClipboard() {
        try {
            return Toolkit.getDefaultToolkit().getSystemSelection();
        } catch (HeadlessException | IllegalStateException e) {
            logException("Cannot get system selection clipboard", e);
            return null;
        }
    }

    /**
     * Logs an unavailable clipboard or a failed operation.
     *
     * @param message the operation that failed
     * @param e the associated failure
     */
    private static void logException(@NotNull String message, @NotNull Exception e) {
        if (Platform.isWindows() && e instanceof IllegalStateException) {
            logger.debug(message, e);
        } else {
            logger.warn(message, e);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void lostOwnership(Clipboard clipboard, Transferable contents) {
    }
}
