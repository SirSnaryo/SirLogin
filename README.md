# SirLogin

Login plugin for offline-mode Minecraft servers. Password accounts, premium autologin, and chat or dialog login screens.

![Supported platforms: Purpur, Paper, Spigot, Bukkit](assets/supported.svg)

![Features](assets/features.svg)

## Supported

- Purpur, Paper, Spigot, Bukkit
- Minecraft 1.21.11 and later
- Java 21+

Dialog login screens and premium UUIDs need Paper or Purpur. Premium autologin needs [PacketEvents](https://modrinth.com/plugin/packetevents) and works on Minecraft 26.3 and older. On an offline server, install [SkinsRestorer](https://modrinth.com/plugin/skinsrestorer) for skins.

## Setup

1. Put `SirLogin-1.0.jar` in the `plugins/` folder.
2. Set `online-mode=false` in `server.properties`.
3. Install PacketEvents for premium autologin (optional: SkinsRestorer, ViaVersion).
4. Start the server. The console prints a 6-digit setup code.
5. Join as an operator and type the code in chat, then choose the options (clickable buttons or `/loginadmin setup <option> <value>`):
   - `mode`: `dialog` or `chat`
   - `timing`: `before-join` or `after-join`
   - `premium`: `true` or `false`
   - `location`: `normal`, `always`, `return`
   - `session`: `0`, `60`, `1440`

To skip the wizard, set `setup.completed: true` in `plugins/SirLogin/configuration.yml` and edit the config directly. `/loginadmin reload` reloads the config; changes to `database.yml` need a restart.

## Commands

| Command | Description |
| --- | --- |
| `/register <password> <password>` | Create an account |
| `/login <password>` | Log in |
| `/changepassword <old> <new>` | Change your password |
| `/logout` | Log out |
| `/loginadmin <action>` (alias `/sirlogin`) | Admin actions below |

Admin actions: `reload`, `forcelogin <player>`, `forcelogout <player>`, `changepassword <player> <password>`, `register <player> <password>`, `unregister <player>`, `info <player>`, `setspawn`, `delspawn`.

Accounts are stored in `plugins/SirLogin/accounts.db` (SQLite). Messages and options are in `configuration.yml`, `messages.yml`, and `database.yml`.

## Build

Requires Maven and JDK 21 or newer:

```sh
mvn clean package
```

Output: `target/SirLogin-1.0.jar`

Platform icons from [selfh.st/icons](https://github.com/selfhst/icons) (CC BY 4.0).
