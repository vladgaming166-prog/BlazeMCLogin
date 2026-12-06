# BlazeMCLogin configuration

All files live in `plugins/BlazeMCLogin/`.

| File | Purpose |
| --- | --- |
| `config.yml` | Language (`ro` / `en` / `ro-ascii`), debug, proxy address, worker threads, chat/title reminders |
| `messages.yml` | Prefix and optional per-key overrides |
| `lang/messages-*.yml` | Full translations (edit these to customise a language) |
| `security.yml` | Brute-force, password policy, Argon2id, HMAC secrets |
| `database.yml` | SQLITE (default), MYSQL, MARIADB |
| `premium.yml` | Auto-login and HMAC bridge |
| `sessions.yml` | Reconnect sessions |
| `account-limits.yml` | Max accounts per IP, whitelist/blacklist |
| `login-restrictions.yml` | Pre-auth freeze and allowed commands |
| `login-spawn.yml` | Legacy pre-auth spawn (used only if Auth Lobby is unset) |
| `auth-lobby.yml` | Auth Lobby, optional Auth World, and Default Lobby destinations |
| `database/` | SQLite file |
| `backups/` | Automatic and `/bmlogin backup` copies |

## Language

```yaml
# config.yml
language: ro
```

Values:

- `ro` — Romanian with diacritics (default)
- `en` — English
- `ro-ascii` — Romanian without ă, â, î, ș, ț

`/bmlogin language <ro|en|ro-ascii>` writes the setting and reloads every player-facing string.

## Premium auto-login defaults

```yaml
premium:
  auto-login:
    enabled: true
    success-message: true
    require-verified-identity: true
    bypass-password: true
```

Success message (exact gradient):

```
&#00FB5C&lB&#17FB6B&ll&#2EFC7A&la&#46FC88&lz&#5DFC97&le&#74FDA6&lM&#8BFDB5&lC &#A2FEC4&lL&#B9FED3&lo&#D1FEE1&lg&#E8FFF0&li&#FFFFFF&ln &r&7∙ Logat automat cu premium!
```

## Auth Lobby

`auth-lobby.yml` is written by the `/bml` lobby commands and survives restarts. It is independent of SQLite/MySQL/MariaDB account data.

| Command | Permission | Effect |
| --- | --- | --- |
| `/bml setauthlobby` | `blazemclogin.lobby` | Save the player's world UUID, name, XYZ, yaw, and pitch as the Auth Lobby |
| `/bml setauthworld <world>` | `blazemclogin.lobby` | Optional dedicated world for unauthenticated players (must be loaded) |
| `/bml setauthworldspawn` | `blazemclogin.lobby` | Save the current position as the Auth World spawn |
| `/bml setdefaultlobbyworld <world>` | `blazemclogin.lobby` | Default lobby after login/register/premium (must be loaded) |
| `/bml setdefaultlobbyspawn` | `blazemclogin.lobby` | Save the current position as the Default Lobby spawn |

Teleport priority for unauthenticated players:

1. Auth World + Auth World spawn, if both are set
2. Auth World with the saved Auth Lobby coordinates and rotation
3. Auth Lobby from `/bml setauthlobby`
4. Legacy `login-spawn.yml` if enabled and that world is **not** the Default Lobby

The Default Lobby is never used as an authentication fallback.

First spawn is rewritten in `PlayerSpawnLocationEvent` so the client does not load the previous logout location or the normal lobby. Missing or unloaded Auth Lobby worlds leave the player frozen in place, log a severe error, and retry. They are never sent to the Default Lobby.

After a successful `/login`, `/register`, premium auto-login, session restore, or bypass, the player is teleported once to the Default Lobby spawn (or the Default Lobby world spawn). If no Default Lobby is configured, players who were sent to the Auth Lobby return to their original join location (or the first non-auth world spawn). Authenticated players are never sent back to the Auth Lobby.

World names for `setauthworld` and `setdefaultlobbyworld` tab-complete from loaded worlds.

## Secrets

`security.yml` `ip-hmac` / `session-hmac` and `premium.yml` `shared-secret` are generated on first start if empty. Keep the IP HMAC stable across backups so account limits still match after a restore.
