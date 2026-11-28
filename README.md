# CubeLaunch

Minecraft: Java Edition launcher for Android, customized by talhakerem193434-cell.

> Based on [MojoLauncher](https://github.com/MojoLauncher/MojoLauncher) by artdeell and contributors, which is based on [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher). Licensed under the GNU LGPL v3.0, same as the original project. See the `LICENSE` file.

## Features

- Green theme and card-style menu
- Built-in Modrinth mod browser: search, install with dependencies, choose a version, install queue
- One-tap mod updates, with automatic backups of the old files
- Import `.jar` mods from storage
- Compatibility check for conflicts and missing dependencies
- Weekly mod pick and similar mods

## Building

Build the launcher with GitHub Actions (see `.github/workflows`), or locally:

    ./gradlew :app_mojo:assembleDebug

## License and credits

This project is licensed under the GNU LGPL v3.0, see the `LICENSE` file.
The original project and its third-party components are credited in the original README: [MojoLauncher README](https://github.com/MojoLauncher/MojoLauncher).

Not affiliated with Mojang, Microsoft, or the original MojoLauncher authors. Minecraft is a trademark of Mojang AB.
