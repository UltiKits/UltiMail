# UltiMail — Feature Inventory

This document catalogues every operator- or player-visible function, command, content item and
configuration key in this repository, as read directly from source. It is an internal reference
for UAT execution and issue reconciliation — the public description of these features lives on
<https://doc.ultikits.com/>. Update this file in the same pull request as any feature change.

## Conventions

- **ID grammar:** `<repo-slug>.<area>.<action>`, dot-separated, every segment lowercase ASCII
  drawn from `[a-z0-9-]`. `<repo-slug>` is the repository name lowercased with no separators —
  `ultimail` here, `ultitools`, `ultichat`, `ultilogin`, and `ultitools-example` for
  `UltiTools-External-Example`. `<area>` is the feature section's slug. `<action>` is the verb.
  A `config` row is the one shape that exceeds three segments and is exempt from the
  lowercase-ASCII rule for its key-path suffix:
  `<repo-slug>.config.<file-stem>.<yml key path>`, the key path keeping its own dots and its own
  casing verbatim from the yml file — a config ID is a citation of the key, not a re-derived slug,
  so lowercasing it would make it un-greppable against its own source line. An ID changes only
  when the feature's identity changes, never on rewording. IDs are unique within a repository.
- **Kind**, exactly these eight values: `command`, `config`, `event`, `gui`, `scheduled`,
  `placeholder`, `persistence`, `gate`. Each maps one-to-one onto a reconciliation-table line.
  This module has one `scheduled` row (`@Scheduled` count is 1, confirmed below), no `gate` rows
  (`@ConditionalOnConfig` count is 0), and no `placeholder` rows (this module registers no
  PlaceholderAPI expansion and consumes none). The three rows under `## Lifecycle Hooks` are
  `event` rows with no `@EventHandler` site behind them: module load, `/ul reload` and
  `/upm uninstall` are framework-invoked lifecycle steps, not commands this repository maps or
  config reads, so `event` is the closest-fitting Kind.
- **Tier**, exactly three: `player`, `admin`, `internal`. Judged from what the feature is for, not
  from whether it carries a permission string. Class and mapping permissions are cumulative.
  `SendMailCommand` and `RecallCommand` require `ultimail.send` and `ultimail.recall` respectively.
  `MailCommand` declares permissions per mapping so recall works without `ultimail.use`.
  Both broadcast forms share one mapping and require `ultimail.use` + `ultimail.admin.sendall`.
- **Manual**, exactly three: `detailed`, `brief`, `none`.
- **Target**, exactly four: `player`, `console`, `both`, or `n/a` — the first three read straight
  off `@CmdTarget` for a `command` row; it is a property, not a tier. `n/a` is for every other
  Kind. `RecallCommand` carries no class-level `@CmdTarget` at all — Target is recorded `both` for
  its three rows, matching the framework default and confirmed by the class accepting a plain
  `CommandSender` (not `Player`) parameter.
- **Permission:** the required permission nodes, `none`, or `n/a`. A ` + ` between nodes means the
  sender needs every listed node. The value can have the suffix `(requireOp=true)` (preceded by one space) when the row's class-level
  `@CmdExecutor` carries that flag — none of this module's three `@CmdExecutor` classes sets
  `requireOp = true`, so no row below carries the suffix. `n/a` is for every Kind that is not
  `command`.
- **Source:** `ClassName#member` — the class and member that actually reads or applies the
  feature — for every Kind, `config` included: all 11 `config` rows below cite the reading
  member. This module's one configuration file (`mail.yml`) is a real
  `@ConfigEntity`/`@ConfigEntry`-bound class, so a config row's Source cites whichever class and
  method actually calls the generated getter — not the config class's own field declaration,
  which merely binds the key.
- **Row order:** by section, then by ID ascending within the section.
- **No manual prose:** no troubleshooting column, no explanatory paragraphs, no draft page text.
  A hazard noticed while reading becomes a negative checklist row, not a note here. Where a
  feature's actual runtime behaviour genuinely diverges from what its config comment or lang key
  describes (a declared-but-dead key, an unwired help line), that fact is itself part of "what the
  feature does" and is stated here as a plain, sourced observation, with the filed issue number,
  never as advice on how to fix it.

### Reconciliation command family

The canonical form for counting an annotation site across this repository's real sources:

```bash
find <repo-root> -path '*/src/main/java/*' -name '*.java' -not -path '*/target/*' \
  -not -path '*/.worktrees/*' -print0 | xargs -0 grep -nE '^[[:space:]]*@AnnotationName\b' | wc -l
```

This form defeats three measured traps, each of which produces a wrong-but-plausible number
rather than an error:

1. **Multi-root repositories** — UltiBot's sources live under `ultibot-api/`, `ultibot-core/`
   and `ultibot-v1_21_R1/`, so a naive `<repo>/src/main/java` glob returns 0 for it, silently.
   This module is a single-root Maven project, so this trap does not apply to it, but the robust
   `find` form is used regardless — the same command must work unmodified across all 18
   repositories.
2. **Git worktrees and build output** — UltiEconomy carries
   `.worktrees/economy-v2/src/main/java`, so a `find` without the `-not -path` exclusions above
   reports 48 `@CmdMapping` sites where the real number is 24. This module carries no worktree
   directory.
3. **Javadoc and string literals** — requiring the annotation to start its own line (the
   `^[[:space:]]*@` anchor) is what defeats a javadoc mention or a warning-message string literal
   that merely contains the annotation's name as text. This module's naive and line-start counts are
   identical for every annotation kind measured below — no javadoc or string-literal false
   positive exists in this module's source — but the anchored form is still the one used, so the
   same command is trustworthy unmodified against every repository in the fan-out.

