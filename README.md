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

Each JAR works as a plugin and as an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules). On servers with a module list and Aero 0.7.20 or newer, Aelion Cloud lets Aero load it; everywhere else it goes into `plugins/` as before. See [Plugin or Module](signs-bukkit-shared/README.md#plugin-or-module).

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

## Aelion Party

Parties for the whole network: players invite friends and enter games together. It is an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules) for the proxy, not a plugin of its own, and runs on Velocity.

- When the leader enters a game, members in a lobby or on the leader's server come along. Aero picks a round with room for all of them, or queues them as one entry.
- Members in another round stay there and get a button to join. Lobby switches pull nobody along.
- A member who fails to connect is left out. `/party warp` brings them later.
- A player who leaves the party also leaves the join queue. If it is the leader, the whole party does.
- Parties live in the memory of one proxy and end when it restarts.

| Command | Description |
| --- | --- |
| `/party invite <player>` | Invite a player (leader) |
| `/party accept [player]`, `/party deny [player]` | Answer an invitation |
| `/party join` | Go to the leader's server |
| `/party warp` | Bring members from the lobbies to the leader (leader) |
| `/party list` | Show the members |
| `/p <message>`, `/party chat <message>` | Party chat. Chat filters and mutes on game servers do not see it |
| `/party leave` | Leave the party |
| `/party kick <player>`, `/party promote <player>`, `/party disband` | Manage the party (leader) |

A party has up to 8 players (`max-size`). A leader with `aelion.party.size.<number>` can have more, up to 100. Limits, times and all texts are in the module's `config.yml`.

## Aelion Proxy

Server list text, tab list and maintenance for the network. It is an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules) for the proxy, not a plugin of its own, and runs on Velocity and BungeeCord.

- **Server list:** your own text and player limit, and a second text during maintenance. The limit counts the players on this proxy.
- **Tab list:** header and footer with server name, group and player count.
- **Maintenance:** closes the network or one group for everyone who is not on the allow list. It stays on after a restart.

| Command | Description |
| --- | --- |
| `/maintenance` | Show what is closed |
| `/maintenance on`, `/maintenance off` | Close or open the network. Closing disconnects everyone who is not allowed in |
| `/maintenance on <group>`, `/maintenance off <group>` | Close or open a group, including servers that start later. Players already there can stay |
| `/maintenance add <player>`, `/maintenance remove <player>` | Edit the allow list |
| `/maintenance list` | Show the allow list |

| Permission | Description |
| --- | --- |
| `aelion.proxy.maintenance` | Use `/maintenance` and join during maintenance |
| `aelion.aero.maintenance.bypass` | Join during maintenance |
| `aelion.proxy.join-full` | Join when the player limit is reached |

Settings and texts are in the module's `config.yml`; `/ae modules reload proxy` applies changes. With several proxies, each one has its own settings, player limit and maintenance state, so run `/maintenance` on all of them. A closed group does not cover servers that have a custom name in the proxy's server list in the panel. A player who joins, whose server goes down or whose switch to another server fails is disconnected if Aero sends them to a closed group, also when a lobby in another group is open. `/ae maintenance` from Aero is separate: it only marks servers that are running right now and is forgotten on a restart.

## Version Bands

| Module | Release Artifact | Platform |
| --- | --- | --- |
| `plugins-common` | (shared library) | Shared helpers (Java 8) |
| `party-proxy` | `aelion-party-<ver>.jar` | Aero module for Velocity (Java 17) |
| `proxy-module` | `aelion-proxy-<ver>.jar` | Aero module for Velocity and BungeeCord (Java 21) |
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

To test against an unreleased local `aero-api` build, publish it from `aelion-aero` first with `./gradlew :aero-api:publishToMavenLocal`. `party-proxy`, `proxy-module` and `signs-bukkit-shared` also need `:aero-module-api:publishToMavenLocal`, `signs-bukkit-shared` the same for `:aero-module-api-bukkit`, and `proxy-module` for `:aero-module-api-velocity` and `:aero-module-api-bungee`, with the version from `aeroModuleApiVersion` in `gradle.properties`.

## License

Licensed under the **GNU Affero General Public License v3.0 (`AGPL-3.0-only`)** — see [`LICENSE`](LICENSE). Commercial licenses are available separately from Aelion Solutions. Contributions are subject to [`CLA.md`](CLA.md).
