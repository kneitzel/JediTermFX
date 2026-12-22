# Handle text composition, clipboard and links

[Inspect screen, history and resize](../screen/README.md) · [Handbook](../README.md) · [Search output while the terminal is busy](../search/README.md)

## Procedure
<!-- doc: id=input.use kind=task audience=user,developer -->
<!-- relates: INPUT-01 INPUT-02 INPUT-03 INPUT-04 -->

Focus the terminal and type a composed character, then a plain letter. Check the connector receives the committed text once. To distinguish selection from copy, set the standard clipboard first, then select different text. On systems with a primary selection the two values can differ.

Install a hyperlink filter only for targets the host wants to support. Inspect both the displayed label and the actual destination before opening a link. The [highlight policy](../../README.md#hyperlinks) controls presentation and interaction.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| INPUT-01 | Compose draft text, commit 漢 and type y. | The recording connector receives the committed character followed by y, without the intermediate key. |
| INPUT-02 | Copy different standard and primary values, then remove the available primary selection implementation. | The two stores stay separate while available. The unavailable primary falls back to the standard clipboard. |
| INPUT-03 | Close an explicit OSC link and append plain text. | Only the label retains link styling for both tested terminators. |
| INPUT-04 | Paste multiline content in bracketed paste mode. | The write encloses the converted text between the opening and closing paste markers. |

## Implementation
<!-- doc: id=input.design kind=implementation audience=developer -->
<!-- relates: INPUT-01 INPUT-02 INPUT-03 INPUT-04 -->

[TerminalInputHandler 604-618](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalInputHandler.java#L604-L618) and [TerminalInputHandler 658-690](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalInputHandler.java#L658-L690) separate typed text and input-method events. [DefaultTerminalCopyPasteHandler 61-110](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/DefaultTerminalCopyPasteHandler.java#L61-L110) selects JavaFX or an available primary selection. Paste normalizes line endings and adds delimiters when bracketed paste is active. [JediTerminal 1029-1046](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/JediTerminal.java#L1029-L1046) handles explicit link boundaries. [TextProcessing 41-74](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/hyperlinks/TextProcessing.java#L41-L74) handles filter matches in text.

## Operations
<!-- doc: id=input.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: INPUT-01 INPUT-02 INPUT-03 INPUT-04 -->

Test with a local recorder, a known clipboard string and a harmless link label. Compare the receiver's bytes before assuming a font problem. For paste issues, check platform line endings and bracketed paste mode. Desktop clipboard ownership and the operating system input method require a host-specific run.

On a reserved Windows desktop use `python scripts/check-paste.py --disposable-desktop`
from the reactor root. Add `--offline` for cached builds. This replaces the
clipboard. The widget reads LF and CRLF through the Windows clipboard with
bracketed mode off and on. A recording connector rejects extra writes and
unexpected bytes. Save the fresh Surefire result and clear the test clipboard.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| INPUT-01 | [TerminalInputHandler 658-690](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalInputHandler.java#L658-L690) | [JediTermFxWidgetTest 436-459](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L436-L459) · Complete |
| INPUT-02 | [DefaultTerminalCopyPasteHandler 61-88](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/DefaultTerminalCopyPasteHandler.java#L61-L88) | [DefaultTerminalCopyPasteHandlerTest 26-45](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/DefaultTerminalCopyPasteHandlerTest.java#L26-L45) · Complete |
| INPUT-03 | [JediTerminal 1029-1046](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/JediTerminal.java#L1029-L1046) | [TextProcessingTest 85-102](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/model/hyperlinks/TextProcessingTest.java#L85-L102) · Complete |
| INPUT-04 | [TerminalInputHandler 387-406](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalInputHandler.java#L387-L406) | **Partial** · [exactPasteBytes](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java) (44642eb, macOS ARM64, OpenJDK 25.0.5.1) · LF and CRLF each yielded 61 0d 62, enclosed only in enabled mode by ESC [ 200 ~ and ESC [ 201 ~. No extra write. Repeat on an isolated Windows desktop with -Djediterm.disposableClipboard=true to check Java clipboard normalization and all bytes. |

[Return to the handbook](../README.md)
