# Inspect screen, history and resize

[Diagnose terminal replies and key modes](../emulation/README.md) · [Handbook](../README.md) · [Handle text composition, clipboard and links](../input/README.md)

## Procedure
<!-- doc: id=screen.use kind=task audience=user,developer -->
<!-- relates: GRID-01 GRID-02 GRID-03 GRID-04 -->

Start with a short prompt and two lines of text. Open a full-screen application that requests the alternate screen. Exit it and look for the original prompt. To inspect history, scroll beyond the first visible line and select across the boundary between history and current output.

When embedding, resize the parent pane and compare the final character grid reported by the connector. Never pass pixel dimensions as column and row counts.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| GRID-01 | Enter the alternate screen, write different text and leave it. | Entry presents an empty screen and exit restores the original two lines. |
| GRID-02 | Type in the alternate buffer with prediction enabled. | The manager draws no speculative character. |
| GRID-03 | Show the widget and shrink its parent. | The recording connector receives the initial grid and a smaller measured grid. |
| GRID-04 | Select across two history lines and two screen lines. | The returned text spans all four lines in order. |

## Implementation
<!-- doc: id=screen.design kind=implementation audience=developer -->
<!-- relates: GRID-01 GRID-02 GRID-03 GRID-04 -->

[TerminalTextBuffer 388-408](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/TerminalTextBuffer.java#L388-L408) saves both buffer references on entry and restores them on exit. [TerminalTypeAheadManager 93-100](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManager.java#L93-L100) resets prediction state on the alternate screen. [TerminalPanel 560-576](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalPanel.java#L560-L576) calculates dimensions from the component. [TerminalStarter 124-151](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/TerminalStarter.java#L124-L151) updates the terminal and coalesces pending connector notifications, currently with a shorter delay in the alternate buffer (100 ms versus 500 ms).

## Operations
<!-- doc: id=screen.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: GRID-01 GRID-02 GRID-03 GRID-04 -->

Wait for a settled notification before comparing the PTY and the panel. Check the stage has measurable size and the host forwards the latest resize. If history appears lost, determine whether the alternate screen is still active. Capture the grid dimensions and resize sequence before investigating reflow.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| GRID-01 | [TerminalTextBuffer 388-408](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/TerminalTextBuffer.java#L388-L408) | [TerminalTextBufferTest 62-85](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/TerminalTextBufferTest.java#L62-L85) · Complete |
| GRID-02 | [TerminalTypeAheadManager 93-100](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManager.java#L93-L100) | [TerminalTypeAheadManagerTest 38-46](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/typeahead/TerminalTypeAheadManagerTest.java#L38-L46) · Complete |
| GRID-03 | [TerminalStarter 124-151](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/TerminalStarter.java#L124-L151) | [JediTermFxWidgetTest 571-594](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L571-L594) · Complete |
| GRID-04 | [SelectionUtil](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/SelectionUtil.java) | [SelectionTest 95-116](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/SelectionTest.java#L95-L116) · Complete |

[Return to the handbook](../README.md)
