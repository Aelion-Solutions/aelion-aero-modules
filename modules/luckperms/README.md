# Aelion LuckPerms

Tells [LuckPerms](https://luckperms.net) which Aelion group and server a player is on, so a rank or permission can apply to just that group or server. Ranks, prefixes and the web editor all stay in LuckPerms. It is an [Aero module](https://github.com/Aelion-Solutions/aelion-aero#aero-modules), not a plugin of its own.

| Context | Value |
| --- | --- |
| `aelion-group` | Name of the server's group in the panel. Servers without a group don't have it |
| `aelion-server` | Name of the server in the panel |

Make Steve a builder on all lobby servers, and let everyone fly on one server:

```
/lp user Steve parent add builder aelion-group=Lobby
/lp group default permission set essentials.fly true aelion-server=Lobby-1
```

- Put names with spaces in quotes: `"aelion-group=Bed Wars"`. Upper and lower case are the same.
- LuckPerms suggests both contexts in its commands and in the web editor.
- On a proxy, a player has the contexts of the server they are on.
- A server remembers its name and group, so ranks also apply after a restart while the panel is unreachable.

## Setup

1. Install LuckPerms on every server and proxy where ranks should apply. Without it, Aero reports that the module did not load.
2. Add Aelion LuckPerms to the module lists of the same templates, servers and proxies.
3. Let all of them use one database, or each server has its own ranks. Set this in LuckPerms' `config.yml`, for groups in the template:

```yaml
storage-method: mariadb
data:
  address: 10.0.0.5:3306
  database: luckperms
  username: luckperms
  password: 'change-me'
```

Changes made on one server reach the others at once with `messaging-service: sql` or Redis. See the LuckPerms guide on [network installation](https://luckperms.net/wiki/Network-Installation).

## Commands and Permissions

None. Everything is done with LuckPerms' own commands.

## Supported Versions

| Platform | Status |
| --- | --- |
| BungeeCord | Only partly tested, use with caution: we ran it with bots and LuckPerms 5.5 |
| Velocity 4.4.x | Only partly tested, use with caution: we ran it with bots and LuckPerms 5.5 |
| Paper 26.4.1 and 1.12.2 | Tested with LuckPerms 5.5 |
| Other versions from 1.8 to 26.4, Spigot | Untested, use with caution |
| Waterfall | Untested, use with caution |

Needs Aero 0.7.26 and LuckPerms 5.4 or newer.

- **Tested**: we ran this version on a real server.
- **Untested**: the code for this version is included and builds, but we have not run it on a real server yet. It is not officially supported. Use it with caution and try it on a test server first.

## Settings

None. To switch the contexts off without removing the module, add `com.aelion.plugins.luckperms` to `disabled-context-calculators` in LuckPerms' `config.yml`.

## Good to Know

- Ranks use names, not ids. After renaming a group or server in the panel, change them in LuckPerms too.
- After renaming a server, sync the server list of its proxy in the panel before you give the old name to another server. Until then the proxy still uses the old name.
- Proxies turn server names into simple ones, for example `Lobby 1` into `lobby_1`. Servers that end up with the same name have no contexts on the proxy.
- With `api.whitelist` on in Aero, add `module:aelion-luckperms`.
- Use a panel newer than 0.8.0-nightly.4. Older ones do not tell Aero the custom name a server has on its proxy, so a player there could get the contexts of another server with that name.

## Download

Aelion Cloud downloads the module by itself, in versions after 0.8.0-nightly.4. Add it under **Templates → Actions → Modules** or on the **Modules** tab of a proxy or standalone server, then restart the server.

To install it by hand, take `aelion-luckperms-<version>.jar` from the [latest release](https://github.com/Aelion-Solutions/aelion-aero-modules/releases/latest) and follow [Aero Modules](https://github.com/Aelion-Solutions/aelion-aero#aero-modules).
