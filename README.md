<p align="center">
  <img width="778" height="270" alt="Aelion Cloud Plugins" src="https://github.com/user-attachments/assets/47ab4913-b031-4341-a31a-9a8c426501a0" />
</p>

# Aelion Cloud Plugins

[![CI](https://github.com/Aelion-Solutions/aelion-cloud-plugins/actions/workflows/ci.yml/badge.svg)](https://github.com/Aelion-Solutions/aelion-cloud-plugins/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/Aelion-Solutions/aelion-cloud-plugins)](https://github.com/Aelion-Solutions/aelion-cloud-plugins/releases)
[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

First-party Minecraft plugins that extend [Aelion Cloud](https://github.com/Aelion-Solutions/aelion-cloud) servers through [Aelion Aero](https://github.com/Aelion-Solutions/aelion-aero). Aelion Cloud automatically selects, caches, and installs the matching release JAR for each server from [`compat/signs-compat.yml`](compat/signs-compat.yml); manual installation is not normally required.

## AelionSigns

Interactive join and status sign walls driven directly by **Aelion Aero** (`AeroFleetService`). AelionSigns holds **zero Panel tokens** and performs **zero duplicate Panel polling**.

### Key Capabilities (`v0.3.46+`)

- **Paper 26.4.1 & Full Legacy Band Coverage:** Ships dedicated JARs from Spigot/Paper 1.8 through Paper 26.x (Java 25).
- **Zero-Sign Inert Mode:** When `signs.yml` is missing or empty, AelionSigns schedules zero background tasks and writes no empty `signs.yml` on shutdown. Tasks activate automatically as soon as the first sign is bound.
- **Event-Driven Aero Sync:** Dynamically subscribes to Aero v0.6.69+ `AeroFleetUpdateEvent` and `AeroDrainEvent` on the primary thread (with a slow `fleet-poll-ms: 15000` safety fallback only while signs are registered) and uses diff-cached sign rendering to avoid redundant chunk/block updates.
- **Adventure MiniMessage & Named Layout Templates:** Supports MiniMessage (`<gradient>`, `<#hex>`, `<bold>`) alongside legacy `&`/`§` codes on Paper 1.21+/26.x across 8 server states (`searching`, `starting`, `empty`, `online`, `full`, `ingame`, `offline`, `draining`) and 4 built-in templates (`default`, `compact`, `game-state`, `lobby`).
- **Interactive Wall Setup Wizard:** Bind entire sign walls in seconds using corner-to-corner `grid` auto-detection or `click` order, with live `confirm`, `undo`, `cancel`, `mode`, `layout`, and `status` controls.
- **Wall Verification & Pruning:** `/signs verify [--prune]` audits every registered sign for missing worlds, unloaded chunks, broken blocks, missing wall behind-blocks, or unknown Aero groups and atomically prunes broken entries.
- **VIP Full-Server Join & Click Feedback:** `vip-join-full: true` lets players with `aelion.signs.join-full` click `FULL` signs (never bypassing `draining`, `ingame`, or `offline`), with configurable ActionBar messages and sounds for every outcome.
- **Forcefield & Visibility Filters:** Optional sphere/box knockback forcefield around walls and flexible per-group member filtering (`name-contains`, `name-matches`, `live-status`, `players-min`/`max`, `joinable`, `motd-contains`/`matches`).

See [`signs-bukkit-shared/README.md`](signs-bukkit-shared/README.md) for detailed configuration notes, placeholders, and template examples.

## Version Bands

| Module | Release Artifact | Platform |
| --- | --- | --- |
| `plugins-common` | (shared library) | Shared helpers (Java 8) |
| `signs-bukkit-shared` | (shared library) | Core AelionSigns logic (Java 8 / Spigot API) |
| `signs-bukkit-1_8` | `aelion-signs-bukkit-1_8-<ver>.jar` | Spigot / Paper **1.8 – 1.12.2** |
| `signs-bukkit-1_13` | `aelion-signs-bukkit-1_13-<ver>.jar` | Spigot / Paper / Purpur **1.13 – 1.16.5** |
| `signs-paper-1_17` | `aelion-signs-paper-1_17-<ver>.jar` | Paper / Purpur / Spigot **1.17 – 1.20.6** |
| `signs-paper-1_21` | `aelion-signs-paper-1_21-<ver>.jar` | Paper / Purpur **1.21.x** (Java 21) |
| `signs-paper-26` | `aelion-signs-paper-26-<ver>.jar` | Paper / Purpur **26.4.1+** (Java 25) |

## Commands

Command root: `/aesign` (aliases: `/signs`, `/asign`).

| Command | Permission | Description |
| --- | --- | --- |
| `/signs create <group> [filter] [layout=<name>]` | `aelion.signs.admin` | Register the targeted sign (within 6 blocks) to a server group |
| `/signs wizard <group> [layout] [grid\|click]` | `aelion.signs.admin` | Start the interactive sign wall setup wizard |
| `/signs wizard <confirm\|undo\|cancel\|status>` | `aelion.signs.admin` | Confirm, undo, cancel, or inspect the active wizard session |
| `/signs wizard mode <grid\|click>` | `aelion.signs.admin` | Switch wizard selection mode (`grid` corner scan or `click` order) |
| `/signs wizard layout <name\|default>` | `aelion.signs.admin` | Change the layout template for the active wizard session |
| `/signs layout <name\|default>` | `aelion.signs.admin` | Assign a layout template to the targeted managed sign |
| `/signs layouts` | `aelion.signs.admin` | List all configured layout template names |
| `/signs remove` | `aelion.signs.admin` | Unregister the targeted sign |
| `/signs removeall` | `aelion.signs.admin` | Clear all registered signs |
| `/signs cleanup [world]` | `aelion.signs.admin` | Remove all registered signs in the given (or current) world |
| `/signs verify [--prune]` | `aelion.signs.admin` | Audit all signs for broken blocks/worlds/groups and optionally prune |
| `/signs reload` | `aelion.signs.admin` | Reload `config.yml` and `signs.yml` |
| `/signs debug [group]` | `aelion.signs.admin` | Dump Aero group members, active filters, and sign assignments |

## Permissions

| Permission | Default | Description |
| --- | --- | --- |
| `aelion.signs.admin` | `op` | Access all `/aesign` / `/signs` administrative commands |
| `aelion.signs.join-full` | `false` | Allow joining `FULL` server signs when `vip-join-full: true` |
| `aelion.signs.forcefield.bypass` | `false` | Bypass the sign-wall forcefield (legacy alias: `aelion.signs.knockback.bypass`) |

## Placeholders

Available inside layout lines and click feedback messages:

`%name%` · `%group%` · `%online%` · `%max%` · `%status%` · `%state%` · `%custom_state%` · `%motd%` · `%layout%`

## Building Locally

Requires **JDK 25** (for `signs-paper-26`) and **JDK 21** (for legacy bands). `com.aelion.aero:aero-api` resolves automatically from `mavenLocal()` first and then publicly from `https://maven.aelion.solutions/releases` (no authentication required):

```bash
./gradlew build
```

To test against an unreleased local `aero-api` build, publish it from `aelion-aero` first with `./gradlew :aero-api:publishToMavenLocal`.

## License

Licensed under the **GNU Affero General Public License v3.0 (`AGPL-3.0-only`)** — see [`LICENSE`](LICENSE). Commercial licenses are available separately from Aelion Solutions. Contributions are subject to [`CLA.md`](CLA.md).