**Positive control:** the `find | xargs | wc -l` command above, with `@CmdMapping` in place of
`@AnnotationName`, counts 15 mappings (12 in `MailCommand`, one in `RecallCommand`, and two in
`SendMailCommand`). The same command counts `@CmdExecutor` = 3,
`@EventListener` = 3 (classes), `@EventHandler` = 3 (handler methods), `@Scheduled` = 1,
`@ConditionalOnConfig` = 0, `@ConfigEntity` = 1 (class), `@ConfigEntry` = 11, `@Table` = 1
(`MailData`) — confirmed against the current production source files, not by trusting the count
alone. The twelve mappings in `MailCommand.java` are `recall <message...>`,
`read`, `sentgui`, `inbox`, `sent`, `read <index>`, `claim <index>`, `delete <index>`, `delall`,
`delread`, `sendall <content...>` and bare `""`. The 18 command rows cover 15 mappings.
The `/mail recall` and `/callback` mappings share the same three feature rows: help, default
message and custom message. Each route offers all three forms. Two free-text mappings each
serve two rows because a final flag word selects the attachment path (UltiTools-API 6.3.0 Phase 19, maintainer ruling of 2026-10-14; `TrailingFlag`):
`sendall <content...>` serves `ultimail.mail.broadcast` and `ultimail.mail.broadcast-with-items` (final word
`items`), and `SendMailCommand`'s `<player> <subject...>` serves `ultimail.sendmail.text` and
`ultimail.sendmail.attach` (final word `attach`). The Scheduled section carries one row against
`@Scheduled` = 1: opt-in expiry added for `UltiKits/UltiMail#34`, using a new disabled-by-default
key instead of the removed `mail-expire-days` (`UltiKits/UltiMail#23`).

## Mail

`MailCommand` registers `mail` and `inbox`. The eleven player-only mappings below require
`ultimail.use`. Broadcast requires both `ultimail.admin.sendall` on the mapping and
`ultimail.use` in the handler.
The twelfth mapping accepts players and console. Its usage appears in the separate recall help.

