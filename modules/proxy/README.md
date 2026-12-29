# Aelion Proxy

Server list text, tab list and maintenance for the network. It is an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules) for the proxy, not a plugin of its own.

![Tab list with server name, group and player count](images/tab-list.jpg)

- **Server list:** your own text and player limit, and a second text during maintenance. The limit counts the players on this proxy.
- **Tab list:** header and footer with server name, group and player count.
- **Maintenance:** closes the network or one group for everyone who is not on the allow list. It stays on after a restart.

![Server list during maintenance](images/server-list-maintenance.jpg)

## Commands

| Command | Description |
| --- | --- |
| `/maintenance` | Show what is closed |
| `/maintenance on`, `/maintenance off` | Close or open the network. Closing disconnects everyone who is not allowed in |
| `/maintenance on <group>`, `/maintenance off <group>` | Close or open a group, including servers that start later. Players already there can stay |
| `/maintenance add <player>`, `/maintenance remove <player>` | Edit the allow list |
| `/maintenance list` | Show the allow list |

## Permissions

| Permission | Description |
| --- | --- |
| `aelion.proxy.maintenance` | Use `/maintenance` and join during maintenance |
| `aelion.aero.maintenance.bypass`, `aelion.aero.admin` | Join during maintenance |
| `aelion.proxy.join-full` | Join when the player limit is reached |

## Supported Versions

| Proxy | Status |
| --- | --- |
| Velocity 4.4.x | Tested on 4.4.1 |
| BungeeCord | Only partly tested, use with caution: we ran it with bots on a 26.1 snapshot, not with real players |
| Waterfall | Untested, use with caution |

Needs Aero 0.7.20 or newer.

- **Tested**: we ran this version on a real server.
- **Untested**: the code for this version is included and builds, but we have not run it on a real server yet. It is not officially supported. Use it with caution and try it on a test server first.

A new proxy version counts as untested until it is listed here.

## Settings

Settings and texts are in the module's `config.yml`; `/ae modules reload proxy` applies changes.

## Good to Know

With several proxies, each one has its own settings, player limit and maintenance state, so run `/maintenance` on all of them. With Aelion Cloud 0.8.0-nightly.4 and older, a closed group does not cover servers that have a custom name in the proxy's server list. A player who joins, whose server goes down or whose switch to another server fails is disconnected if Aero sends them to a closed group, also when a lobby in another group is open. `/ae maintenance` from Aero is separate: it only marks servers that are running right now and is forgotten on a restart.

## Download

Aelion Cloud downloads the module by itself. Add it on the **Modules** tab of the proxy. Aelion Cloud lists it in versions after 0.8.0-nightly.4. Restart the proxy afterwards.

To install it by hand, take `aelion-proxy-<version>.jar` from the [latest release](https://github.com/Aelion-Solutions/aelion-aero-modules/releases/latest) and follow [Aero Modules](https://github.com/Aelion-Solutions/aelion-aero#aero-modules).
