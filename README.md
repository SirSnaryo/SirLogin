<p align="center">
  <img src="assets/icons/password-accounts.png" width="104" alt="">
</p>

<h1 align="center">SirLogin</h1>

<p align="center"><strong>Authentication plugin for offline-mode Minecraft servers.</strong></p>

Login plugin for offline-mode servers. Password accounts, premium autologin
(direct or through a proxy), 2FA, recovery codes, AuthMe and nLogin import, and
bot protection, with chat or dialog login screens.

[Download the latest release](https://github.com/SirSnaryo/SirLogin/releases/latest)
— `SirLogin-1.2.jar` for the backend, plus the BungeeCord and Velocity jars.

## What you get

<table>
  <tr>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/password-accounts.png" width="64" alt=""><br>
      <strong>Password accounts</strong><br>
      <sub><code>/register</code> and <code>/login</code>. PBKDF2 hashes, in SQLite or MySQL.</sub>
    </td>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/premium-autologin.png" width="64" alt=""><br>
      <strong>Premium autologin</strong><br>
      <sub>Real premium UUIDs, direct or through a proxy. Direct needs PacketEvents.</sub>
    </td>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/two-factor.png" width="64" alt=""><br>
      <strong>Two-factor</strong><br>
      <sub>TOTP through <code>/2fa</code>, with a click-to-copy authenticator key.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/recovery-codes.png" width="64" alt=""><br>
      <strong>Recovery codes</strong><br>
      <sub>A one-time code resets your password and clears 2FA through <code>/recover</code>.</sub>
    </td>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/authme-import.png" width="64" alt=""><br>
      <strong>Import</strong><br>
      <sub>AuthMe and nLogin accounts, rehashed to PBKDF2 on the next login.</sub>
    </td>
    <td align="center" width="33%" valign="top">
      <img src="assets/icons/bot-protection.png" width="64" alt=""><br>
      <strong>Bot protection</strong><br>
      <sub>Join limits, IP lockout and hidden players until they log in.</sub>
    </td>
  </tr>
</table>

## Supported

- **Minecraft:** 1.21.11, 26.1.1, 26.2, 26.3, 26.4
- **Java:** 21 or newer
- **Servers:** Paper, Purpur, Spigot, Bukkit, Folia, Canvas, Leaf
- **Proxies:** Velocity or BungeeCord, with IP forwarding on

<p align="center">
  <img src="assets/icons/servers.png" width="180" alt="">
</p>

Two things need more than the base server:

- Dialog login screens and premium UUIDs need Paper or Purpur.
- Direct premium autologin needs [PacketEvents](https://modrinth.com/plugin/packetevents)
  (2.15.1+) on an offline server. Behind a proxy, the proxy jar handles names
  instead.

SkinsRestorer and ViaVersion are optional.

## Setup

1. Put `SirLogin-1.2.jar` in the backend server's `plugins/` folder.
2. Set `online-mode=false` in `server.properties`.
3. Install PacketEvents if you want direct premium autologin.
4. Start the server. The console prints a 6-digit setup code.
5. Join as an operator (or with `sirlogin.admin`), type the code in chat, then
   answer the questions with the buttons or with
   `/loginadmin setup <option> <value>`:

| Option | Values | What it decides |
| --- | --- | --- |
| `network` | `false` direct, `true` through a proxy | Where players connect |
| `mode` | `dialog`, `chat` | Login screen style |
| `timing` | `before-join`, `after-join` | When the screen appears |
| `premium` | `true`, `false` | Premium autologin, direct connections only |
| `location` | `normal`, `always`, `return` | Where players wait until they log in |
| `session` | `0`, `60`, `1440` | Minutes before login is asked again, `0` for never |
| `protection` | `relaxed`, `normal`, `strict` | Join limits, lockout and hiding |
| `hide` | `true`, `false` | Hide locked players from everyone else |
| `confirm` | `finish`, `restart` | Finish setup or start over |

To skip the wizard, set `setup.completed: true` in
`plugins/SirLogin/configuration.yml` and edit the config directly.
`setup.require-code: false` skips the console code check. `/loginadmin reload`
reloads the config; changes to `database.yml` need a restart.

<p align="center">
  <img src="assets/icons/setup.png" width="180" alt="">
</p>

## Proxy setup

1. Turn on IP forwarding on the proxy (Velocity modern forwarding or BungeeCord
   forwarding) and set `online-mode=false` on the backend.
2. Put `SirLogin-Velocity-1.2.jar` in Velocity's `plugins/` folder, or
   `SirLogin-Bungee-1.2.jar` in BungeeCord's.
3. Set `proxy.enabled: true` in the backend's `configuration.yml`. The wizard
   asks this first as `network`.
4. Put `SirLogin-1.2.jar` on every backend server.

The proxy checks each name against the Mojang API on pre-login and forces online
mode for premium names, offline mode for the rest. If Mojang cannot be reached,
the join is denied. Backends with `proxy.enabled` trust the forwarded premium
UUID and turn off their own PacketEvents autologin. Forwarded UUIDs are only
trusted with Velocity modern forwarding, `proxy.allowed-addresses`, or
`proxy.trust-forwarding: true`.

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
| `/premium <password>` | Switch to premium login (`premium.mode: opt-in`) |
| `/cracked [new password]` | Go back to password login (opt-in) |
| `/loginadmin <action>` | Admin actions below, alias `/sirlogin` |

Admin actions: `reload`, `forcelogin <player>`, `forcelogout <player>`,
`changepassword <player> <password>`, `register <player> <password>`,
`unregister <player>`, `info <player>`, `setspawn`, `delspawn`,
`import authme`, `alts <player>`, `unlock <ip>`, `cracked <player>`,
`import nlogin [mysql]`.

### 2FA and recovery

`/2fa` gives you a click-to-copy authenticator key; `/2fa confirm <code>` turns
on TOTP. With 2FA on, log in with `/login <password> <2FA code>` or enter the
code in the login screen. `/recovery <password>` creates a click-to-copy
one-time code that resets your password and clears 2FA with
`/recover <code> <new password>`.

Dialog text fields cannot hide passwords; Minecraft has no masked input.

### Import

`/loginadmin import authme` reads bcrypt, SHA512 and `$AUTHME$` hashes from
`plugins/AuthMe/authme.db` and skips names that already exist.
`/loginadmin import nlogin` reads nLogin's SQLite database, or
`import nlogin mysql` its table. Imported passwords are rehashed to PBKDF2 when
the player next logs in.

### Protection

`security.lockout` locks an IP after repeated wrong passwords or 2FA codes.
`security.join-limit` caps joins per IP, joins globally, and concurrent players
per IP. `security.hide-players`, `security.hide-inventory` (needs PacketEvents)
and `security.hide-join-messages` keep locked players hidden until they log in.
`captcha.enabled` and `security.name-pattern` add extra checks. The setup wizard
sets these from a relaxed, normal or strict preset.

## Files

| File | What it holds |
| --- | --- |
| `plugins/SirLogin/accounts.db` | Accounts and sessions, SQLite |
| `database.yml` | Point this at MySQL instead, or at another SQLite path |
| `configuration.yml` | Every option, including the setup wizard's answers |
| `messages.yml` | Every message the plugin sends |

The `totp` and `recovery` columns are added automatically to existing databases.
New message keys fall back to the built-in text, so an old `messages.yml` keeps
working.


## Maven

You can use SirLogin as a dependency with [JitPack](https://jitpack.io/#SirSnaryo/SirLogin).

`xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.SirSnaryo</groupId>
  <artifactId>SirLogin</artifactId>
  <version>v1.2</version>
  <scope>provided</scope>
</dependency>
`
## Build

Requires Maven and JDK 21 or newer:

```sh
mvn clean package
cd bungee && mvn clean package
cd ../velocity && mvn clean package
```

Outputs: `target/SirLogin-1.2.jar`, `bungee/target/SirLogin-Bungee-1.2.jar`,
`velocity/target/SirLogin-Velocity-1.2.jar`.

## Notes

SirLogin does not do email recovery, Discord or Telegram 2FA, security questions, several languages,
a PlaceholderAPI expansion, or an AuthMe API for other plugins.