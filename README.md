<p align="center">
  <img width="778" height="270" alt="Aelion Aero Modules" src="https://github.com/user-attachments/assets/47ab4913-b031-4341-a31a-9a8c426501a0" />
</p>

# Aelion Aero Modules

[![CI](https://github.com/Aelion-Solutions/aelion-aero-modules/actions/workflows/ci.yml/badge.svg)](https://github.com/Aelion-Solutions/aelion-aero-modules/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/Aelion-Solutions/aelion-aero-modules)](https://github.com/Aelion-Solutions/aelion-aero-modules/releases)
[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

Ready-made features for Minecraft networks on [Aelion Cloud](https://github.com/Aelion-Solutions/aelion-cloud). [Aelion Aero](https://github.com/Aelion-Solutions/aelion-aero#aero-modules) loads them, and Aelion Cloud downloads the right file for each server.

## Modules

| | Module | Runs on |
| --- | --- | --- |
| <a href="modules/signs/README.md"><img src="modules/signs/images/wall.jpg" width="320" alt="A wall of join signs in a lobby"></a> | **[Signs](modules/signs/README.md)**<br>Join signs that show live servers, player counts and states | Paper |
| <a href="modules/party/README.md"><img src="modules/party/images/chat.jpg" width="320" alt="Party invitation and party chat"></a> | **[Party](modules/party/README.md)**<br>Players invite friends and enter games together | Velocity |
| <a href="modules/proxy/README.md"><img src="modules/proxy/images/tab-list.jpg" width="320" alt="Tab list with server, group and player count"></a> | **[Proxy](modules/proxy/README.md)**<br>Server list text, tab list and maintenance for the network | Velocity, BungeeCord |
| | **[LuckPerms](modules/luckperms/README.md)**<br>Ranks and permissions for one group or server only, with the LuckPerms plugin | Paper, Velocity, BungeeCord |

Each page lists commands, settings and the versions we tested.

## Add a Module

1. Open the module list in Aelion Cloud (0.8.0-nightly.4 or newer). For the servers of a template it is under **Templates → Actions → Modules**, for proxies and standalone servers on the **Modules** tab of the server.
2. Add the module.
3. Restart the server.

All files are also on the [releases page](https://github.com/Aelion-Solutions/aelion-aero-modules/releases/latest). Every release contains all modules under one version number.

## Repository Layout

| Folder | Contents |
| --- | --- |
| `modules/<name>/` | One module with its README, pictures and code. Signs has one folder per range of Minecraft versions and a `shared` one |
| `common/` | Code that several modules can use |
| `compat/` | Which Signs file fits which Minecraft version. Aelion Cloud reads it from the release |
| `scripts/` | Version number and release files |

## Building Locally

Requires **JDK 25** and **JDK 21**. `com.aelion.aero:aero-api` resolves automatically from `mavenLocal()` first and then publicly from `https://maven.aelion.solutions/releases` (no authentication required):

```bash
./gradlew build
```

Gradle names a project after its folder, so `modules/signs/paper-26` is `:signs-paper-26`.

To test against an unreleased local `aero-api` build, publish it from `aelion-aero` first with `./gradlew :aero-api:publishToMavenLocal`. `luckperms`, `party`, `proxy` and `signs-shared` also need `:aero-module-api:publishToMavenLocal`, `signs-shared` the same for `:aero-module-api-bukkit`, and `luckperms` and `proxy` for `:aero-module-api-velocity` and `:aero-module-api-bungee`, with the version from `aeroModuleApiVersion` in `gradle.properties`.

### Adding a Module

1. Create `modules/<name>/` with a `README.md`, an `images/` folder and the code, and add it to `settings.gradle.kts`.
2. Name the JAR `aelion-<name>-<version>.jar` and add it to `scripts/stage_release.sh`.
3. Add it to the table above.

Every merge to `main` publishes a release, unless it only changes `.md` files or `images/`.

## License

Licensed under the **GNU Affero General Public License v3.0 (`AGPL-3.0-only`)** — see [`LICENSE`](LICENSE). Commercial licenses are available separately from Aelion Solutions. Contributions are subject to [`CLA.md`](CLA.md).
