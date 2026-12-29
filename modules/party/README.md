# Aelion Party

Parties for the whole network: players invite friends and enter games together. It is an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules) for the proxy, not a plugin of its own.

![Party invitation, member list and party chat](images/chat.jpg)

- When the leader enters a game, members in a lobby or on the leader's server come along. Aero picks a round with room for all of them, or queues them as one entry.
- Members in another round stay there and get a button to join. Lobby switches pull nobody along.
- A member who fails to connect is left out. `/party warp` brings them later.
- A player who leaves the party also leaves the join queue. If it is the leader, the whole party does.
- Parties live in the memory of one proxy and end when it restarts.

![The whole party in the same round](images/in-round.jpg)

## Commands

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

## Permissions

| Permission | Description |
| --- | --- |
| `aelion.party.size.<number>` | As leader, have a party of up to this many players (at most 100) |

## Supported Versions

| Proxy | Status |
| --- | --- |
| Velocity 4.4.x | Tested on 4.4.1 |
| BungeeCord, Waterfall | Not supported |

Needs Aero 0.7.20 or newer.

- **Tested**: we ran this version on a real server.
- **Untested**: the code for this version is included and builds, but we have not run it on a real server yet. It is not officially supported. Use it with caution and try it on a test server first.

A new Velocity version counts as untested until it is listed here. The Minecraft version of the game servers does not matter for this module.

## Settings

A party has up to 8 players (`max-size`). Limits, times and all texts are in the module's `config.yml`.

## Download

Aelion Cloud downloads the module by itself. Add it on the **Modules** tab of the proxy (0.8.0-nightly.4 or newer). Restart the proxy afterwards.

To install it by hand, take `aelion-party-<version>.jar` from the [latest release](https://github.com/Aelion-Solutions/aelion-aero-modules/releases/latest) and follow [Aero Modules](https://github.com/Aelion-Solutions/aelion-aero#aero-modules).
