# Embed a widget and close it safely

[Handbook](../README.md) · [Diagnose terminal replies and key modes](../emulation/README.md)

## Procedure
<!-- doc: id=embedding.use kind=task audience=user,developer -->
<!-- relates: HOST-01 HOST-02 -->

Create a fresh widget for each live terminal on the FX Application Thread. Supply an already prepared connector. The following excerpt assumes that the host provides `connector`, a `TtyConnector`, and a JavaFX `stage`.

```java
var widget = new JediTermFxWidget(80, 24, new DefaultSettingsProvider());
widget.setTtyConnector(connector);
stage.setScene(new Scene(widget.getPane(), 800, 480));
stage.setOnHidden(event -> widget.close());
stage.show();
widget.start();
```

Bind final disposal to terminal lifetime. If a floating window can hide during docking, close on permanent removal instead. Register an end-of-session listener before starting if the host must update its tab. Marshal scene changes back to the FX thread. Use the pane as the scene node and give the terminal focus before typing.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| HOST-01 | With an active session, deliver EOF. | The listener sees the running session cleared and the connector closes once. |
| HOST-02 | Close a widget twice while its emulator is reading. | The session ends and the starter closes the connector once. |

## Implementation
<!-- doc: id=embedding.design kind=implementation audience=developer -->
<!-- relates: HOST-01 HOST-02 -->

The [TtyConnector 8-29](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/TtyConnector.java#L8-L29) contract receives characters via `read`, exposes readiness and liveness, accepts byte and string writes, reports process termination and supports resizing. Implement `resize(TermSize)` explicitly. The deprecated compatibility path can throw. The host chooses the transport encoding and must let blocked reads finish on shutdown.

[JediTermFxWidget 219-265](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L219-L265) creates the starter and submits a single session. A second start while running or after close is ignored. During disposal the session can be queued or already reading. [TerminalStarter 209-225](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/TerminalStarter.java#L209-L225) guards the close of its connector. External code calling the connector directly falls outside that guard.

## Operations
<!-- doc: id=embedding.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: HOST-01 HOST-02 -->

Run a test connector that returns EOF immediately, then another that blocks until closed. Confirm each closing listener sees a cleared session. If the view disappears while the worker remains, inspect the host's read cancellation and listener thread. Do not use `canOpenSession()` alone to infer that a disposed widget can be restarted. Create a fresh widget after disposal.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| HOST-01 | [JediTermFxWidget 529-605](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L529-L605) | [JediTermFxWidgetTest 604-615](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L604-L615) · Complete |
| HOST-02 | [JediTermFxWidget 309-329](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java#L309-L329) | [JediTermFxWidgetTest 624-640](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L624-L640) · Complete |

[Return to the handbook](../README.md)
