# SirLogin

Login plugin for offline-mode Minecraft servers. Password accounts, premium autologin (direct or through a proxy), 2FA, recovery codes, AuthMe/nLogin import, and bot protection with chat or dialog login screens.

<p align="center">
  <img src="assets/showcase/icon.png" alt="SirLogin icon" width="180" />
</p>

## Features

<p align="center">
  <img src="assets/showcase/showcase-1.png" alt="Supported platforms" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-2.png" alt="What players get" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-3.png" alt="Keep players safe" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-4.png" alt="Works with your setup" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-5.png" alt="Easy to manage" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-6.png" alt="Made for real servers" width="700" />
</p>

<p align="center">
  <img src="assets/showcase/showcase-7.png" alt="Simple setup" width="700" />
</p>

## Supported

- Folia, Canvas, Leaf, Purpur, Paper, Spigot, Bukkit
- Minecraft 1.21.11 and later
- Java 21+
- Proxy: Velocity or BungeeCord with IP forwarding on

Dialog login screens and premium UUIDs need Paper or Purpur. Direct premium autologin needs [PacketEvents](https://modrinth.com/plugin/packetevents) (2.15.1+) on an offline server.

## Setup

1. Put `SirLogin-1.2.jar` in the backend server's `plugins/` folder.
2. Set `online-mode=false` in `server.properties`.
3. Install PacketEvents for direct premium autologin (optional: SkinsRestorer, ViaVersion).
4. Start the server. The console prints a 6-digit setup code.
5. Join as an operator (or with `sirlogin.admin`) and type the code in chat, then choose the options (clickable buttons or `/loginadmin setup <option> <value>`):
   - `network`: `false` (direct) or `true` (through a proxy)
   - `mode`: `dialog` or `chat`
   - `timing`: `before-join` or `after-join`
   - `premium`: `true` or `false` (direct connections only)
   - `location`: `normal`, `always`, `return`
   - `session`: `0`, `60`, `1440`
   - `protection`: `relaxed`, `normal`, `strict`
   - `hide`: `true` or `false`
   - `confirm`: `finish` or `restart`

To skip the wizard, set `setup.completed: true` in `plugins/SirLogin/configuration.yml` and edit the config directly. `setup.require-code: false` skips the console code check during setup. `/loginadmin reload` reloads the config; changes to `database.yml` need a restart.

## Proxy setup

For servers behind Velocity or BungeeCord:

1. Enable IP forwarding on the proxy (Velocity modern forwarding or BungeeCord forwarding) and set `online-mode=false` on the backend.
2. Put `SirLogin-Velocity-1.2.jar` in Velocity's `plugins/` folder, or `SirLogin-Bungee-1.2.jar` in BungeeCord's `plugins/` folder.
3. Set `proxy.enabled: true` in the backend's `configuration.yml` (the setup wizard asks this first as `network`).
4. Put `SirLogin-1.2.jar` on every backend server.

The proxy checks each name against the Mojang API on pre-login and forces online mode for premium names or offline mode for others. If Mojang cannot be reached, the join is denied. Backends with `proxy.enabled` trust the forwarded premium UUID and turn off their own PacketEvents autologin.

## Commands

| Command | Description |
| --- | --- |
| `/register <password> <password>` | Create an account |
| `/login <password> [2FA code]` | Log in |
| `/changepassword <old> <new>` | Change your password |
| `/logout` | Log out |
| `/unregister <password>` | Delete your own account |
| `/2fa` | Start 2FA setup |
| `/2fa confirm <code>` | Enable 2FA |
| `/2fa off <code>` | Disable 2FA |
| `/recovery <password>` | Create a one-time recovery code |
| `/recover <code> <new password>` | Reset your password when locked out |
| `/premium <password>` | Turn on premium login (`premium.mode: opt-in`) |
| `/cracked [new password]` | Go back to password login (opt-in) |
| `/loginadmin <action>` (alias `/sirlogin`) | Admin actions below |

Admin actions: `reload`, `forcelogin <player>`, `forcelogout <player>`, `changepassword <player> <password>`, `register <player> <password>`, `unregister <player>`, `info <player>`, `setspawn`, `delspawn`, `import authme`, `alts <player>`, `unlock <ip>`, `cracked <player>`, `import nlogin [mysql]`.

### 2FA and recovery

`/2fa` gives you a click-to-copy authenticator key; `/2fa confirm <code>` turns on TOTP. With 2FA on, log in with `/login <password> <2FA code>` or enter the code in the login screen. `/recovery <password>` creates a click-to-copy one-time code that resets your password and clears 2FA with `/recover <code> <new password>`.

### Import

`/loginadmin import authme` imports AuthMe accounts (including bcrypt, SHA512 and `$AUTHME$` hashes) from `plugins/AuthMe/authme.db` and skips names that already exist. `/loginadmin import nlogin` imports nLogin (SQLite) or `import nlogin mysql`. Imported passwords are automatically rehashed to PBKDF2 when the player next logs in.

### Protection

`security.lockout` locks an IP after repeated wrong passwords or 2FA codes. `security.join-limit` limits joins per IP, joins globally, and concurrent players per IP. `security.hide-players`, `security.hide-inventory` (needs PacketEvents), and `security.hide-join-messages` keep locked players hidden until they log in. `captcha.enabled` and `security.name-pattern` add extra checks. The setup wizard sets these from a relaxed, normal, or strict preset.

Accounts are stored in `plugins/SirLogin/accounts.db` (SQLite) or MySQL via `database.yml`. Messages and options are in `configuration.yml`, `messages.yml`, and `database.yml`.

## Build

Requires Maven and JDK 21 or newer:

```sh
mvn clean package
cd bungee && mvn clean package
cd ../velocity && mvn clean package
```

Outputs: `target/SirLogin-1.2.jar`, `bungee/target/SirLogin-Bungee-1.2.jar`, `velocity/target/SirLogin-Velocity-1.2.jar`.