# direnv for JetBrains IDEs

Loads the environment [direnv] provides for a project and passes it to the processes the IDE starts.
This is a port of the [direnv extension for Visual Studio Code][direnv-vscode].

**Only allow .envrc files from sources you trust, since direnv executes arbitrary shell script.**

[direnv]: https://direnv.net/
[direnv-vscode]: https://github.com/direnv/direnv-vscode

## Requirements

- [direnv](https://direnv.net/docs/installation.html)
- A JetBrains IDE, version 2025.3 or later

## Nightly builds

The [nightly release] has a build of the latest changes on `main`. Download its `.zip` file and select it
in **Settings | Plugins | ⚙ | Install Plugin from Disk**. Nightly builds don't update themselves.

[nightly release]: https://github.com/sadan4/direnv-intellij/releases/tag/nightly

## Features

The plugin loads the `.envrc` for the project root when a project opens, and again when a file direnv watches changes.
If direnv hasn't been allowed to load the file, the plugin asks. It never allows a file by itself,
and it does nothing in projects you haven't marked as trusted.

The environment reaches:

- new terminal tabs
- run configurations that start a JVM, such as applications and tests
- Python run configurations, tests and consoles
- Node.js and npm run configurations
- Go run configurations and tests, including the build
- Cargo in RustRover: loading the project, checks, builds, run configurations and tests,
  and Rust programs started by the debugger or profiler
- Gradle sync and tasks
- External Tools

Variables set in a run configuration take precedence over direnv.
Run configurations with a remote target, such as Docker or SSH, don't get the environment.

**Tools | direnv** has these actions, which Find Action also lists:

| Action | Effect |
| --- | --- |
| Open .envrc File | Opens the file that applies to the project, which can be in a parent directory |
| Create .envrc File | Opens the file in the project root, creating it if needed |
| Allow / Block This .envrc File | Allows or blocks the file in the current editor |
| Reload Environment | Runs direnv again |
| Reset and Reload Environment | Also forgets a file picked with the next action |
| Load .envrc File… | Uses the environment of another file; also in the context menu of the Project view |

The status bar shows whether the environment is loaded, blocked or failed. Click it to act on that.

Settings are in **Settings | Tools | direnv**.

## Known issues

- Open terminals keep the environment they started with.
- When direnv *unsets* a variable, it is set to empty in the terminal instead.
  The same goes for programs that PyCharm 2026.3 and later debug with debugpy.
- If the Python interpreter is a virtual environment, the IDE sets the `PATH` itself when it runs a program.
  Directories direnv adds to the `PATH` are missing then. Other variables are not affected.
- If direnv takes longer than 5 seconds, or you allow the `.envrc` after opening the project, RustRover loads
  the Cargo project without the environment. Reload the Cargo project to fix that.
- Cargo only gets the environment when it runs in the project directory or below it.
- Cargo comes from the toolchain selected in RustRover, even if direnv puts another one on the `PATH`.
- Go run configurations use the `GOROOT` of the SDK selected in the IDE, not the one from direnv.
- Jest, Vitest, Mocha, Karma and Node.js test runner configurations don't get the environment, because
  the IDE has no extension point for them. Running the tests with an npm script works.
- Other kinds of run configurations don't get the environment.
- Processes in WSL, containers and remote development hosts are not supported.

## Development

    ./gradlew runIde        # try the plugin in a separate IDE
    ./gradlew test          # needs direnv on the PATH, or skips the tests that run it
    ./gradlew buildPlugin   # build/distributions/*.zip, for Settings | Plugins | Install Plugin from Disk
    ./gradlew verifyPlugin  # check compatibility with other IDE versions

## Acknowledgements

Based on [direnv-vscode] by Martin Kühl and contributors.

## License

[0BSD](LICENSE), the same as direnv-vscode.
