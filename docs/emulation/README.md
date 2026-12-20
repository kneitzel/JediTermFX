# Diagnose terminal replies and key modes

[Embed a widget and close it safely](../embedding/README.md) · [Handbook](../README.md) · [Inspect screen, history and resize](../screen/README.md)

## Procedure
<!-- doc: id=emulation.use kind=task audience=user,developer -->
<!-- relates: TERM-01 TERM-02 TERM-03 -->

When a multiplexer shows a prefix after attachment, distinguish input keystrokes from replies produced by the emulator. Replay a synthetic primary and secondary identification request into a test session. Capture outgoing bytes without echoing them into the display. For cursor anomalies, switch the session to application cursor mode and try Control+Up followed by plain Up.

## Functional specification

| ID | Starting state and action | Observable result |
| --- | --- | --- |
| TERM-01 | Request primary then secondary attributes with omitted or zero parameters. | The terminal returns CSI `?6c` then CSI `>0;0;0c`. The tested secondary query with parameter 1 adds no reply. |
| TERM-02 | Send Control+Up then Up in application cursor mode. | The modified CSI sequence is followed by the unmodified ESC O A sequence. |
| TERM-03 | Consume an unterminated OSC body until the stream ends. | The sequence parser signals stream EOF. |

## Implementation
<!-- doc: id=emulation.design kind=implementation audience=developer -->
<!-- relates: TERM-01 TERM-02 TERM-03 -->

[JediEmulator 409-455](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/JediEmulator.java#L409-L455) dispatches CSI control sequences. The primary identification path uses a VT102 response and the secondary query uses its own response. The key encoder separately stores application and ANSI sequences. [JediTerminal 455-479](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/model/JediTerminal.java#L455-L479) changes its mode as the remote program changes the terminal.

Operating system command strings use a separate parser, [SystemCommandSequence 30-42](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/SystemCommandSequence.java#L30-L42). A truncated sequence consumed through EOF cannot be treated as a complete title or link.

## Operations
<!-- doc: id=emulation.ops kind=troubleshooting audience=operator,developer -->
<!-- relates: TERM-01 TERM-02 TERM-03 -->

Compare hexadecimal recordings against the fixture, using ESC for byte 27 and CSI here for ESC followed by `[`. An unexpected extra reply suggests a device query problem. An incorrect second arrow points to retained modifier state. If both fixtures pass, inspect the host's keyboard translation, shell and multiplexer separately.

## Verification by rule

| Rule | Source | Check and remaining work |
| --- | --- | --- |
| TERM-01 | [JediEmulator 445-455](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/JediEmulator.java#L445-L455) | [EmulatorTest 95-101](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/EmulatorTest.java#L95-L101) · Complete |
| TERM-02 | [TerminalKeyEncoder 112-162](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/TerminalKeyEncoder.java#L112-L162) | [TerminalKeyEncoderTest 46-53](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/TerminalKeyEncoderTest.java#L46-L53) · Complete |
| TERM-03 | [SystemCommandSequence 30-42](../../jeditermfx-core/src/main/java/com/techsenger/jeditermfx/core/emulator/SystemCommandSequence.java#L30-L42) | [SystemCommandSequenceTest 85-87](../../jeditermfx-core/src/test/java/com/techsenger/jeditermfx/core/emulator/SystemCommandSequenceTest.java#L85-L87) · Complete |

[Return to the handbook](../README.md)
