# Validate the demo and the dependency boundary

[Search output while the terminal is busy](../search/README.md) · [Handbook](../README.md) · [Adapt the default keyboard and display policy](../settings/README.md)

## Procedure
<!-- doc: id=demo.use kind=task audience=user,developer -->
<!-- relates: DEMO-01 DEMO-02 -->

Use the [build instructions](../../README.md#build-and-embed) from the reactor root. Launch the packaged demo from a disposable working directory. Check the shell, resize its window, use search on synthetic output and exit the shell.

Before exit, try **Debug → Dump terminal dimension** and **Dump cursor position** to compare grid and caret. **Show buffers** opens the inspection tools. **Dump selection** logs selected text. Use synthetic data only. The optional [TeseqVisualizer 18-46](../../jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/debug/TeseqVisualizer.java#L18-L46) writes temporary files and invokes the local `teseq` program. Those files are scheduled for deletion at JVM exit.

A successful demo confirms a local PTY path. Test a host-provided connector separately.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| DEMO-01 | Load the UI in the module test environment. | The UI class loader has neither the pty4j process class nor JTermios. |
| DEMO-02 | Launch the packaged demo on a supported host. | A local shell is attached to the widget and responds to input. |

## Implementation
<!-- doc: id=demo.design kind=implementation audience=developer -->
<!-- relates: DEMO-01 DEMO-02 -->

[AbstractTerminalApplication 87-126](../../jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/AbstractTerminalApplication.java#L87-L126) creates a single terminal. The demo exits its process on window close or shell termination. An embedding host should release just the tab and connector. The normal application in [JediTermFx 38-66](../../jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/JediTermFx.java#L38-L66) starts PowerShell on Windows or the shell from `SHELL` with a Bash fallback elsewhere. On macOS it requests a login shell. [BasicTerminalShellExample 25-66](../../jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/example/BasicTerminalShellExample.java#L25-L66) is a smaller example using cmd.exe or Bash. The [application POM](../../jeditermfx-app/pom.xml) owns the PTY dependency. The [UI POM](../../jeditermfx-ui/pom.xml) is the embeddable module.

## Operations
<!-- doc: id=demo.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: DEMO-01 DEMO-02 -->

If the demo cannot find a shell, check the selected executable and its startup files. A missing native PTY library in the demo concerns the app package. A plain JavaFX embedder supplying its own remote stream should be able to run without those binaries. On Linux check DISPLAY before interpreting skipped widget tests. Preserve the fork's license texts and review the dependencies included in your own package.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| DEMO-01 | [JediTermFxWidget](../../jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/JediTermFxWidget.java) | [JediTermFxWidgetTest 204-208](../../jeditermfx-ui/src/test/java/com/techsenger/jeditermfx/ui/JediTermFxWidgetTest.java#L204-L208) · Complete |
| DEMO-02 | [JediTermFx 38-66](../../jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/JediTermFx.java#L38-L66) | **Partial** · [Linux image check](../../scripts/check-demo-linux.sh) (44642eb, Linux ARM64, Temurin 25, Openbox and Xvfb, isolated network) · The packaged launcher ran Bash in a temporary directory. Both markers were returned. Debug dimensions and stty agreed before and after resize. Exit closed both processes. |

[Return to the handbook](../README.md)
