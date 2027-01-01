# SirLogin 1.2

Not compiled or tested against a server yet.

## Fixed
- A successful login reset the IP lockout, so an attacker with their own account could guess forever.
- Finishing setup gave OP to anyone with only `sirlogin.admin`.
- `/changepassword`, `/unregister` and `/recovery` allowed unlimited password guesses.
- A 2FA code could be used again within its time window.
- Premium joins overwrote the register IP and counted against the per-IP account limit.
- Locked players in vehicles could move; armor stands, signs, books, portals, projectiles, hunger and mob targeting were not blocked.
- Reloading account data mid-check could report "busy" for no reason.
- Two connections with one name could clash on the before-join screen.
- Every join asked Mojang again (rate limits caused kicks). Results are now cached for 10 minutes.
- Failed AuthMe imports told the sender nothing.

## Added
- Folia, Canvas and Leaf support (region schedulers, async teleport).
- New dialogs: info text, attempts left, stacked buttons, "Forgot password?" reset screen, change-password screen.
- Bare `/login`, `/register`, `/changepassword` reopen the screen.
- Countdown boss bar (`join.bossbar`).
- `/loginadmin alts <player>` and `/loginadmin unlock <ip>`.

## Added in this round
- Proxy lockdown: forwarded premium UUIDs are trusted only with Velocity modern forwarding, `proxy.allowed-addresses`, or `proxy.trust-forwarding: true` (BungeeCord users need one of the last two).
- nLogin import: `/loginadmin import nlogin` (SQLite) or `import nlogin mysql` (table `nlogin` in the same database). Bcrypt and salted SHA256/SHA512 hashes. Argon2, emails and 2FA are not imported.
- `premium.mode: opt-in` with `/premium` and `/cracked`. Opt-in players keep their offline UUID. Not available behind a proxy.
- Premium autologin for 26.4 (new X25519 login). Needs PacketEvents 2.15.1+.
- Captcha (`captcha.enabled`) and a username filter (`security.name-pattern`).
- AuthMe import now also reads bcrypt, SHA512 and `$AUTHME` suffixed hashes.

## Not in SirLogin (nLogin has some of these)
Email recovery, Discord/Telegram 2FA, security questions, several languages, AuthMe API for other plugins, PlaceholderAPI.

## Upgrading
New message keys fall back to the built-in text. Your `messages.yml` keeps its old `dialog-login` and `dialog-register` titles.
Dialog text fields cannot hide passwords; Minecraft has no masked input.
