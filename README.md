# JediTermFX fork

This is the SSHAutoConnect fork of Techsenger JediTermFX by Pavel Castornii.
It is based on upstream release `1.1.0`. JediTermFX is a JavaFX port of
JetBrains JediTerm. [Techsenger JediTermFX on GitHub](https://github.com/techsenger/jeditermfx) ·
[JetBrains JediTerm](https://github.com/JetBrains/jediterm)

The [integration handbook](docs/README.md) follows the 2.0.0 source through
the [connector lifecycle](docs/embedding/README.md), [terminal replies](docs/emulation/README.md),
[screen and history](docs/screen/README.md), [text input](docs/input/README.md)
and [search](docs/search/README.md). See the [demo checklist](docs/demo/README.md)
for the difference between the packaged application and the shell example.

## Changes from upstream

- The emulator answers secondary device-attribute queries with a separate
  response. This prevents a stray terminal prefix when attaching to tmux.
- Encoding a modified arrow key no longer changes the cached sequence for an
  unmodified arrow in application cursor mode.
- The fork builds under the `de.neitzel.jediterm` Maven group. Java packages
  and JPMS module names retain their upstream names for source compatibility.
- The widget retries stale search results and defers repaint while the buffer
  is locked. The [change history](Changes.md) records the development snapshots
  that led to the current [reactor version](pom.xml).

## Build and embed

Build and run with Java 25 LTS. The UI and demo use JavaFX 27.0.1.1.
Use Maven 3.9 or later to run the tests and install the library locally.

```sh
mvn clean install
```

The UI tests open a JavaFX stage and exercise the terminal canvas, search
controls, and forwarding of keystrokes and size changes to a test connector.
Run them in a desktop session on macOS and Windows. On Linux CI, use a display
server such as Xvfb:

```sh
xvfb-run -a mvn clean verify
```

On Linux without `DISPLAY`, JUnit skips the widget tests. The emulator and
substring-search tests still run.

Use the released UI artifact for an embedded JavaFX terminal. It includes
`jeditermfx-core` as a transitive dependency.

```xml
<dependency>
    <groupId>de.neitzel.jediterm</groupId>
    <artifactId>jeditermfx-ui</artifactId>
    <version>2.0.0</version>
</dependency>
```

The shell example shows how to attach a local shell to the JavaFX widget.
[BasicTerminalShellExample.java](jeditermfx-app/src/main/java/com/techsenger/jeditermfx/app/example/BasicTerminalShellExample.java)

Build the self-contained demo with `mvn -pl jeditermfx-app -am package`.
Open `jeditermfx-app/target/app/JediTermFX.app` on macOS, or run
`JediTermFX.exe` on Windows or `bin/JediTermFX` on Linux inside the generated
`jeditermfx-app/target/app/JediTermFX/` directory. Use `-Djpackage.skip=true`
to skip the app image.

After installing the reactor, run the demo with `mvn -pl jeditermfx-app javafx:run`.
The install build also creates `jeditermfx-app/target/jeditermfx-app-2.0.1-SNAPSHOT.tar`,
which contains the demo launcher scripts and their dependencies.

### Hyperlinks

The default `HOVER_WITH_BOTH_COLORS` preserves the program's colors until
hover, then switches to the custom style and adds an underline. The
`ALWAYS` modes underline links throughout. The `NEVER` modes suppress
link activation but can retain an underline requested by the program.
`CUSTOM` uses the settings provider's `getHyperlinkColor()`. `ORIGINAL`
uses the terminal text style. See the [rendering cases](jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalCanvasRenderer.java#L388-L425)
and [pointer handling](jeditermfx-ui/src/main/java/com/techsenger/jeditermfx/ui/TerminalInputHandler.java#L270-L307).

## Build artifacts

Run `mvn clean install` to install the reactor locally. GitHub Actions verifies
pull requests and publishes snapshot versions of the parent POM, core, and UI
after a successful build on `main`. For a release, merge the POM versions and
push an annotated tag such as `v2.0.0` for that commit. CI then publishes the
Maven release and the demo images for macOS ARM64, Linux x64 and Windows x64.
Run the workflow manually to build preview images before tagging.
Maven publishing uses the `GITEA_MAVEN_TOKEN` repository secret. [Gitea Maven package registry](https://gitea.neitzel.de/konrad/-/packages?type=maven) · [Tagged release workflow](.github/workflows/release.yml)

## License

JediTermFX is available under either the [Apache License 2.0](LICENSE-APACHE-2.0.txt)
or the [GNU Lesser General Public License v3](LICENSE-LGPL-3.txt), at your option.
