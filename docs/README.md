# JediTermFX · Integration handbook

[Remaining platform checks](ACCEPTANCE.md#remaining-checks)

**2.0.0 · source 1b09bb1 · 19 December 2026** · [Build, coordinates and licenses](../README.md) · [Fork history](../Changes.md)

JediTermFX turns a character stream into a terminal screen and input events into writes to the attached transport. In SSHAutoConnect that transport is a [shell channel](https://github.com/kneitzel/SSHAutoConnect/blob/9513005f10892c87d80231e5c18be0123d4d073c/src/main/java/de/kneitzel/ui/SshTtyConnector.java#L34-L98). The demo supplies a local process. The widget owns neither the SSH login nor the decision to launch a particular program.

## Choose a component

| Need | Artifact and responsibility |
| --- | --- |
| Test a stream or integrate your own display | [jeditermfx-core](../jeditermfx-core/pom.xml) owns sequences, character sets, styles, modes, history, selection and prediction. |
| Embed a terminal in a JavaFX scene | [jeditermfx-ui](../jeditermfx-ui/pom.xml) provides the widget, actions, clipboard, rendering and asynchronous search. Provide a connector and settings. |
| Try a real local shell | [jeditermfx-app](../jeditermfx-app/pom.xml) adds PTY process support, example applications, debugging and packaging. |

The Maven group is `de.neitzel.jediterm`. Import packages under `com.techsenger.jeditermfx`. A modular host using the widget and implementing the transport should read `com.techsenger.jeditermfx.ui` and `com.techsenger.jeditermfx.core`. Use JDK 25 and the reactor's JavaFX 27.0.1.1. Keep the demo dependencies out of a remote-only host.

## Tasks and contracts

| Capability | Rules | Tasks | Implementation | Operations | Verification |
| --- | --- | --- | --- | --- | --- |
| [Embed a widget and close it safely](embedding/README.md) | [HOST](embedding/README.md#functional-specification) | [Procedure](embedding/README.md#procedure) | [Design](embedding/README.md#implementation) | [Recovery](embedding/README.md#operations) | [Tests](embedding/README.md#verification-by-rule) |
| [Diagnose terminal replies and key modes](emulation/README.md) | [TERM](emulation/README.md#functional-specification) | [Procedure](emulation/README.md#procedure) | [Design](emulation/README.md#implementation) | [Recovery](emulation/README.md#operations) | [Tests](emulation/README.md#verification-by-rule) |
| [Inspect screen, history and resize](screen/README.md) | [GRID](screen/README.md#functional-specification) | [Procedure](screen/README.md#procedure) | [Design](screen/README.md#implementation) | [Recovery](screen/README.md#operations) | [Tests](screen/README.md#verification-by-rule) |
| [Handle text composition, clipboard and links](input/README.md) | [INPUT](input/README.md#functional-specification) | [Procedure](input/README.md#procedure) | [Design](input/README.md#implementation) | [Recovery](input/README.md#operations) | [Tests](input/README.md#verification-by-rule) |
| [Search output while the terminal is busy](search/README.md) | [FIND](search/README.md#functional-specification) | [Procedure](search/README.md#procedure) | [Design](search/README.md#implementation) | [Recovery](search/README.md#operations) | [Tests](search/README.md#verification-by-rule) |
| [Validate the demo and the dependency boundary](demo/README.md) | [DEMO](demo/README.md#functional-specification) | [Procedure](demo/README.md#procedure) | [Design](demo/README.md#implementation) | [Recovery](demo/README.md#operations) | [Tests](demo/README.md#verification-by-rule) |
| [Adapt the default keyboard and display policy](settings/README.md) | [PREF](settings/README.md#functional-specification) | [Procedure](settings/README.md#procedure) | [Design](settings/README.md#implementation) | [Recovery](settings/README.md#operations) | [Tests](settings/README.md#verification-by-rule) |

## Follow the data

```mermaid
flowchart LR
  Host --> Widget[JediTermFxWidget]
  Widget --> Starter[TerminalStarter]
  Starter --> Parser[JediEmulator]
  Parser --> Model[JediTerminal]
  Model --> Text[TerminalTextBuffer]
  Text --> Paint[TerminalPanel]
  Text --> Find[TerminalSearchUtil]
  Input[TerminalInputHandler] --> Starter
  Starter <--> Transport[TtyConnector]
  Transport <--> Endpoint[Host channel or local PTY]
```

For integration problems capture the trigger, connector lifetime, grid size, chosen settings and the expected and observed reply. Reproduce with synthetic output before collecting a transcript. Terminal streams may contain private commands, titles, clipboard text and credentials.

## Reproduce an integration problem

1. **Start at the transport.** Record the expected terminal size and a short synthetic transcript. Compare the characters returned by `read` with the bytes written back for a known key or query.
2. **Check the model.** Use the [back-buffer test session](../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/util/TestSession.java) to reduce a failing case to cells, style or history without a graphical host.
3. **Exercise the widget.** Compare search results, selection and the painted grid with that same output. Account for line wrapping and the currently active buffer.
4. **Return to the host.** If the above checks pass, compare connector encoding, PTY negotiation, keyboard overrides, scene layout and disposal. A failure only in the demo also warrants a native PTY check.

## Reading the evidence

Rules describe this source revision and deliberately narrow cases. A complete row has a matching assertion for that case. Partial identifies an additional effect to check. Missing identifies a proposed test. The 19 December offline check ran 97 core and 13 non-stage UI tests on macOS, all passing. Stage-based widget tests below were inspected in source. Run the [display suite](../README.md#build-and-embed) separately before qualifying a host, platform, shell or package. No full terminal standard conformance claim follows from these examples.
