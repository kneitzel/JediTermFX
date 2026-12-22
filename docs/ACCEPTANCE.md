# Platform verification

[Handbook](README.md)

## Remaining checks

| Outcome | Kind | Functional | Environment | Evidence | Steps | Acceptance | Automation | Release |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| INPUT-04/A | PLATFORM_TEST | Complete | Isolated Windows x64 desktop | macOS recording connector passed both line endings | [Run check-paste.py](input/README.md#operations) | LF and CRLF give 61 0d 62 exactly once, with markers only when enabled | automated | review |
| DEMO-02/A | PLATFORM_TEST | Complete | Linux x64 and Windows x64 packages | macOS ARM64 packaged check and earlier Linux ARM64 session passed | [Run check-demo.py](demo/README.md) | Same shell and fixture, both replies and resized grid match, both processes exit | automated | review |
