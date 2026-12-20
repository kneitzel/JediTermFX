# Search output while the terminal is busy

[Handle text composition, clipboard and links](../input/README.md) · [Handbook](../README.md) · [Validate the demo and the dependency boundary](../demo/README.md)

## Procedure
<!-- doc: id=search.use kind=task audience=user,developer -->
<!-- relates: FIND-01 FIND-02 FIND-03 FIND-04 -->

With the default widget, press Command+F on macOS or Control+F elsewhere. Enter a repeated word. Press Enter to advance and Escape to dismiss. Try changing the query while the terminal receives output. Treat highlights as positions in a particular revision of the buffer.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| FIND-01 | Find a repeated word, press Enter, then Escape. | Selection moves to the second hit. Dismissal removes the field and the result. |
| FIND-02 | Change a query before an earlier completion is applied. | The old result is suppressed. Only the newer match and marker appear. |
| FIND-03 | Change scrollback during a search and then resize after refresh. | Search retries. Navigation ignores stale coordinates after the resize. |
| FIND-04 | Hold the buffer lock during a repaint and then release it. | The old frame stays visible and a later frame reflects the new cells. |

## Implementation
<!-- doc: id=search.design kind=implementation audience=developer -->
<!-- relates: FIND-01 FIND-02 FIND-03 FIND-04 -->

[TerminalSearchUtil 31-94](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalSearchUtil.java#L31-L94) works from a snapshot. [JediTermFxWidget 391-463](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L391-L463) tracks the pending search and retries if the live revision differs. [TerminalPanel 437-460](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalPanel.java#L437-L460) guards navigation. Rendering has its own contention path. The panel tries the buffer lock before clearing the frame, then delegates cells to [TerminalCanvasRenderer 116-145](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalCanvasRenderer.java#L116-L145).

## Operations
<!-- doc: id=search.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: FIND-01 FIND-02 FIND-03 FIND-04 -->

If results briefly vanish, let the terminal settle, repeat the query and compare match text against the current screen. On a continuous output stream, isolate a finite recording before checking positions. A frame surviving one busy repaint is expected. Failure to repaint after the writer releases the lock deserves a separate report.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| FIND-01 | [JediTermFxWidget 340-390](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L340-L390) | [JediTermFxWidgetTest 103-136](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L103-L136) · Complete |
| FIND-02 | [JediTermFxWidget 391-445](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L391-L445) | [JediTermFxWidgetTest 147-197](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L147-L197) · Complete |
| FIND-03 | [JediTermFxWidget 447-463](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L447-L463) | [JediTermFxWidgetTest 216-277](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L216-L277) · Complete |
| FIND-04 | [TerminalPanel 667-700](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalPanel.java#L667-L700) | [JediTermFxWidgetTest 732-783](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L732-L783) · Complete |

[Return to the handbook](../README.md)
