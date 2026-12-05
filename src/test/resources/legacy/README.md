# Legacy 6.x attachment fixture — `UltiMail-2.1.0.db`

This SQLite file is a real UltiMail database written **end-to-end by released 6.x software**.
`LegacyMailPaperIT` starts it under UltiTools-API 7.1.0 on real Paper 26.3 build 258 and checks
that every attachment field 6.x wrote reads back without loss (P1-3 of the PR #75 review).
Nothing under this directory is generated at test time; the IT only copies this file.

## How it was produced (2026-12-05, slot `uat-302185`)

- Server: Paper **1.21.11 build 132** (`c5eb079`), jar from
  `~/servers/fixtures/uat-template-paper-1.21.11-132/paper-1.21.11-132.jar`,
  SHA-256 `5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba`
- Framework: **UltiTools-API 6.5.0** (Maven Central), SHA-256
  `8226ac4e7c715d9101d00b9a779715218b8fa6125ddb58b7e20930cf9fc38c79`
- Module: **UltiMail 2.1.0** (released 6.x module), SHA-256
  `27fe88e27e9a5a855605353e13a9cebee27b7694c477ed0de3097a6bcb626350`
- Write probe: `MailLegacyProbe.jar` (this directory), SHA-256
  `e98d6feb1805e3ff5aa3670df8571afc2f5c16db8dc1fd6f5227f85376692be0`,
  source `MailLegacyProbe.java` beside it. The probe serialises the item set **through the 6.x
  module's own `MailService#serializeItems`** and inserts the mail rows **through the module's own
  6.x data operator**, so the bytes are exactly what a 6.x player's mail produces.

The server ran once, the probe logged `LEGACY_MAIL_WRITTEN id=legacy-mail-0001 payloadBytes=2538
stacks=6` plus a self-round-trip check, then shut the server down; the SQLite file was copied
after a clean shutdown (`probe.status` = `PASS`).

## Contents (checked with `sqlite3 -readonly`)

| id | receiver | items | commands |
|---|---|---|---|
| `legacy-mail-0001` | `LegacyReceiver` / `6f1e0a34-0c2e-5a11-9d7b-7c2f4a10b321` | 6 stacks (see below), Base64 payload 3429 chars | `["home","console:give %player% stone 1"]` |
| `legacy-mail-0002` | same | `NULL` | `NULL` |

Stack set in row 1: damaged Diamond Sword (display name + 2 lore lines + Sharpness III +
Unbreaking II + PDC string), Golden Apple ×7 (display name + PDC int), Written Book (title,
author, 2 pages), Cyan Shulker Box with CONTAINER contents (chest + stone×5) and PDC byte, an
**empty stack in the middle of the array**, and Dirt ×3. PDC namespace: `ultimaillegacyprobe:marker`.

## Regenerating

1. Copy `~/servers/fixtures/uat-template-paper-1.21.11-132` to a scratch dir.
2. Put `UltiTools-API-6.5.0.jar` in `plugins/`, released `UltiMail-2.1.0.jar` in
   `plugins/UltiTools/plugins/`, `MailLegacyProbe.jar` in `plugins/`.
3. `server.properties`: `online-mode=false`, a free port, `level-type=minecraft\:flat`.
4. `java -Xmx1024M -jar paper-1.21.11-132.jar --nogui < /dev/null` — the probe writes, verifies
   and stops the server; copy `plugins/UltiTools/sqliteDB/UltiMail.db` over this file.