**Deletion during reward delivery (#114).** The commands check unclaimed items first.
`/mail delete` returns `mail.delete.claim_first` for those mails. Both `/mail delall` and
`/mail delread` skip them without counting a failure. For otherwise eligible mail reserved
for deferred command delivery or rollback, single deletion returns `mail.delete.not_recorded`
and both batches count the mail as not recorded. A deletion retry through the API uses the
current command mail from storage so it preserves a completed rollback.

Inbox entries and the claim and delete hints show mail numbers as plain digits (for example, `1000`) so players can copy them into commands.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.mail.broadcast | Send a text-only mail to every other offline/online player at once (admin), with the subject `mail.sendall.subject` in the sender's language, progress-reported every 50 recipients, running asynchronously; if there are no other players, report that mail was not sent. A broadcast that a server stop or a storage failure ends early does not continue later; the server log says how many mails are stored and, if there are any, lists the UUIDs of the players without one (`UltiKits/UltiMail#143`) | command | `/mail sendall <content>` (several words allowed) | ultimail.use + ultimail.admin.sendall | player | admin | brief | MailCommand#sendAllFreeText → #sendAll |
| ultimail.mail.broadcast-with-items | Broadcast mail with attached items selected via `AttachmentSelectorPage`; each recipient gets their own clone. If there are no other players, report that mail was not sent and return the unchanged selection to the sender, dropping overflow at their feet (`ultimail.mail.returned-items`). The first mail is stored on the server thread before the selection is taken, and a worker stores the others. If the items cannot be attached or storage rejects the first mail, the selection is returned at once, so a stop or a disconnect finds it either in a stored mail or with the sender (`UltiKits/UltiMail#143`). A broadcast that ends early after that returns nothing and is logged as in `ultimail.mail.broadcast`. If storage cannot confirm whether a mail was stored, the broadcast stops and returns nothing. The server log records that mail's ID and Base64 items: they belong to the sender if no mail was confirmed before it, otherwise to that mail's recipient (`UltiKits/UltiMail#126`). Protect this log like mailbox data | command | `/mail sendall <content> items` (several words allowed; the final word `items` selects this path) | ultimail.use + ultimail.admin.sendall | player | admin | brief | MailCommand#sendAllFreeText → #sendAllWithItems |
| ultimail.mail.claim | Claim the item attachments of a specific inbox mail by its listed index, refusing if already claimed, has no items, or the player's inventory lacks enough empty slots. The claim is recorded before the items are handed over; a claim the storage cannot record is refused with `Your claim could not be recorded, so nothing was given. Please try again.` (red), nothing is given, and the mail stays claimable. A mail that was removed from storage after the reader loaded it is such a failure too, on every storage type (`UltiKits/UltiMail#44`). The claim has its own transaction, on JSON too, so an error before the commit means that it was not recorded. If only the commit reports an error, SQLite and JSON look the mail up; MySQL can still record the claim later, so nothing is handed over and the server log records the mail ID, the player and the Base64 items. Every claim that hands its items over is logged with the mail ID and the player. The claim is written only while the stored mail is still unclaimed, so a mail loaded earlier or a claim made at the same moment on another server that shares the database gives nothing more. Restore logged items only once per mail, even if they were logged several times, and only if the mail is marked as claimed or no longer exists, and no such line exists for it on any server that shares the database: a mail with unclaimed items cannot be deleted by its receiver. If handing over fails after the claim was recorded, the items are logged too and the claim cannot be repeated. A player who is no longer connected claims nothing (`UltiKits/UltiMail#128`). The command and the inbox check for empty slots first. A plugin that calls `MailService#claimAttachment` or `#claimItems` directly gets no such check: what does not fit is stored in the player's mailbox at once, as `ultimail.mail.returned-items` describes, the result is still `CLAIMED` and names every item of the mail. Protect this log like mailbox data | command | `/mail claim <index>` | ultimail.use | player | player | brief | MailCommand#claim |
| ultimail.mail.delete | Delete (permanently for system mail, which includes recall mail and the `SYSTEM` sender that recall mail was stored with up to 4.0.0, `UltiKits/UltiMail#137`) a specific inbox mail by its listed index; refuses if it has unclaimed item attachments. The service also refuses direct deletion of unclaimed system rewards through `recordDeletion` and `deleteMail`. A deletion the storage cannot record is logged (`mail.log.update_failed`), the mail stays, and the player is told `mail.delete.not_recorded` instead of `mail.delete.success` (UltiKits/UltiMail#38); a write that matches no stored row, because another writer removed the mail between the inbox read and the write, is a failure here too (`UltiKits/UltiMail#44`) | command | `/mail delete <index>` | ultimail.use | player | player | brief | MailCommand#delete |
| ultimail.mail.delete-all | Delete (permanently for system mail) every inbox mail with no unclaimed items, reporting the count deleted and, if any, the count kept because their attachments are unclaimed; a mail whose deletion the storage cannot record stays and is counted in a second, red `mail.delete.batch_not_recorded` line, and the command carries on with the rest (UltiKits/UltiMail#38); a write that matches no stored row counts as not recorded too (`UltiKits/UltiMail#44`) | command | `/mail delall` | ultimail.use | player | player | brief | MailCommand#deleteAll |
| ultimail.mail.delete-read | Delete (permanently for system mail) every READ inbox mail with no unclaimed items, reporting the count deleted and, if any, the count of read mails kept because their attachments are unclaimed; a mail whose deletion the storage cannot record stays and is counted in a second, red `mail.delete.batch_not_recorded` line, and the command carries on with the rest (UltiKits/UltiMail#38); a write that matches no stored row counts as not recorded too (`UltiKits/UltiMail#44`) | command | `/mail delread` | ultimail.use | player | player | brief | MailCommand#deleteRead |
| ultimail.mail.help | Print mailbox usage including `sentgui` (UltiKits/UltiMail#21), each line a `mail.help.*` message-catalogue entry rendered in the viewer's language with the command part coloured and written once; the `sendall` line is shown only to a sender holding `ultimail.admin.sendall` | command | bare `/mail` | ultimail.use | player | player | none | MailCommand#handleHelp |
| ultimail.mail.inbox | List every non-deleted received mail as text, newest first, each line showing read/claim status, subject, and sender. Run this before numeric read, claim or delete. Numbers identify the same messages until the next listing or disconnect. A missing listing or message prompts the player to run `/mail inbox` again | command | `/mail inbox` | ultimail.use | player | player | brief | MailCommand#inbox |
| ultimail.mail.read-detail | Open a specific inbox mail's full detail view by its listed index: sender, subject, timestamp, content, and (if applicable) claim-hint or already-claimed status. When the reader triggers attached commands, the body appears immediately. On the next tick the claim and delete hints use the latest inbox listing, or point back to the inbox if the message disappeared. The command marks the mail read and executes any attached commands that have not run yet, at most once: the executed marker is written before any command runs, and when it cannot be written, including when the mail is no longer stored (`UltiKits/UltiMail#44`), none runs and the reader is told `This mail's attached commands could not be recorded as run, so none of them ran. Read the mail again to retry.` (red); a command that throws, or that the server reports as not run (an unknown command, or one whose handler reported failure), is logged at WARNING naming the mail and the command, is not run again, and does not stop the commands after it. An error before the commit means that the marker was not recorded. If only the commit reports an error, SQLite and JSON look the mail up; MySQL can still record the marker later, so nothing runs and the server log records the mail ID, the player and all attached commands. Commands that ran are logged as a count with the mail ID and the player; if some did not run, that line points to the warnings above it, which name them. Run all logged commands by hand only once per mail, even if they were logged several times, and only if the mail is marked as executed or no longer exists, and no such line exists for it on any server that shares the database. The marker is written only while the stored mail is still not executed, and marking a mail as read changes only its read mark, so a mail loaded earlier does not run its commands again (`UltiKits/UltiMail#129`). **Commands in the log:** a command that failed was already logged in full. New is the list of all attached commands after an unconfirmed MySQL commit, as stored, with `%player%` not replaced. Commands can contain private text from the plugin or administrator who attached them, so protect this log like mailbox data | command | `/mail read <index>` | ultimail.use | player | player | brief | MailCommand#readByIndex |
| ultimail.mail.read-gui | Open the paginated inbox GUI (`MailboxGUI`) | command | `/mail read` | ultimail.use | player | player | brief | MailCommand#openInboxGUI |
| ultimail.mail.sent | List every non-deleted sent mail as text, newest first, each line showing read status (by receiver), subject, and receiver | command | `/mail sent` | ultimail.use | player | player | brief | MailCommand#sent |
| ultimail.mail.sentbox-gui | Open the paginated sentbox GUI (`SentboxGUI`) | command | `/mail sentgui` | ultimail.use | player | player | brief | MailCommand#openSentboxGUI |

For ordinary mail, `MailService.recordDeletion` returns false and `deleteMail` leaves the inbox
unchanged if the recipient has unclaimed items. If the sender and recipient are different players,
the sender can still delete their sent copy.
For self-sent mail, both copies stay visible until the player claims the items.

## Recall

UltiMail leaves `/recall` to UltiEssentials. `MailCommand#recall` maps `recall <message...>`
under `/mail` (also `/inbox`). `RecallCommand` independently registers only `/callback` with
`<message...>`. Both accept players and console, require `ultimail.recall` and share the
same send handler. For `/callback help`, UltiTools 7.8.0 adds a literal `help` to the command tree
and calls `RecallCommand#handleHelp`. For `/mail recall help`, `MailCommand#recall` recognizes
`help` as the only message word and shows usage. Sending also requires OP or
`ultimail.recall.admin`. Online status is captured when the command runs. UUID letter case does not affect
online checks or recipient deduplication.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.recall.help | Print usage for the requested route (`/mail recall` or `/callback`) from the message catalogue (`mail.help.recall.header`, `mail.help.recall.default`, `mail.help.recall.custom`; UltiKits/UltiMail#22) | command | `/mail recall help` or `/callback help` | ultimail.recall | both | admin | none | RecallCommand#showRecallHelp |
| ultimail.recall.send-custom | Send in-game mail once to each offline player with a Bukkit name or a UUID listed as a recipient in stored mail. Players online at invocation count toward known players but receive nothing. Requires OP or `ultimail.recall.admin` in addition to `ultimail.recall`. A custom message replaces only the body and keeps the `recall.subject` subject. The mail has no sender UUID, so its row goes when the recipient deletes it (`UltiKits/UltiMail#137`). | command | `/mail recall <message...>` or `/callback <message...>` (the rest of the line, any number of words) | ultimail.recall | both | admin | detailed | RecallCommand#sendRecallWithMessage |
| ultimail.recall.send-default | Send the configured default recall message (same delivery and permission rules as the custom-message form) | command | `/mail recall` or `/callback` | ultimail.recall | both | admin | brief | RecallCommand#sendRecallWithMessage |

## Send Mail

`SendMailCommand` — class-level `@CmdExecutor(alias = {"sendmail", "sm"}, permission =
"ultimail.send", description = "mail.command.sendmail.description")` (a message-catalogue key the
framework resolves in the viewer's language), `@CmdTarget(PLAYER)`. Two `@CmdMapping` sites.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.sendmail.attach | Send mail with an attachment. `/sendmail <player> <subject> attach` opens the page of `ultimail.gui.compose`: a sender holding `ultimail.admin.multiattach` picks the items in the `AttachmentSelectorPage` first, and an ordinary sender's main-hand stack moves to the page at once (an empty hand is refused with `mail.send.no_item_in_hand`). The rest of this row describes the chat version, `/sendmail --chat <player> <subject> attach`: a sender holding `ultimail.admin.multiattach` gets the multi-item `AttachmentSelectorPage`; an ordinary sender attaches only their main-hand item (removed from their hand once the receiver is found, just before the content prompt begins). The receiver is looked up first, as `ultimail.sendmail.text` describes. If the main-hand item changed while that took time, nothing is taken and the sender sees `mail.send.item_changed` (red; `UltiKits/UltiMail#136`). The attachment is handed back whenever the content prompt ends without the mail being sent, and the return does not depend on WHY it ended: it runs from Bukkit's conversation-abandonment hook, which every termination route reaches — typing `cancel` in any capitalisation, the 120-second inactivity timeout, the sender disconnecting, and another plugin calling `Conversation#abandon()`. On MySQL, attachments exceeding 65,535 bytes after Base64 encoding with line breaks are refused before insertion, including broadcasts and API sends. A send the service refuses hands it back the same way, including one that storage rejected (`mail.sendall.storage_failed`). If storage reports an error after the write, the module looks the mail up by its ID: a stored mail counts as sent and keeps the items. If the result cannot be confirmed, nothing is returned, the sender sees `mail.send.storage_unknown` with the mail ID, and the server log records the ID and the encoded items (`UltiKits/UltiMail#124`). The items are logged before the lookup, and the result of the lookup after it. Sending waits for storage on the main thread, so a sender whose connection times out during a long outage can miss that message; the log still has the ID and the items. On MySQL a missing mail stays unconfirmed, because the server can still finish the write later. The return runs at most once per conversation (Bukkit's own `abandoned` guard), and what the sender's inventory can no longer hold is dropped at their feet, or kept in their mailbox if it cannot be dropped (`ultimail.mail.returned-items`). What routes an item to that return is the conversation's custody of it, which only a stored mail or an unconfirmed write clears — not a cancellation verdict | command | `/sendmail <player> <subject> attach` or `/sendmail --chat <player> <subject> attach` (alias `/sm`; several subject words allowed; the final word `attach` selects this path) | ultimail.send | player | player | detailed | SendMailCommand#sendMailFreeText → #compose or #sendMailWithItems |
| ultimail.sendmail.help | Print `/sendmail` usage (five `mail.help.sendmail.*` message-catalogue lines plus a cancel hint), fully via the framework `Messages` API | command | `/sendmail help`, or `/sendmail --chat` with no subject | ultimail.send | player | player | none | SendMailCommand#handleHelp |
| ultimail.sendmail.text | Send a text-only mail. `/sendmail <player> <subject>` opens the page of `ultimail.gui.compose` with both filled in, and chat shows `mail.compose.chat_hint`, which puts the matching `/sendmail --chat` command in the chat box when clicked. The module offers it every time, because a server behind a proxy or a version translator cannot tell whether a client shows windows. With `--chat` the content is collected via a modal chat conversation (120s timeout, `cancel` to abort) started after the receiver is found. An online or cached name is handled at once; any other name is looked up on a worker thread, because that can wait for the network. The sender sees `mail.send.looking_up` (gray), and the sends of one player continue in the order they were made. A player who never joined is refused with `mail.send.player_not_found` and a failed lookup with `mail.send.lookup_failed`, both before the prompt starts. If the sender leaves during the lookup, the send ends and nothing was taken (`UltiKits/UltiMail#136`) | command | `/sendmail <player> <subject>` or `/sendmail --chat <player> <subject>` (alias `/sm`; several subject words allowed) | ultimail.send | player | player | brief | SendMailCommand#sendMailFreeText → #compose or #sendMail |

## Notifications and Integration

The reconciliation command above (`find | xargs | wc -l`) counts three `@EventListener` classes
and three `@EventHandler` methods. `MailNotifyListener` checks for unread mail when a player joins.
`AttachmentSelectorQuitListener` settles all of the player's pending attachment selectors during the quit event
so unconfirmed items can be returned before the player is saved.
`MailCommandListener` waits for Paper's `ServerTickEndEvent` on the tick after a mailbox click.
Paper processes connections before this event. If Paper reports the reader disconnected at tick end, neither
console nor player commands run and a successful marker reset allows a retry after reconnecting (#108).
If the channel closes after Paper checks the connection, the tick-end reader check may still
report a connected player. In that case the commands can run and the marker stays set.

`UltiMailGameMailService` is this module's
`GameMailService` implementation, a framework-defined pluggable cross-module API — reachable by
any other module or the framework holding a `GameMailService` reference, not only through this
module's own commands.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.attachment.gui-guard | The framework declarative page owns the attachment GUI's input decisions (7.x; the 6.x `AttachmentGUIListener` and its open-page tracking are gone). Items reach the content area three ways: a plain pick-up-and-place click; a shift-click from the player's own inventory, which the framework moves onto matching stacks in the content area first and then into the first free content slot (the server's own shift-click stays cancelled, so a stack can never merge into a toolbar icon); and a drag that stays within the content area. The framework cancels a drag that covers both the content area and the player's own inventory. Once the page holds as many attachments as it accepts (`max-items`), any placement is refused by `AttachmentSelectorPage#limitPlacements` with `mail.gui.selector.limit` and the stack stays where it was (`UltiKits/UltiMail#32`). A drag touching the toolbar row is cancelled by the framework. Items can be removed by a plain click or a shift-click. A click outside the window with an item on the cursor is cancelled, so nothing is thrown on the ground while the selector is open. While the screen is open the framework's container is the items' store; when the screen ends the page commits its contents to the module once (`settle`), and every un-confirmed, un-kept item goes back to the owner (anything the inventory no longer holds is dropped at their feet, see `ultimail.mail.returned-items`) | event | interact with an open `AttachmentSelectorPage` | n/a | n/a | internal | brief | AttachmentSelectorPage#limitPlacements, AttachmentSelectorPage#settle, AttachmentSelectorPage#onGuiClose |
| ultimail.mail.returned-items | Items this module gives to a player (an unsent attachment, the contents of the selector, a refunded broadcast, a claimed attachment) go into the inventory at once. What does not fit of a claimed attachment is kept as a mail and not dropped. What does not fit of the others is dropped where the player stands on a later tick; with UltiTools-API 7.10.1 or later only that player can pick it up. If the player has left by then, or the module stops while the sender types the mail's text, it is kept as a mail instead; what an open selector holds is still dropped when the module stops. A cancelled drop is kept the same way: the items are stored as an unread mail `Returned items` from `System` in the player's own mailbox, and a player who is online sees `mail.returned.kept` (yellow) with the number of stacks. Items that exceed 36 stacks, `max-items` or the MySQL size limit are split over several mails. If storage rejects the mail or no mail can be made, the items are dropped at once, only that player can pick them up, and the server log says so. If that drop is refused too, the server log records the Base64 items for manual recovery and the player sees `mail.returned.failed` (red) with the mail ID. If storage cannot confirm the mail, nothing is dropped, because the mail may exist: the log records the mail ID and the items, and the player sees `mail.returned.failed`. Protect this log like mailbox data (`UltiKits/UltiMail#135`) | event | end a send with a full inventory while drops are cancelled, leave with a full inventory while the module holds items, or let a plugin call `MailService#claimAttachment` for a player with a full inventory | n/a | n/a | player | detailed | MailService#giveBack, MailService#claimAttachment, ItemReturns |
| ultimail.integration.game-mail-service | Framework-pluggable `GameMailService` implementation (priority 100) letting another module send game mail, send system mail, or query unread count through `MailService` without depending on this module's command classes directly; its own `notifyNewMail(Player)` sends the `mail.notify.unread` message-catalogue entry with the unread count, in the viewer's language (UltiKits/UltiMail#21). Its send methods return false when the mail was not stored and throw `DataAccessException` when delivery could not be confirmed. A receiver who is neither online nor cached is looked up on the calling thread, which can wait for the network | event | any other module or the framework calling a held `GameMailService` reference | n/a | n/a | internal | brief | UltiMailGameMailService#sendMail, UltiMailGameMailService#notifyNewMail |
| ultimail.integration.commands | MySQL accepts up to 65,535 UTF-8 bytes of Gson command JSON. Larger arrays return false before insertion. Integrations retain responsibility for removed items. False means the mail was not stored. A `DataAccessException` means delivery could not be confirmed, so check the mail named in the server log before refunding or retrying. | event | Direct six-argument `sendMail` call | n/a | n/a | internal | brief | MailService#sendMail |
| ultimail.notify.on-join | After a join, if `notify-on-join` and the player has unread mail, send a clickable chat notification once `notify-delay` has passed and the player has taken a first step to another block that no plugin refused. Login plugins keep a player who has not logged in from walking, so the notification follows the login with any of them; a player who does not walk does not get it: the `mail.notify.new_mail` catalogue entry with the unread count in its `<count>` argument, then `mail.notify.click_to_view` (which carries its own brackets) as the clickable part, click-to-run `/mail read`, hover text `mail.notify.hover_text`; all rendered as MiniMessage in the viewer's language (UltiKits/UltiMail#24) | event | join the server with at least one unread mail, `notify-on-join: true` (shipped default) | n/a | n/a | player | detailed | MailNotifyListener#onPlayerJoin |

## GUI

The classes below are excluded from this module's JaCoCo `check` gate.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.gui.attachment-selector | 45 editable slots. The bottom row has Cancel (barrier, 45), a live stack count and effective limit (at most 45) (paper, 49), Confirm selection (emerald, 53) and six locked gray panes. Only ordinary left and right clicks activate either button. Each occupied slot counts once. The paper warns how many excess stacks would be returned. Opened from the write page, it starts with the items attached already, and both buttons and Esc lead back to that page with the typed text: confirming attaches the selection, everything else returns the items to the player. Without `ultimail.admin.multiattach` it accepts one stack. Opened by `/sendmail --chat`, confirming an empty selection starts the text prompt; for a broadcast it sends the broadcast without attachments. A placement beyond `max-items` is refused AT PLACEMENT TIME by the page's transfer policy with the `mail.gui.selector.limit` notice (yellow), so the excess stack never leaves the player's inventory; taking items back out is never capped. Confirming while the container still holds more than `max-items` (items placed before the cap changed) returns the excess to the player and truncates the selection; cancelling or closing without confirming returns every placed item. Only the current page accepts button clicks. The quit listener settles all pending pages, including displaced pages awaiting close, inside the quit event before the player is saved. Each page returns unconfirmed items from the committed snapshot or live container once. A late close cannot return them again or unregister a replacement. A server stop does not use the quit path: the module unloads first and returns the items then (see `ultimail.lifecycle.unload`). If the confirm callback fails, the kept items are handed back before the failure propagates. Whatever the player's inventory no longer has room for is dropped at their feet, or kept in their mailbox if it cannot be dropped (`ultimail.mail.returned-items`) | gui | opened by `ultimail.mail.broadcast-with-items`, `ultimail.sendmail.attach` (admin branch) or the attachment button of `ultimail.gui.compose` | n/a | n/a | player | detailed | AttachmentSelectorPage#build, AttachmentSelectorPage#finish, AttachmentSelectorQuitListener#onPlayerQuit |
| ultimail.gui.compose | One page for the receiver, the subject and the message, with a button for attachments. Send checks for blank fields, then uses the same lookup and the same service call as the chat version, so cooldown, lengths and storage answers are the same. A refusal is shown on the page and keeps the text and the items. The page holds the attached items: Esc, Leave, disconnecting, dying, another `/sendmail`, losing `ultimail.send` or unloading the module returns them once (`ultimail.mail.returned-items`) and, except on a disconnect, says `mail.send.cancelled`. On a disconnect they are back before the player is saved. A stored mail keeps them, and so does a write the storage cannot confirm. The typed text is not kept after the page closes. Opened from the inbox, a sent mail leads back to it | gui | bare `/sendmail`, `ultimail.sendmail.text`, `ultimail.sendmail.attach`, or Write mail and Reply in `ultimail.gui.mailbox` | ultimail.send | player | player | detailed | ComposePage#act, ComposePage#finish, ComposePage#settleOnQuit |
| ultimail.gui.mailbox | The panel shows an unread total and full-width rows with one sender column per page, widened for names longer than seven characters. Seven messages per page above a Write mail button, or eight without `ultimail.send`, with read status, subject, sender and pending attachment marker. Hover for full subject, name, time and preview. Long messages and item lists have page controls. Opening the full message in a dialog marks it read and executes attached commands that have not run yet (at most once, as `ultimail.mail.read-detail` describes, except that from this GUI the commands run on the next server tick, after the click has been handled, in their written order, so an attached command can replace the dialog, `UltiKits/UltiMail#43`; if expiry is rechecking the mail and the click cannot reserve it, the reader sees `mail.commands.not_recorded` and can read it again to retry. Otherwise the executed marker is written inside the click before scheduling; if Paper reports the clicking session disconnected at dispatch, even when the same account reconnects, no command runs. Only the executed marker is reset, preserving changes by external writers such as deletion. After a confirmed reset, the WARNING reports a receiver deletion or, for mail still in the inbox, a retry on the next read. A failed reset logs an ERROR without promising a retry. If the confirmation read fails, the ERROR says the reset could not be confirmed, `UltiKits/UltiMail#78`. If the server stops before the commands start, none runs: the executed marker is cleared, so they run at the next read, and an INFO line says so. If the marker cannot be cleared, or the receiver has deleted the mail since, an ERROR line records the mail ID, the player and the commands. It warns that MySQL can finish the write late and says to run them by hand only if the mail, looked up again once the database has recovered, is marked as executed, deleted by its receiver or gone, and no log line says how many of them ran (`UltiKits/UltiMail#131`). A crash or a killed server can still lose commands that had not started). Reply opens `ultimail.gui.compose` with the sender and `Re: <subject>` filled in; it needs `ultimail.send` and a mail from a player. Delete asks first and follows `/mail delete`: with unclaimed attachments it says to claim them first and offers no deletion, and the state is read again at the click. Only Claim attachments requests delivery after a fresh permission, visibility and space check. Back returns to the original page. A missing mail triggers a warning and refresh. A claim the storage cannot record is answered with `Your claim could not be recorded, so nothing was given. Please try again.` and nothing is given | gui | `ultimail.mail.read-gui` | n/a | n/a | player | detailed | MailboxGUI#list, MailboxGUI#handleMailClick, MailboxGUI#deletePrompt, MailboxGUI#erase |
| ultimail.gui.sentbox | The panel shows a full-width card for a single message and compact rows for multiple messages with one recipient column per page, widened for names longer than seven characters. Eight sent messages per panel or plain dialog page with receiver, status, subject and pending attachment marker. Hover for full subject, name, time and preview. Long messages and item lists have page controls. The paper view shows the recipient, full body and attachment details without changing state or executing commands | gui | `ultimail.mail.sentbox-gui` | n/a | n/a | player | brief | MailboxGUI#list, MailboxGUI#handleMailClick |

## Lifecycle Hooks

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.lifecycle.compatibility-refuse | At the start of `registerSelf()`, an UltiTools older than 7.17 returns false before activation: no module commands, listeners, tasks or GUI entry points are registered. Logs the `mail.startup.framework_required` catalogue line with the versions substituted; the Minecraft version no longer gates (the server floor is `plugin.yml`'s `api-version`). The framework may scan/construct beans and load configuration before this hook; none of those paths executes the affected GUI call. | event | start with UltiTools 7.7.x | n/a | n/a | admin | detailed | UltiMail#registerSelf, StartupCompatibility#evaluate |
| ultimail.lifecycle.compatibility-allow | UltiTools 7.17 or newer (including `7.17.0-SNAPSHOT`, which counts as its numeric version) activates the module. An unreadable framework version logs the `mail.startup.version_unknown` catalogue line and continues; successful enable logs the `mail.log.enabled` catalogue line. | event | start with UltiTools 7.17.x | n/a | n/a | admin | detailed | UltiMail#registerSelf, StartupCompatibility#evaluate |

As of UltiTools 6.3.0 `UltiToolsPlugin#unregisterSelf()` and `UltiToolsPlugin#reloadSelf()` are
`final` framework template methods. Before `UltiKits/UltiMail#20` this module overrode both
directly, completely replacing the framework's own steps, and each override only logged a line;
both were deleted rather than renamed. On 7.x `onUnregister()` does nothing for open selectors: the framework ends the module's UI sessions
*before* the hook runs and the attachment selector's screen settlement returns what it holds to
its owner, so the 6.x unload sweep of open selectors (`UltiKits/UltiMail#27`) is gone — see
`ultimail.lifecycle.unload`. The module also has an `onReload()` hook, added for
`UltiKits/UltiMail#23`, which repeats the removed-key warning — see
`ultimail.lifecycle.removed-key-warning`. `/ul reload UltiMail` (and `/ul reload`, which reloads
every module) runs the framework's own reload steps — config reload, language refresh,
`@ConditionalOnConfig` drift report, and the framework's per-module `Module 'UltiMail' reloaded.`
INFO line — and then that hook.
`ultimail.lifecycle.reload` records what that changes for an operator: `ConfigManager#reloadConfigs`
re-initialises, in place, the same `MailConfig` instance the container injected into `MailService`,
`MailNotifyListener` and `RecallCommand`, and each of them calls its getters at call time.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.lifecycle.config-text-language | 7.x replaced the 6.x text write-back: the four text settings of `config/mail.yml` (`messages.mail-received`, `recall.server-name`, `recall.subject`, `recall.content`) are NOT rewritten at start or reload. A setting whose value still equals a shipped built-in default (byte for byte, matched by `BuiltInTexts`) is recognised as built-in text and its player-visible form is rendered from the message catalogue in the viewer's language; where no viewer locale exists the channels split — the recall texts (offline recall mail, with the server name and sender name they carry) follow the SERVER's configured language (`language` when forced, otherwise `fallback-language`), restoring 6.x parity where the mail.yml recall text was materialised in the server language (`UltiKits/UltiMail#75` UAT b2) — while other viewer-less output (console lines, a cross-module offline notification) keeps the framework's viewer-less resolution, the fallback language; any other value is the operator's own text, used verbatim with `&` colour codes and the `{SERVER}`/`{SENDER}`/`{PLAYER}` placeholders filled in a single pass. The shipped defaults are the markers of the values 6.x wrote into operators' files, which is how an untouched 6.x setting keeps following the language without a file write | event | automatic, on every read of a text setting | n/a | n/a | admin | brief | BuiltInTexts, RecallCommand#text, RecallCommand#serverNameText, MailService#notifyReceiver |
| ultimail.lifecycle.reload | `/ul reload UltiMail` re-reads `config/mail.yml` into the running module, so an edited value such as `max-subject-length` applies to the next mail submitted without a restart; this module's own reload work is the removed-key warning (`ultimail.lifecycle.removed-key-warning`), and it prints no reload line of its own. Before `UltiKits/UltiMail#20` the module's reload override replaced the framework's reload and only logged, so an edit took effect only after a restart | event | `/ul reload UltiMail` (framework calls `reloadSelf()`, which reloads configuration, refreshes language, reports `@ConditionalOnConfig` drift and logs its own per-module line) | n/a | n/a | admin | brief | MailService#sendMail |
| ultimail.lifecycle.removed-key-warning | When this module loads, and on every reload of it, it checks its operator's own `config/mail.yml` for the three keys `UltiKits/UltiMail#23` removed (`mail-expire-days`, `messages.new-mail`, `messages.mail-sent`), which the framework never deletes from an existing file, and logs one WARNING per key still present, naming the file and the key and saying where the setting went: the old expiry key is still ignored and names the new opt-in `expiry.retention-days: 0` (`UltiKits/UltiMail#34`), and each warning line's text is this module's message catalogue (`mail.removed_key.warning` plus the per-key `mail.removed_key.reason_*` entries, MiniMessage with named arguments; customised in `plugins/UltiTools/pluginConfig/UltiMail/messages/<locale>.yml`). A file without those keys produces no line; a missing or unparseable file produces none either; a failure inside the check is logged and never fails the load or the reload | event | server start (the framework calls `registerSelf()` when it loads this module), and `/ul reload UltiMail` or `/ul reload` (framework calls `reloadSelf()`, which calls this module's `onReload()` last) | n/a | n/a | admin | brief | UltiMail#registerSelf, UltiMail#onReload, RemovedConfigKeys#warnAboutLeftovers |
| ultimail.lifecycle.unload | Unloading this module needs no module-side item sweep on 7.x: the framework ends the module's open UI sessions before `onUnregister()` runs, and the attachment selector's screen settlement returns whatever it still holds to its owner, so `onUnregister()` does nothing for open selectors (the 6.x `AttachmentGUIListener#returnEveryOpenSelector` sweep, `UltiKits/UltiMail#27`, is gone with the GUI rewrite). It first ends open write pages and returns their items (`ultimail.gui.compose`). It settles attached commands that have not started, as `ultimail.gui.mailbox` describes (`UltiKits/UltiMail#131`), ends sends that wait for the mail's text, which returns their attachments while the framework and the storage still work (`ultimail.mail.returned-items`), and ends sends whose receiver is still being looked up: the sender sees `mail.send.cancelled` and keeps the item, which was not taken yet (`UltiKits/UltiMail#136`). Last, it stops broadcasts that are still storing mails: it waits for the write in progress and logs how many mails are stored and who has none (`ultimail.mail.broadcast`, `UltiKits/UltiMail#143`). At a server stop Paper disables plugins first, so the items are back in the inventory before Paper saves the players and then disconnects them. By then `AttachmentSelectorQuitListener` is unregistered and the page is no longer tracked, so the quit returns nothing a second time | event | Server stop: the framework unloads the module (`unregisterSelf()` calls this module's `onUnregister()`). `/upm uninstall UltiMail` only queues the removal for the next restart | n/a | n/a | admin | detailed | UltiMail#onUnregister, AttachmentSelectorPage#onGuiClose |

## Scheduled

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.expiry.purge | Opt-in asynchronous full-table expiry scan, first after 1200 ticks and every 1200 ticks thereafter. A row is permanently removed from both boxes only when read, its positive sent_time is at least expiry.retention-days full 24-hour days old, and it has no unclaimed items or unexecuted commands (a deferred command marker counts only after delivery or rollback finishes; expiry rechecks command mail against storage before deletion, #114). Unread mail, future/invalid timestamps and pending value are retained; no attachment is returned or executed. Disabled by default; reads the current retention each pass, so reload takes effect next pass. A failed scan is logged and retried next pass; each failed deletion is logged with its mail id and the pass continues. Until physically removed, mail remains visible; an already-open GUI may still display its old text. JSON durability follows the framework's cache-flush contract | scheduled | set expiry.retention-days to 1-365 in config/mail.yml and reload; wait for the scheduled pass | n/a | n/a | admin | detailed | MailExpiryService#purgeExpiredMail |

## Data persistence

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.mail.restart-survival | A mail sent to an offline player (`@Table("mail_messages")`-backed) survives a full server restart and is present in the recipient's inbox once they join | persistence | send mail to an offline player, then restart the server, then have that player join and check their inbox | n/a | n/a | admin | none | MailData, MailService#getInbox |

## Configuration

Every `@ConfigEntry`-annotated field on this module's one `@ConfigEntity` class (11 keys total,
matching the reconciliation table's own `@ConfigEntry` count exactly). Several of these keys
already have a behavioural row above (broadcast, recall, notification) — that row documents the
*feature* the key drives, this row documents the *key* itself, at key granularity, so the
reconciliation table can prove every key is accounted for without also making every behavioural
row carry a `config` Kind.

**Comments follow the server's `language`.** All eleven settings declare their comment as one
`{mail.config.<path>}` message-catalogue key (the `mail.config.*` entries of `messages/en.yml` and
`messages/zh.yml`; the path's dots and hyphens become underscores, for example `{mail.config.recall_server_name}`),
which the framework resolves in the server's `language` each time it writes the file
(`UltiTools-Reborn#542`), so a fresh install under `language: en` writes English comments. On an existing file the comments the framework wrote on those eleven settings
(recognised only by exact equality with a text one of the module's shipped catalogues holds, so the Chinese
comments earlier versions wrote count as the framework's) switch at the next start and after the framework
rebuilds the language on a bare `/ul reload`, values untouched; a comment an operator wrote by hand is kept
byte for byte (`UltiKits/UltiTools-Reborn#611`, `UltiKits/UltiMail#42`).

**Three keys that were declared and validated but never read by any production code —
`mail-expire-days`, `messages.new-mail` and `messages.mail-sent` — were removed by
UltiKits/UltiMail#23 and have no row here.** The old expiry key stays ignored; opt-in expiry now uses
`expiry.retention-days` (UltiKits/UltiMail#34), never that legacy value. The two message keys duplicated
text the message catalogue already supplies (`mail.notify.new_mail`, `mail.sent.confirmation`).

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultimail.config.mail.expiry.retention-days | Sent-time retention in full 24-hour days, 0 disables expiry (no storage access); 1-365 enables deletion of old read mail with no pending items or commands from both boxes. Existing eligible mail is included when enabled; backup first. Changes apply next pass after reload, an in-flight pass keeps its snapshot; disabling cannot restore removed rows. The ignored mail-expire-days key never opts in | config | `config/mail.yml: expiry.retention-days (default: 0)` | n/a | n/a | admin | detailed | MailExpiryService#purgeExpiredMail |
| ultimail.config.mail.max-content-length | Maximum mail content length, in characters | config | `config/mail.yml: max-content-length (default: 500)` | n/a | n/a | admin | brief | MailService#sendMail |
| ultimail.config.mail.max-items | Maximum item attachments per mail | config | `config/mail.yml: max-items (default: 27)` | n/a | n/a | admin | brief | MailService#createMailData |
| ultimail.config.mail.max-subject-length | Maximum mail subject length, in characters | config | `config/mail.yml: max-subject-length (default: 50)` | n/a | n/a | admin | brief | MailService#sendMail |
| ultimail.config.mail.messages.mail-received | Chat message shown to an ONLINE receiver the instant a mail arrives; `{SENDER}` substituted. This file's only `messages.*` key: its two former siblings, `messages.new-mail` and `messages.mail-sent`, were never read and were removed by UltiKits/UltiMail#23 | config | `config/mail.yml: messages.mail-received (default: the shipped Chinese marker text — a value still equal to it is built-in text and renders from `mail.notify.received` in the viewer's language; an edited value is used verbatim with `&` codes and the placeholders, see `ultimail.lifecycle.config-text-language`)` | n/a | n/a | admin | brief | MailConfig#getMailReceivedMessage, MailService#notifyReceiver |
| ultimail.config.mail.notify-delay | Shortest time, in seconds, between the join and the unread-mail notification, which also waits for the first step, letting other join-time plugins finish first | config | `config/mail.yml: notify-delay (default: 3)` | n/a | n/a | admin | none | MailNotifyListener#onPlayerJoin |
| ultimail.config.mail.notify-on-join | Whether an unread-mail notification is sent on join at all | config | `config/mail.yml: notify-on-join (default: true)` | n/a | n/a | admin | brief | MailNotifyListener#onPlayerJoin |
| ultimail.config.mail.recall.content | In-game recall mail body template; `{SERVER}`/`{SENDER}` placeholders (overridden entirely if `/mail recall <message>`'s custom message argument is supplied) | config | `config/mail.yml: recall.content (default: the shipped Chinese marker text — a value still equal to it is built-in text and renders from `mail.recall.content` in the viewer's language; an edited value is used verbatim with `&` codes and the placeholders, see `ultimail.lifecycle.config-text-language`)` | n/a | n/a | admin | brief | MailConfig#getRecallContent, RecallCommand#sendGameMail |
| ultimail.config.mail.recall.server-name | Server display name substituted into recall mail subject and content, and used as the in-game mail's sender name — NOT shown in the admin's own recall-summary lines, which contain only fixed text and numeric counts and never read this key | config | `config/mail.yml: recall.server-name (default: the shipped Chinese marker text — a value still equal to it is built-in text and renders from `mail.recall.server_name` in the viewer's language; an edited value is used verbatim with `&` codes and the placeholders, see `ultimail.lifecycle.config-text-language`)` | n/a | n/a | admin | brief | MailConfig#getServerName, RecallCommand#sendGameMail |
| ultimail.config.mail.recall.subject | In-game recall mail subject template; `{SERVER}` placeholder | config | `config/mail.yml: recall.subject (default: the shipped Chinese marker text — a value still equal to it is built-in text and renders from `mail.recall.subject` in the viewer's language; an edited value is used verbatim with `&` codes and the placeholders, see `ultimail.lifecycle.config-text-language`)` | n/a | n/a | admin | brief | MailConfig#getRecallSubject, RecallCommand#sendGameMail |
| ultimail.config.mail.send-cooldown | Minimum seconds between a player's own `/sendmail`/mail-sending actions | config | `config/mail.yml: send-cooldown (default: 10)` | n/a | n/a | admin | brief | MailService#isOnCooldown |
