# AelionSigns

Join and status wall signs for [Aelion Cloud](https://github.com/Aelion-Solutions/aelion-cloud). Live fleet state and player transfers flow through **Aelion Aero** (`AeroFleetService`) — AelionSigns never stores a Panel token and performs no duplicate Panel polling.

## Runtime Architecture

- **Zero-Sign Inert Mode:** When `signs.yml` is missing or empty, AelionSigns schedules zero background tasks (animation, fallback fleet poll, forcefield) and does not write an empty `signs.yml` on shutdown. Tasks start automatically as soon as the first sign is registered.
- **Event-Driven Aero Sync:** `AeroEventBridge` dynamically subscribes to Aero v0.6.69+ `AeroFleetUpdateEvent` and `AeroDrainEvent` on the primary thread so wall signs reassign and repaint immediately when server counts, MOTDs, custom states, or drain status change. `fleet-poll-ms` (default `15000`) runs only as a slow fallback while at least one sign exists.
- **Diff-Cached Rendering:** `SignRenderer` caches rendered lines and behind-block materials per sign, skipping redundant `Block#getState()`, `Sign#update(true)`, and behind-block writes whenever output is unchanged.

## Plugin or Module

The same JAR runs in two ways. Commands, permissions and signs are the same in both.

| | Plugin | Aero module |
| --- | --- | --- |
| JAR | `plugins/` | `plugins/AelionAero/modules/` |
| `config.yml`, `signs.yml` | `plugins/AelionSigns/` | `plugins/AelionAero/modules/signs/` |
| Needs | Aero | Aero 0.7.20 or newer |

- On the first start as a module, Aero copies `plugins/AelionSigns/` into the module's folder and leaves the original alone. Templates that contain the old folder keep working. Later changes are only made in the module's folder, so copy `signs.yml` back before you return to the plugin.
- While the `AelionSigns` plugin is still installed, Aero skips the module, so both never run at once.
- `/aes modules reload signs` reads the files again, as `/signs reload` does. It can also start Signs after `enabled: false` was removed.
- If `config.yml` is not valid YAML, the plugin uses the defaults, but Aero does not load the module and reports it as failed.
- As a module, answers to commands from RCON or command blocks appear in the server console.

## Version Bands

| Module | Minecraft Range | Runtime |
| --- | --- | --- |
| `signs-bukkit-1_8` | 1.8 – 1.12.2 | Java 8 |
| `signs-bukkit-1_13` | 1.13 – 1.16.5 | Java 8 |
| `signs-paper-1_17` | 1.17 – 1.20.6 | Java 17/21 |
| `signs-paper-1_21` | 1.21.x | Java 21 |
| `signs-paper-26` | 26.1 – 26.x (26.4.1+) | Java 25 |

Shared implementation lives in `signs-bukkit-shared`; band modules are thin platform adapters.

## Commands

Command root: `/aesign` (aliases: `/signs`, `/asign`). All commands require `aelion.signs.admin`.

| Command | Description |
| --- | --- |
| `/signs create <group> [filter] [layout=<name>]` | Bind the targeted sign (within 6 blocks) to a server group |
| `/signs wizard <group> [layout] [grid\|click]` | Start the interactive wall setup wizard (`grid` corner auto-detect or `click` order) |
| `/signs wizard <confirm\|undo\|cancel\|status>` | Confirm, undo last bound wall, cancel, or check wizard status |
| `/signs wizard mode <grid\|click>` | Change selection mode for the active wizard session |
| `/signs wizard layout <name\|default>` | Change layout template for the active wizard session |
| `/signs layout <name\|default>` | Assign a layout template to the targeted managed sign |
| `/signs layouts` | List configured layout templates |
| `/signs remove` | Unregister the targeted sign |
| `/signs removeall` | Clear all registered signs |
| `/signs cleanup [world]` | Remove all registered signs in the specified (or current) world |
| `/signs verify [--prune]` | Scan signs for missing worlds, unloaded chunks, non-sign blocks, missing behind-blocks, or unknown groups; `--prune` removes broken/orphan entries atomically |
| `/signs reload` | Reload `config.yml` and `signs.yml` |
| `/signs debug [group]` | Print Aero group members, visibility filters, and current sign states |

## Permissions

| Permission | Default | Description |
| --- | --- | --- |
| `aelion.signs.admin` | `op` | Manage signs and run `/aesign` / `/signs` commands |
| `aelion.signs.join-full` | `false` | Join `FULL` servers via sign click when `vip-join-full: true` (never bypasses `draining`, `ingame`, or `offline`) |
| `aelion.signs.forcefield.bypass` | `false` | Bypass sign-wall knockback forcefield (legacy alias: `aelion.signs.knockback.bypass`) |

## Configuration Highlights (`config.yml`)

- **Formatting:** Adventure MiniMessage (`<gradient:#00d4ff:#00ff88>`, `<#hex>`, `<bold>`) and legacy `&`/`§` codes work seamlessly together on Paper 1.21+/26.x.
- **States & Templates:** Configure frames and behind-block materials per state (`searching`, `starting`, `empty`, `online`, `full`, `ingame`, `offline`, `draining`). Built-in templates: `default`, `compact`, `game-state`, `lobby`. Override per group under `group-layouts` or per sign via `/signs layout <name>`.
- **Animation:** `tick-ms`, `sync-mode` (`global` or `per-sign`), `only-when-players-near` + `player-near-radius`, and per-state `mode` (`loop` or `pingpong`).
- **Click Feedback & VIP Join:** `vip-join-full: true` plus configurable ActionBar messages and sounds for `connecting`, `connecting-vip`, `full`, `draining`, `ingame`, `cooldown`, and `denied`.
- **Forcefield:** `shape` (`sphere` or `box`), `radius`, `height`, `y-offset`, `strength`, `vertical-strength`, `check-interval-ticks`, `cooldown-ms`, `apply-when`, optional `particles` and `sound`.
- **Servers nobody can join:** A running server that Aelion Cloud reports as not joinable, for example on a cordoned node or closed by a plugin, does not show as `empty` or `online`. The sign shows another server of the group or `searching`. Full and starting servers keep their own state, and so do servers whose plugin reports a known game state such as `INGAME` or `MAINTENANCE`.
- **Visibility Filters (`member-filter`, `group-filters`):** `require-all` / `reject-any` rules supporting `name-contains`, `name-matches`, `live-status`, `players-min`, `players-max`, `joinable`, `motd-contains`, and `motd-matches`.

## Placeholders

| Placeholder | Value |
| --- | --- |
| `%name%` | Assigned server display name (falls back to group name). If a generated name or a name with a number at the end is too long for the line, its middle is left out, for example `bedwars-mjq8x0ab-1` becomes `bedwars..0ab-1` |
| `%group%` | Target server group name |
| `%online%` | Current online player count |
| `%max%` | Maximum player slots |
| `%status%` | Resolved wall state key (`online`, `full`, `ingame`, `draining`, etc.) |
| `%state%` | Plugin-reported custom game state if set, otherwise `%status%` |
| `%custom_state%` | Plugin-reported custom game state from Aero (`AeroFleetService#setLocalState`), or empty |
| `%motd%` | Live server MOTD reported by Aero |
| `%layout%` | Active layout template name (`default` if unset) |

Bound sign locations are persisted in `signs.yml`.
