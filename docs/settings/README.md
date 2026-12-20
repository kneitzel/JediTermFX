# Adapt the default keyboard and display policy

[Validate the demo and the dependency boundary](../demo/README.md) · [Handbook](../README.md)

## Procedure
<!-- doc: id=settings.use kind=task audience=user,developer -->
<!-- relates: PREF-01 PREF-02 PREF-03 PREF-04 -->

Start with the unmodified provider and record any host overrides. With the default key presentations these shortcuts are available when the widget handles the action.

| Task | macOS | Other platforms |
| --- | --- | --- |
| Copy or paste | Command+C or Command+V | Ctrl+Shift+C or Ctrl+Shift+V |
| Search output | Command+F | Ctrl+F |
| Clear the buffer | Command+K | Ctrl+L |
| Scroll a page | Shift+Page Up or Shift+Page Down | Shift+Page Up or Shift+Page Down |

Use a disposable session for clear-buffer tests. Keep copy distinct from the ordinary Control+C interrupt in the terminal. The selected font and the output styling are separate choices.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| PREF-01 | Parse a combined RGB foreground, background and bold style. | The first cell carries the specified green shades and bold flag. |
| PREF-02 | Parse indexed colors 46 and 196 together with bold. | The first cell has green foreground, red background and bold style. |
| PREF-03 | Turn prediction off, enter a character, update the terminal and resize. | The prediction fixture records no actions. |
| PREF-04 | Compare the low and high latency fixtures with a 100 ms threshold. | The low latency sample produces no prediction and the delayed echo sample enables a prediction. |

## Implementation
<!-- doc: id=settings.design kind=implementation audience=developer -->
<!-- relates: PREF-01 PREF-02 PREF-03 PREF-04 -->

[DefaultSettingsProvider 33-101](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/settings/DefaultSettingsProvider.java#L33-L101) supplies the action definitions. The provider requests Consolas on Windows, Menlo on macOS and Monospaced elsewhere at size 14. The actual resolved font may differ. The default scrollback limit from [LinesBuffer 21-24](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/LinesBuffer.java#L21-L24) is 5,000 lines. The provider enables mouse reporting and does not request X11-style copy-on-select by default.

[JediEmulator 892-1035](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/JediEmulator.java#L892-L1035) interprets style attributes before [TerminalCanvasRenderer](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalCanvasRenderer.java) paints. [TerminalTypeAheadSettings 9-10](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/TerminalTypeAheadSettings.java#L9-L10) sets a 100 ms prediction threshold and enables prediction by default. [TerminalTypeAheadManager 395-428](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManager.java#L395-L428) reevaluates when prediction can operate. Temporary predictions do not establish remote execution.

## Operations
<!-- doc: id=settings.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: PREF-01 PREF-02 PREF-03 PREF-04 -->

Compare a simple color sample against the cell's stored style before changing the palette. For unexpected local echo first disable prediction in the host settings and repeat with the same connector. If a shortcut never reaches the widget, inspect parent accelerators and the action presentation. Check actual font availability when wide glyphs overlap.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| PREF-01 | [JediEmulator 892-1035](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/JediEmulator.java#L892-L1035) | [StyledTextTest 44-49](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/StyledTextTest.java#L44-L49) · Complete |
| PREF-02 | [JediEmulator 892-1035](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/JediEmulator.java#L892-L1035) | [StyledTextTest 67-73](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/StyledTextTest.java#L67-L73) · Complete |
| PREF-03 | [TerminalTypeAheadManager 93-142](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManager.java#L93-L142) | [TerminalTypeAheadManagerTest 51-63](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManagerTest.java#L51-L63) · Complete |
| PREF-04 | [TerminalTypeAheadManager 395-428](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManager.java#L395-L428) | [TerminalTypeAheadManagerTest 66-98](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManagerTest.java#L66-L98) · Complete |

[Return to the handbook](../README.md)
