# Changelog

All notable changes to this project are documented in this file.
Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

本文件记录本项目的所有重要更改，格式基于 [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)。

## [Unreleased]

Requires UltiTools-API 7.17.0 or later. Update UltiTools-API first, then stop the server, replace the UltiMail JAR and restart. Settings and stored mail need no migration.

- `/sendmail` opens a page for the receiver, the subject and attachments, and a second one for the message. `/sendmail <player>` fills in the receiver, `/sendmail <player> <subject>` goes straight to the message, and a refused mail keeps its text. Any sender can attach one stack there, or several with `ultimail.admin.multiattach`.
- `/sendmail --chat <player> <subject> [attach]` asks for the message in chat as before, for clients that cannot show windows. Scripts that answer the chat prompt need `--chat`. `/sendmail help` shows the help that bare `/sendmail` used to show.
- The inbox has a Write mail button, and letters have Reply and Delete. Deleting asks first, and a letter with unclaimed attachments has to be claimed before. With the button, a page of the inbox shows seven mails instead of eight.
- `/mail claim` uses the singular for one item or one missing slot.
- `/mail inbox` puts a space after the attachment marker.
- `/mail delall` and `/mail delread` say how many mails were kept because their attachments are unclaimed.
- Broadcast mail has its own subject, `Server announcement` (`mail.sendall.subject`), instead of the sender's confirmation text. If you changed `mail.sendall.sent` to set the subject, set the new key.
- The letter panel shows attachment names in the player's language instead of always in English, and wraps long names instead of cutting them. The names are loaded when the player joins or changes the language.
- The result of claiming or deleting appears in a strip below the inbox or the letter, and the header stays. Without the panel pack, letters no longer need scrolling to reach their buttons, and the exit button says Leave.
- The icons in the inbox and sent mail panels sit at the same height in every row. Without the panel pack, an empty list no longer repeats the name and the counts.
- The unread mail reminder now waits for the player's first step to another block as well as for `notify-delay`. Login plugins hold a player in place until they log in, so the reminder no longer appears before the login.

### 中文

需要 UltiTools-API 7.17.0 或更高版本。先更新 UltiTools-API，再停服替换 UltiMail JAR 并启动。配置和已存邮件无需迁移。

- `/sendmail` 打开写信页，先填收件人、标题和附件，下一页写正文。`/sendmail <玩家>` 会填好收件人，`/sendmail <玩家> <标题>` 直接进入正文页；发送被拒时文字会保留。所有发件人都能在这里附上一组物品，有 `ultimail.admin.multiattach` 的可附多组。
- `/sendmail --chat <玩家> <标题> [attach]` 仍像以前一样在聊天里输入正文，适合打不开窗口的客户端。依赖聊天输入的脚本需要加上 `--chat`。原来单独输入 `/sendmail` 显示的帮助改用 `/sendmail help` 查看。
- 收件箱新增「写信」按钮，信件页新增「回复」和「删除」。删除前会先确认；附件未领取的信要先领取。有写信按钮时，收件箱每页显示七封，原来是八封。
- 领取一个物品或只缺一个空位时，英文 `/mail claim` 使用单数。
- `/mail inbox` 的附件标记后补上空格。
- `/mail delall` 和 `/mail delread` 会说明有多少封邮件因附件未领取而保留。
- 群发邮件有了自己的标题「全服公告」（`mail.sendall.subject`），不再使用发件人看到的确认提示。如果用 `mail.sendall.sent` 改过标题，请改设新键。
- 信件面板用玩家的语言显示附件名，不再固定显示英文；长名字改为换行，不再截断。玩家进服或切换语言时就会加载名称。
- 领取和删除的结果显示在收件箱或信件下方的横条里，页眉保持不变。不装面板资源包时，信件页不用滚动就能看到按钮，退出按钮统一为「离开」。
- 收件箱和发件箱面板每一行的图标高度一致。不装面板资源包时，空列表不再重复显示玩家名和封数。
- 未读邮件提示除了等 `notify-delay`，还会等玩家走出第一步。登录插件在登录前不让玩家走动，所以提示不再出现在登录之前。

## [5.1.1] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.1.0, stop the server, replace the UltiMail JAR and restart. Settings, translations and stored mail need no migration.

- Disconnecting immediately after a second attachment selector replaces the first now returns unconfirmed items from both windows before the player is saved.
- Only ordinary left and right clicks activate Confirm and Cancel. You can still Shift-click to move items into the selector.
- Inbox and sent mail panels now align all names on a page and widen the column for long names. Hover over a row to read the full name.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.1.0 升级时，停服后替换 UltiMail JAR，再启动服务器。配置、翻译和已存邮件无需迁移。

- 第二个附件窗口替换第一个后立即断线，两个窗口中未确认的物品都会在玩家存档前退回。
- 只有普通左键和右键能触发确认和取消。仍可用 Shift 点击把物品移入附件区。
- 收件箱和发件箱面板按页对齐玩家名字，有长名字时整列加宽。悬停可看完整名字。

## [5.1.0] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.0.0, stop the server, back up your settings, translations and mail database, replace the UltiMail JAR and restart. No settings or stored data need migration. For earlier versions, read the 5.0.0 notes first.

- In the attachment selector, **Cancel and return items** is at the bottom left and **Confirm selection** at the bottom right. Clicking repeatedly confirms only once. The paper in the center shows the selected stack count, the effective limit (up to 45 stacks) and how many stacks exceed it.
- The selector now has a shorter, dark blue title. Inbox and sent mail list buttons in standard dialogs and the read and unread labels in `/mail sent` now default to white. Your custom messages and title colors are preserved.

### Known limitations

In the inbox and sent mail detail panels, attachments without custom names currently show English names. Hover over an item to see its name in your client's language.

### New translation keys

- `mail.gui.selector.count` shows the selected stack count and limit.
- `mail.gui.selector.excess` shows how many stacks to return.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.0.0 升级时，先停服，备份设置、翻译和邮件数据库，替换 UltiMail JAR 后启动，设置和已保存的数据无需迁移。从更早版本升级请先读 5.0.0 一节。

- 附件选择窗口左下角为**取消并退回物品**，右下角为**确定选择**，连点只会确认一次。中间的纸张显示已选组数、实际可放上限（最多 45 组）和超出上限需要退回的组数。
- 附件选择窗口默认使用更短的深蓝色标题。收发件箱普通对话框的列表按钮和 `/mail sent` 共用的已读、未读状态默认改为白字。服主自定义的文案和标题颜色不会被覆盖。

### 已知限制

收件箱和发件箱的邮件详情面板中，没有自定义名字的附件暂时显示英文名。鼠标移到物品上即可看到玩家客户端语言的名字。

### 新增翻译键

- `mail.gui.selector.count` 显示已选组数和上限。
- `mail.gui.selector.excess` 显示需要退回的组数。

## [5.0.0] - 2026-12-31

Requires UltiTools-API 7.15.0 or later. If upgrading from before 4.0.3, first read the sections newer than your version in this order:

[2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#200---2026-10-21) → [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#210---2026-11-09) → [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#300---2026-12-07) → [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#400---2026-12-24) → [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) → [4.0.2](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#402---2026-12-25) → [4.0.3](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#403---2026-12-26)

Stop the server. Back up the UltiTools configuration, the UltiMail settings and translations in `plugins/UltiTools/pluginConfig/UltiMail/` and your mail database (`plugins/UltiTools/sqliteDB/UltiMail.db` for SQLite). Replace both the UltiTools and UltiMail JARs, then start the server. No settings or stored mail migration is needed from 4.x.

### Reading mail

- Inbox and sent mail now open in dialogs with eight messages per page. **Opening an inbox message still triggers pending commands.** Click **Claim attachments** separately to collect items. Reading by number and the attachment selector work as before.
- If your client cannot display dialogs, run `/mail inbox` to get message numbers, then use `/mail read <index>` to read a message or `/mail claim <index>` to collect items. Use `/mail sent` to list sent mail. Reading a sent message in full requires dialog support.
- Mail panels have a harbor header, full-width entries and letters on paper. The inbox shows the unread total. Sent mail shows whether the recipient has read the message and claimed the attachments. Long messages and attachment lists span multiple pages.
- Plain dialogs wrap text by paragraph. Player text preserves literal ampersands. English mailbox counts use the singular for one.
- Known limitation ([#153](https://github.com/UltiKits/UltiMail/issues/153)) — players get no notification if the server rejects an attached command.

### Optional resource pack

After someone first opens a panel or non-form dialog on the server, players may be offered the optional panel pack on subsequent joins. Players already online need to reconnect to see the prompt. Declining it leaves plain dialogs available. To disable panels, set `mode` under `dialog-panel` to `"off"` in `plugins/UltiTools/config.yml`, then run `/ul reload`. Upgrading UltiTools does not add this section to existing configurations, so add it if missing.

### Custom translations

- Use the new `mail.panel.*` keys for panel headings, counts, recipients and status labels. New dialog keys include `mail.gui.back`, `mail.gui.claim`, `mail.gui.entry`, `mail.gui.gone`, `mail.gui.item`, `mail.gui.pending`, `mail.gui.subject`, `mail.gui.tooltip`, `mail.gui.total`. Plain dialogs also use existing `mail.gui.*`, `mail.lore.*` and `mail.sent.status.*`.
- For a count of one, customize the new keys `mail.gui.total_one`, `mail.panel.items_one`, `mail.claim.success_one` and `mail.claim.inventory_full_one`. Other counts use the corresponding keys without `_one`.
- Removed keys — `mail.gui.close`, `mail.lore.content`, `mail.lore.click_to_read`, `mail.lore.click_to_claim`.
- If you override `mail.startup.framework_required`, update the minimum version to 7.15.0.

### 升级说明

需要 UltiTools-API 7.15.0 或更高版本。从 4.0.3 以前的版本升级，请先按顺序阅读下列各节中比当前版本新的部分。

[2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#200---2026-10-21) → [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#210---2026-11-09) → [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#300---2026-12-07) → [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#400---2026-12-24) → [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) → [4.0.2](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#402---2026-12-25) → [4.0.3](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#403---2026-12-26)

先停服。备份 UltiTools 配置、`plugins/UltiTools/pluginConfig/UltiMail/` 下的设置和翻译，以及邮件数据库（使用 SQLite 时为 `plugins/UltiTools/sqliteDB/UltiMail.db`）。更换 UltiTools 和 UltiMail 两个 JAR，再启动服务器。从 4.x 升级无需迁移设置或已存邮件。

### 阅读邮件

- 收件箱和发件箱改用对话框，每页 8 封。**打开收件箱中的邮件仍会触发待执行的附带命令。** 物品需另点「领取附件」。按编号阅读和附件选择器保持原样。
- 客户端无法显示对话框时，先用 `/mail inbox` 查看收件箱编号，再用 `/mail read <编号>` 阅读正文或 `/mail claim <编号>` 领取附件。`/mail sent` 可查看发件列表，阅读已发邮件全文需要客户端支持对话框。
- 邮件面板采用海港页眉、通栏列表和信纸。收件箱显示未读总数，发件箱显示对方是否已读、是否已领取附件。长正文和附件清单分页显示。
- 普通对话框按原文段落换行。玩家输入的 & 符号原样保留。英文邮箱计数为 1 时使用单数。
- 已知限制（[#153](https://github.com/UltiKits/UltiMail/issues/153)）：服务器拒绝执行附带命令时，玩家不会收到提示。

### 可选材质包

服务器上第一次有人打开面板或非表单对话框后，玩家在之后进服时才可能收到面板材质包提示。已在线的玩家需重新进服才能看到提示，拒绝后仍可使用普通对话框。要关闭面板，请在 `plugins/UltiTools/config.yml` 中将 `dialog-panel` 下的 `mode` 设为 `"off"`，再执行 `/ul reload`。升级框架不会自动补上这一节，缺少时请自行添加。

### 自定义翻译

- 面板标题、计数、收件人和状态文字使用新增的 `mail.panel.*`。对话框新增 `mail.gui.back`、`mail.gui.claim`、`mail.gui.entry`、`mail.gui.gone`、`mail.gui.item`、`mail.gui.pending`、`mail.gui.subject`、`mail.gui.tooltip`、`mail.gui.total`。普通对话框也使用原有的 `mail.gui.*`、`mail.lore.*` 和 `mail.sent.status.*`。
- 数量为 1 时使用新增的 `mail.gui.total_one`、`mail.panel.items_one`、`mail.claim.success_one` 和 `mail.claim.inventory_full_one`，其他数量使用对应的不带 `_one` 的键。
- 已删除 `mail.gui.close`、`mail.lore.content`、`mail.lore.click_to_read`、`mail.lore.click_to_claim`。
- 如果覆盖过 `mail.startup.framework_required`，请将最低版本更新为 7.15.0。

## [4.0.3] - 2026-12-26

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.2, replace the JAR and restart the server; settings and
stored mail do not change. When updating from an earlier version, first read each of these changelog
sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.2 升级时，更换 JAR 并重启服务器即可，设置和已存的邮件不变。从更早的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiMail/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

`/mail claim` and the inbox work as before: they ask for enough empty slots first.

`/mail claim` 和收件箱界面与以前相同：先检查是否有足够的空位。

### Changed

- When another plugin claims an attachment through `MailService` (`claimAttachment` or `claimItems`), the part that does
  not fit in the player's inventory is now kept in the player's mailbox as a mail named `Returned items`, instead of
  being dropped at the player's feet, and the player is told. The result is still `CLAIMED`. Call these methods on the
  server thread. A claim that does not fit creates a new unclaimed mail, so process only the list of mails that you
  got before the first claim.
- If storage rejects such a mail, UltiMail still drops the items at the player's feet, and only that player can pick
  them up.
- The mail `Returned items` and the message about it now only say that the items did not fit in the inventory.
  If you override `mail.returned.content` or `mail.returned.kept` in `messages/<locale>.yml`, update your texts yourself.
- The README now says what happens to returned items that do not fit, for example after a cancelled `/sendmail`. This has
  not changed: they are dropped at the player's feet. With UltiTools-API 7.10.1 or later only that player can pick them
  up, so we recommend updating the framework.
- 其他插件通过 `MailService`（`claimAttachment` 或 `claimItems`）领取附件时，玩家背包放不下的部分现在会作为一封名为
  「退还的物品」的邮件保存在玩家自己的邮箱中，并提示玩家，不再掉落在玩家脚下。结果仍为 `CLAIMED`。请在主线程调用这两个方法。
  背包放不下时，领取会产生一封新的未领取邮件，所以请只处理调用前取到的邮件列表。
- 如果存储拒绝这样的邮件，UltiMail 仍把物品掉落在玩家脚下，只有该玩家本人能捡起。
- 「退还的物品」邮件及其提示现在只说明物品放不进背包。如果你在 `messages/<locale>.yml` 中覆盖过
  `mail.returned.content` 或 `mail.returned.kept`，请自行更新文字。
- README 现在说明退还的物品放不下时会怎样，例如取消 `/sendmail` 之后。这一点没有变化：物品掉落在玩家脚下。UltiTools-API
  7.10.1 或更高版本中，只有该玩家本人能捡起，建议更新框架。

### Fixed

- For plugins that use `MailService`: the result of a claim now always names every item of the mail with its full
  amount.
- 对使用 `MailService` 的插件：领取结果现在始终列出邮件中的全部物品和完整数量。

## [4.0.2] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.1, replace the JAR and restart the server; settings and
stored mail do not change. When updating from an earlier version, first read each of these changelog
sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.1 升级时，更换 JAR 并重启服务器即可，设置和已存的邮件不变。从更早的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiMail/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

### Changed

- `/mail sendall <content> items` now stores its first mail before it takes the items. If storage does not answer,
  the server can pause for that one write, as it already can for `/sendmail`; the other mails are still stored in the
  background (UltiKits/UltiMail#143).
- For plugins that use `MailService`: `trySendToAll` now also returns `false` when the items cannot be attached or
  storage rejected the first mail. As before, `false` means that it has already given the items back. Call it on the
  server thread (UltiKits/UltiMail#143).
- `/mail sendall <内容> items` 现在先存入第一封邮件，再取走物品。如果存储没有响应，服务器可能因这一次写入而停顿，
  与 `/sendmail` 相同；其余邮件仍在后台存入（UltiKits/UltiMail#143）。
- 对使用 `MailService` 的插件：物品无法附加，或存储拒绝第一封邮件时，`trySendToAll` 现在也返回 `false`。与以前一样，
  `false` 表示物品已经退还。请在主线程调用（UltiKits/UltiMail#143）。

### Fixed

- The items of `/mail sendall <content> items` are no longer lost when the server stops before the first mail is
  stored, or right after storage rejected it: they are either in a stored mail or back with the sender.
  If storage cannot confirm whether the first mail was stored, the items are still not returned; the server log
  contains them (UltiKits/UltiMail#143).
- When the server stops or storage fails while a broadcast is still being stored, the server log now says how many
  mails are stored and lists the UUIDs of the players who did not get one. The rest is not sent
  after a restart (UltiKits/UltiMail#143).
- 服务器在第一封邮件存入之前，或存储刚拒绝它之后停止时，`/mail sendall <内容> items` 的物品不再丢失：物品要么在已存入的
  邮件中，要么已退还给发送者。如果存储无法确认第一封邮件是否已存入，物品仍不会退还，而是记录在服务器日志中
  （UltiKits/UltiMail#143）。
- 群发尚未全部存入时服务器停止或存储失败，服务器日志现在会写明已存入多少封，并列出没有收到邮件的玩家 UUID。
  重启后不会继续发送其余邮件（UltiKits/UltiMail#143）。

## [4.0.1] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0, replace the JAR and restart the server; settings and
stored mail do not change. When updating from a version before 4.0.0, first read each of these changelog
sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 升级时，更换 JAR 并重启服务器即可，设置和已存的邮件不变。从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiMail/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

What server owners will notice after updating:

- `/sendmail` finds the receiver first. Only then does it ask for the text and take the attachment. An unknown player
  name is refused at once.
- Items that UltiMail hands back but that do not fit in the player's inventory are still dropped at their feet. If they
  cannot be dropped, they are now kept in the player's own mailbox as a mail named `Returned items`, to be claimed there.
- UltiMail's settings and message overrides are in `plugins/UltiTools/pluginConfig/UltiMail/`. The migration guide of
  3.0.0 and 4.0.0 told you to back up `plugins/UltiMail/`, a folder that UltiMail does not use. If you followed it, your
  backup does not contain these files, so back up the right folder before you update. Mail is stored separately, with
  SQLite in `plugins/UltiTools/sqliteDB/UltiMail.db`. Stop the server before you copy these files: while it runs, the
  newest mail may not be in `UltiMail.db` yet.

升级后服主会看到的变化：

- `/sendmail` 先查找接收者，找到之后才询问邮件内容、取走附件；找不到的玩家名会立即提示。
- UltiMail 退还给玩家的物品，背包放不下时仍掉落在玩家脚下；无法掉落时，现在会作为一封名为「退还的物品」的邮件保存在
  玩家自己的邮箱中，由玩家领取。
- UltiMail 的设置和自定义文案在 `plugins/UltiTools/pluginConfig/UltiMail/`。3.0.0 和 4.0.0 的迁移指南曾写成备份
  `plugins/UltiMail/`，而 UltiMail 并不使用这个目录。如果你照做过，备份里没有这些文件，升级前请备份正确的目录。
  邮件另外存放，使用 SQLite 时在 `plugins/UltiTools/sqliteDB/UltiMail.db`。请先停服再复制这些文件：服务器运行时，
  最新的邮件可能还没有写进 `UltiMail.db`。

### Changed

- `/sendmail` now looks the receiver up before it asks for the mail's text, so an unknown player is refused at
  once and an attachment is taken only after the receiver is found. A short message appears if
  that takes time. A sender without `ultimail.admin.multiattach` attaches the item in their main hand: it stays there
  until the receiver is found, and if it changes meanwhile, the mail is not sent (UltiKits/UltiMail#136).
- For plugins that use `MailService`: `resolveReceiver` finds a receiver without blocking the server, and a new
  `sendMail` overload takes the receiver's UUID. Sending by name still looks an uncached name up on the calling
  thread (UltiKits/UltiMail#136).
- Recall mail is now stored without a sender UUID, like other system mail, instead of with `SYSTEM` (UltiKits/UltiMail#137).
- `/sendmail` 现在先查找接收者，再询问邮件内容：找不到的玩家会立即提示，找到接收者之后才取走附件；需要时间时会
  显示提示。没有 `ultimail.admin.multiattach` 权限的发送者附加的是主手物品：找到接收者之前物品留在主手中，
  如果期间主手物品变了，邮件不会发送（UltiKits/UltiMail#136）。
- 对使用 `MailService` 的插件：`resolveReceiver` 可以查找接收者而不阻塞服务器，新的 `sendMail` 重载接受接收者
  UUID。按名称发送时，未缓存的名称仍在当前线程查询（UltiKits/UltiMail#136）。
- 召回邮件现在与其他系统邮件一样不存发送者 UUID，不再存为 `SYSTEM`（UltiKits/UltiMail#137）。

### Fixed

- Items that do not fit in a full inventory are no longer lost when another plugin cancels the drop. They are
  kept as a mail in the player's own mailbox, and the player is told. If a player leaves, or
  the server stops while they type a mail, an attachment that does not fit is kept the same way (UltiKits/UltiMail#135).
- The server no longer freezes while `/sendmail` looks up a player whose name is not cached (UltiKits/UltiMail#136).
- Deleting a recall mail now removes it from storage, including recall mail stored by earlier versions. Recall
  mail that a player deleted before this update stays in storage and is not shown (UltiKits/UltiMail#137).
- The migration guide, the README and the change log now name the folder that UltiMail uses,
  `plugins/UltiTools/pluginConfig/UltiMail/` (UltiKits/UltiMail#138).
- The README now describes the inbox icons as they are: a book and quill for unread mail, a book for read mail
  (UltiKits/UltiMail#139).
- 背包已满时放不下的物品，如果掉落被其他插件取消，不再丢失，而是作为邮件保存在玩家自己的邮箱中，并提示玩家。
  玩家离开，或在输入邮件内容时服务器停止，放不下的附件也会这样保存（UltiKits/UltiMail#135）。
- `/sendmail` 查询未缓存的玩家名时，服务器不再卡住（UltiKits/UltiMail#136）。
- 删除召回邮件现在会从存储中移除该邮件，包括旧版本存入的召回邮件。更新前已被玩家删除的召回邮件仍留在存储中，但不会
  显示（UltiKits/UltiMail#137）。
- 迁移指南、README 和更新日志现在写明 UltiMail 实际使用的目录 `plugins/UltiTools/pluginConfig/UltiMail/`（UltiKits/UltiMail#138）。
- README 中的收件箱图标说明已改正：未读邮件是书与笔，已读邮件是书（UltiKits/UltiMail#139）。

## [4.0.0] - 2026-12-24

### Upgrade notes

- Back up the database, then update UltiTools-API to 7.8.0 before installing this version. The mail table does not
  change and existing mail is kept. If several servers share a database, update UltiMail on all of them together: an
  older version can overwrite mail changes made by this one.
- Replace `/recall` with `/mail recall` or `/callback` in scripts and menus. If you translated
  `mail.help.recall.default` or `mail.help.recall.custom`, use `<command>` where the command appears.
- You can delete the `email.*` settings from `config/mail.yml`, including any SMTP password; they are no longer read.
- With SQLite, UltiTools-API 7.8.0 uses `sqlite.synchronous: NORMAL` by default. A power loss or
  operating system crash can lose the last few commits, which can include a sent mail or the record
  that an attachment was claimed. To keep syncing every commit, set `sqlite.synchronous: FULL` in
  UltiTools' `config.yml` and restart.
- With MySQL, UltiTools-API 7.8.0 stops waiting for a reply after 30 seconds by default
  (`mysql.socketTimeout`). Over TLS, which the driver uses when MySQL offers it, closing that connection can take
  as long again, so each unanswered write can hold the server for about 60 seconds. MySQL may still finish
  a write that timed out, so check the mail row before sending again or compensating a player by hand. A
  claimed mail may not have handed out its items; the server log tells the two cases apart.
- 请先备份数据库，把 UltiTools-API 更新到 7.8.0，再安装本版本。邮件表不变，已有邮件会保留。多台服务器共用数据库时，
  请同时更新所有服务器上的 UltiMail：旧版本可能覆盖本版本对邮件所做的更改。
- 请把脚本和菜单中的 `/recall` 改为 `/mail recall` 或 `/callback`。如果自定义过 `mail.help.recall.default` 或
  `mail.help.recall.custom` 的翻译，请在命令出现的位置使用 `<command>`。
- 可以删除 `config/mail.yml` 中的 `email.*` 设置（包括其中的 SMTP 密码），本版本不再读取。
- 使用 SQLite 时，UltiTools-API 7.8.0 默认 `sqlite.synchronous: NORMAL`。断电或操作系统崩溃可能丢失最后几次
  提交，其中可能包括刚发出的邮件或「附件已领取」的记录。要让每次提交都落盘，请在 UltiTools 的 `config.yml` 中设置
  `sqlite.synchronous: FULL` 并重启。
- 使用 MySQL 时，UltiTools-API 7.8.0 默认等待回复 30 秒后超时（`mysql.socketTimeout`）。只要 MySQL 支持，驱动就会使用 TLS，
  此时关闭该连接可能再等同样长的时间，因此每次没有回复的写入最长可让服务器停顿约 60 秒。超时的写入仍可能在 MySQL
  端完成，重发邮件或人工补偿玩家之前，请先核对该邮件的记录。邮件可能已标记领取但物品没有发出，
  服务器日志可以区分这两种情况。

### Changed

- The minimum framework version is now UltiTools-API 7.8.0 (declared `api-version: 780`). Older
  frameworks refuse to load this version, and UltiMail's own start-up check now names 7.8.0.
- While the attachment selector is open, clicking outside the window with an item on the cursor no
  longer throws that item on the ground. The item stays on the cursor. This is framework behaviour
  since 7.3.0.
- Recall messages are now sent with `/mail recall [message...]` or `/callback`; UltiMail no longer
  registers `/recall`, which conflicted with UltiEssentials (#105).
- Recall now sends in-game mail only, and any `email.*` settings left in `config/mail.yml` are
  ignored; recall e-mails never reached players because released UltiLogin versions do not provide
  the address lookup (#121).
- For plugins that send mail through `MailService` or the framework's `GameMailService`: a send that
  storage rejected now returns `false` instead of throwing. `DataAccessException` now means only that
  delivery could not be confirmed, so check the mail in the server log before refunding (#124).
- The README examples now look services up with `getBeanRegistry()`. The framework deprecated
  `getContext()` for removal in 7.6.0.
- 最低框架版本提高到 UltiTools-API 7.8.0（声明 `api-version: 780`）。更早的框架会拒绝加载本版本，
  UltiMail 自己的启动检查也改为提示 7.8.0。
- 附件选择页打开时，光标拿着物品点击窗口外，不再把物品丢到地上，物品留在光标上。这是框架自 7.3.0 起的行为。
- 召回消息改用 `/mail recall [消息...]` 或 `/callback` 发送；UltiMail 不再注册与 UltiEssentials 冲突的
  `/recall`（#105）。
- 召回只发送游戏内邮件，`config/mail.yml` 中残留的 `email.*` 设置不再生效；已发布的 UltiLogin 不提供邮箱查询，
  召回电子邮件从未送达玩家（#121）。
- 对通过 `MailService` 或框架 `GameMailService` 发信的插件：存储拒绝写入时，现在返回 `false`，不再抛出异常。
  `DataAccessException` 现在只表示无法确认是否送达，退还物品前请先按服务器日志核对该邮件（#124）。
- README 示例改用 `getBeanRegistry()` 获取服务；框架在 7.6.0 把 `getContext()` 标为待移除。

### Fixed

- Clicking a mail in the inbox window now shows its full text in chat instead of leaving only a short
  preview (#94).
- Confirming an empty attachment selector now continues with a text-only mail or broadcast instead of
  silently ending the send (#94).
- The numbers in `/mail read`, `/mail claim` and `/mail delete` now refer to the inbox list the player
  last saw with `/mail inbox`, so newly arrived mail can no longer make a command act on a different
  message (#94).
- Mail numbers of 1000 and above now appear as plain digits in the inbox list and the claim and delete
  hints, so they can be typed into commands (#113).
- On MySQL, attachments or attached commands above the 65,535-byte column limit are now refused before
  the mail is stored, and refused attachments go back to the sender (#95).
- Mail without a sender, such as system mail, can now be deleted by its recipient, and its unclaimed
  attachments stay protected (#95).
- If a sender disconnects before a failed broadcast returns their items, the server log now records the
  items for manual recovery (#95).
- Mail with unclaimed attachments now stays in the recipient's inbox when another plugin asks UltiMail
  to delete it (#112).
- A deleted mail no longer reappears when its reader disconnects before the attached commands run, and
  the log promises a retry only after confirming one is possible (#106).
- Disconnecting right after clicking a mail with attached commands no longer loses the reward (#111).
- Expiry and deletion no longer remove a mail while its attached commands are being delivered or rolled
  back (#117).
- Attachments are no longer duplicated when a mail is stored but storage reports an error. If the
  result cannot be confirmed, the items are not returned, the sender is told not to resend, and the
  server log records the mail ID and the items (#124).
- When `/mail sendall <content> items` cannot confirm whether a mail was stored, the server log now
  records its items, not only its ID, and says when to restore them (#126).
- When MySQL cannot confirm that an attachment was claimed, nothing is handed out and the server log now
  records the mail ID, the player and the items. Every successful claim is logged too, so an administrator
  can see whether the player got the items on a later try before restoring them (#128).
- When MySQL cannot confirm that a mail's attached commands were recorded as executed, none of them runs
  and the server log now records the mail ID, the player and the commands. Commands that ran are logged as a
  count, and a line that counts fewer than all of them points to the warnings that name the others (#129).
- Reading, claiming and deleting a mail no longer overwrite what another click, another server on the same
  MySQL database or a late write has stored for it in the meantime, so its items are handed over at most
  once and its attached commands run at most once (#128, #129).
- Attached commands are no longer lost when the server stops right after a player clicks the mail. They run
  the next time the mail is read. If that cannot be ensured, the server log records the mail ID, the player and
  the commands (#131).
- An inbox that was opened earlier no longer brings a mail back to the sentbox after another plugin deleted
  the sender's copy (#47). The README's known limitation now covers only older versions and other plugins that write to the same
  database.
- 在收件箱界面点击邮件，现在会在聊天栏显示全文，而不是只留下简短预览（#94）。
- 附件选择页不放物品直接确认，现在会继续发送纯文本邮件或群发，而不是悄悄结束（#94）。
- `/mail read`、`/mail claim`、`/mail delete` 的编号现在对应玩家上次用 `/mail inbox` 看到的列表，新到的邮件不会再让命令
  作用到另一封邮件（#94）。
- 收件箱列表和领取、删除提示中，1000 及以上的邮件编号改为纯数字，可以直接输入命令（#113）。
- 使用 MySQL 时，附件或附带命令超过 65,535 字节的列上限会在写入前拒绝，被拒绝的附件退回寄件人（#95）。
- 系统邮件等没有寄件人的邮件现在可以由收件人删除，其中未领取的附件仍受保护（#95）。
- 群发失败、退回物品之前寄件人已下线时，服务器日志现在会记录这些物品，供人工恢复（#95）。
- 其他插件请求删除邮件时，附件未领取的邮件现在会保留在收件人的收件箱中（#112）。
- 读信人在附带命令执行前下线，已删除的邮件不会再次出现；日志只在确认可以重试后才提示重试（#106）。
- 点击带附带命令的邮件后立即下线，不再丢失奖励（#111）。
- 附带命令正在执行或回滚时，过期清理和删除不再移除该邮件（#117）。
- 邮件已存入但存储报错时，附件不再被复制。无法确认结果时不退回物品，提示寄件人不要重发，并在服务器日志中记录邮件 ID
  和物品（#124）。
- `/mail sendall <内容> items` 无法确认某封邮件是否存入时，服务器日志现在除邮件 ID 外还会记录其中的物品，并说明何时
  可以补发（#126）。
- MySQL 无法确认附件是否已领取时，不发放物品，服务器日志现在会记录邮件 ID、玩家和物品。每次成功领取也会记录，管理员
  补发前可以先查看玩家之后是否已经领到（#128）。
- MySQL 无法确认附带命令是否已记为执行时，不执行任何命令，服务器日志现在会记录邮件 ID、玩家和命令。执行过的命令
  只记录数量；没有全部执行时，会指向列出其余命令的警告（#129）。
- 阅读、领取和删除邮件不会再覆盖期间由另一次点击、共用同一 MySQL 数据库的另一台服务器或迟到的写入所保存的状态，
  因此附件最多发放一次，附带命令最多执行一次（#128、#129）。
- 玩家点击邮件后服务器立即停止，不再丢失附带命令，下次读取该邮件时会执行。若无法保证，服务器日志会记录邮件 ID、玩家
  和命令（#131）。
- 其他插件删除发件人一侧的邮件后，收件人之前打开的收件箱不会再让它重新出现在发件箱中（#47）。README「已知限制」现在只涉及旧版本，
  以及写入同一数据库的其他插件。

## [3.0.0] - 2026-12-07

### Changed

- UltiMail 3.0.0 runs on UltiTools-API 7.1 (declared `api-version: 710`), Paper 26.3 and Java 25.
  All player-facing text now goes through the framework's message catalogues: text is MiniMessage
  with named arguments, shipped in `messages/en.yml` / `messages/zh.yml` inside the jar, and
  overridable in `plugins/UltiTools/pluginConfig/UltiMail/messages/<locale>.yml`. The old
  `plugins/UltiTools/pluginConfig/UltiMail/lang/` folder and its `language` handling are gone; text settings that were
  never edited follow the catalogue in each viewer's language, while operator-edited values
  (`&`-codes, `{SERVER}`/`{SENDER}`/`{PLAYER}`) still win verbatim. Mailbox and sentbox GUIs and the
  attachment selector are framework declarative pages; scheduling goes through the framework
  scheduler; start-up now only requires UltiTools >= 7.1 (the Minecraft version floor is enforced by
  `plugin.yml`'s `api-version`). See `docs/migration-6x-to-7x.md` for the full key map.
- UltiMail 3.0.0 运行在 UltiTools-API 7.1（`api-version: 710`）、Paper 26.3 与 Java 25 上。
  所有面向玩家的文本改由框架的消息目录渲染：MiniMessage + 具名参数，目录随 jar 内
  `messages/en.yml` / `messages/zh.yml` 发布，可在 `plugins/UltiTools/pluginConfig/UltiMail/messages/<locale>.yml`
  覆盖。旧的 `plugins/UltiTools/pluginConfig/UltiMail/lang/` 目录及其语言处理已删除；未编辑过的文本设置按查看者语言自动跟随目录，
  编辑过的设置（`&` 颜色码与 `{SERVER}`/`{SENDER}`/`{PLAYER}`）仍然原样生效。收件箱/发件箱/附件选择 GUI
  改用框架声明式页面；任务调度改用框架调度器；启动检查只要求 UltiTools >= 7.1（Minecraft 版本下限由
  `plugin.yml` 的 `api-version` 承担）。完整键映射见 `docs/migration-6x-to-7x.md`。
- Commands that 6.x let the console partially run are now player-only classes: from the server
  console, `/mail` and `/sendmail` (every mapping of these classes) answer Paper's
  `Unknown or incomplete command` instead of executing part of the flow with a non-player sender.
  `/recall` stays console-usable and prints its English result lines there. 控制台运行
  `/mail`、`/sendmail` 时改为得到 Paper 的 `Unknown or incomplete command`（6.x 会以非玩家身份
  执行部分流程）；`/recall` 仍可在控制台使用。
- More transfer paths now pass the selector's `max-items` placement cap. 6.x already refused
  shift-clicks and drags that would add attachments beyond the limit; 7.x's page additionally refuses
  a plain-click placement, adding quantity onto a stack already in the selector, and a swap while
  the page is at the cap — every such placement is refused at placement time with the
  `mail.gui.selector.limit` notice and the stack never leaves the hand; Confirm-time truncation
  remains as the defensive net. Taking items back out is never capped. 6.x 本就会拦下超过上限的
  shift-click 与拖入；7.x 的选择页进一步拦下直接点击放入、往选择页已有物品上补数量、以及到达
  上限时的交换——这些放置都在放置时即拒绝并提示 `mail.gui.selector.limit`，物品不离开手，确认时
  裁剪保留为兜底。取出不受限。
- On the framework declarative pages the toolbar icons (Cancel, Confirm, fillers) are button icons:
  default clicks that place or take items (left/right clicks, shift-clicks, drags landing on the
  content area) all pass the placement cap, while gestures the framework cancels — collect-cursor
  gestures touching the toolbar row and drags whose target is a toolbar icon — never move button
  icons into the selection or consume items. 工具栏图标是按钮：会放置/取出的默认手势都过上限判定，
  被框架取消的手势（扫过工具栏行的收集手势、以按钮图标为目标的拖动）不会把按钮收进选择也不会吞物品。
- The broadcast completion line `mail.sendall.sent` renders without colour now; the same key is the
  subject line of the broadcast mails, so the green tag was dropped. 群发完成提示不再显示为绿色
  （该键同时是群发邮件主题，去掉了颜色标签）。
- Quitting the game with the attachment selector open returns every placed item inside the quit
  event itself, before the server writes the player's inventory; the return no longer waits for a
  deferred close callback that fired after the inventory had already been saved. 退出游戏时若附件
  选择页仍打开，物品在退出事件内、存档写入之前退回背包（不再依赖关闭之后的延迟回调）。
- Attachments written by 6.x read back field-for-field after the upgrade — Diamond Sword enchantments
  and damage, every lore line, display names, PDC tags, book titles/pages, shulker contents, stack
  counts and empty slots are verified one by one against a database written by the released
  UltiMail 2.1.0 on a real server. The reverse direction is NOT supported: do not downgrade an
  upgraded `UltiMail.db` to 6.x, and back the store up (`plugins/UltiTools/sqliteDB/UltiMail.db`, or
  the JSON store) before upgrading. 6.x 写的邮件升级后逐项无损（真实 2.1.0 库回读逐项验证）；
  不支持降级，升级前请备份存储。

### Removed

- The `mail-expire-days`, `messages.new-mail` and `messages.mail-sent` settings of `config/mail.yml`
  are removed. UltiMail warns once per leftover key at start and on reload, naming the file and why
  the key is gone; deleting the key silences the warning. Mail expiry is configured solely by
  `expiry.retention-days`; the join notification and the send confirmation take their text from the
  message catalogue (UltiKits/UltiMail#23).
- `config/mail.yml` 的 `mail-expire-days`、`messages.new-mail`、`messages.mail-sent` 三项已移除。
  残留时启动与重载各提示一次并写明原因，删除该项即不再提示；邮件过期仅由 `expiry.retention-days` 配置，
  上线通知与发送确认的文本改由消息目录提供（UltiKits/UltiMail#23）。

### Fixed

- Fixed a 6.x item-loss bug: `/mail sendall` now reports that no mail was sent when there are no
  other recipients. If the sender selected attachments, they are returned unchanged, with anything
  that does not fit dropped at the sender's feet. Broadcasts with recipients are unchanged.
- 修复 6.x 的附件丢失问题：`/mail sendall` 没有其他收件人时会提示邮件未发送。已选的附件原样退回，
  背包装不下的部分掉落在发件人脚下。有收件人的群发行为不变。
- Fixed a 6.x item-loss bug: if attachments cannot be serialized, UltiMail refuses before writing any
  mail. Players get their original items back, with overflow dropped at their feet. The programmatic
  send returns failure and leaves the items with its caller. The attachment format is unchanged; 6.x-written mail is proven to read back losslessly (see Changed).
- 修复 6.x 的附件丢失问题：附件无法打包时不写入邮件，提示失败并原样退回玩家的物品，背包装不下则脚下掉落。
  程序化发送返回失败，物品仍归调用者。附件格式不变；6.x 写的邮件已由真实库回读证明无损（见 Changed）。
- Fixed a 6.x item-loss bug: if a broadcast fails before any delivery is committed, UltiMail reports
  the failure and returns the selected attachments. A partial delivery keeps the delivered mail and
  reports the count without returning a copy. If the last write's result is unknown, UltiMail logs
  the mail ID, warns the sender, and neither returns the attachments nor retries.
- 修复 6.x 的附件丢失问题：群发写库失败且确认零封投递时提示失败并退回附件；部分投递时保留已投递邮件、
  告知数量且不退另一份；投递结果不明时记录邮件 ID、提示发件人核对，不退附件、不重试。
- Fixed attached mail commands being lost when the reader logs off in the server tick between
  clicking the mail in the inbox GUI and the commands running (`UltiKits/UltiMail#76`). The commands
  were run anyway (a `console:` command naming the reader usually found no player) and the mail was
  marked as executed, so they never ran again. Now no command runs, the executed marker is cleared
  again with a console WARNING, and the commands run the next time the mail is read.
- 修复读者在收件箱 GUI 点击邮件后、附带命令执行前的那一个 tick 内下线时附带命令丢失的问题
  （`UltiKits/UltiMail#76`）。以前命令照样执行（`console:` 命令通常找不到该玩家），邮件又已标记为已执行，
  之后再也不会执行。现在一条命令也不执行，「已执行」标记被撤回并在控制台记一条 WARNING，下次读取该邮件时执行。

### Documentation

- The README's known limitations now state: a real-email recall must look up each player's mailbox; this
  module does that lookup by reflection into `UltiLogin.getInstance()`, and no released UltiLogin exposes
  that entry point, so the number of players recalled by real email is 0. This is existing 6.x behaviour,
  unchanged in this version; in-game recall is unaffected.
- README「已知限制」新增：真实电子邮件召回需要查玩家邮箱，本模块以反射调用 `UltiLogin.getInstance()` 查找，
  而已发布的 UltiLogin 均无该入口，故邮件召回数为 0；此为 6.x 既有行为，本版未改变；游戏内召回不受影响。

## [2.1.0] - 2026-11-09

### Added

- On Minecraft versions below 1.21, UltiMail now refuses to start on UltiTools older than 6.4.0 instead of
  failing later inside a GUI action. The module logs `UltiMail needs UltiTools 6.4.0 or later on Minecraft
  versions below 1.21 (server: …, UltiTools: …). Please update UltiTools.` and registers no commands,
  listeners, tasks or GUI entry points. Minecraft 1.21 and later keep working on UltiTools 6.3.0 or later.
  When either version cannot be read, the module warns and starts as before (UltiKits/UltiMail#67,
  UltiKits/UltiTools-Reborn#655).
- 在 1.21 以下的 Minecraft 上，若 UltiTools 低于 6.4.0，UltiMail 现在会在启动时拒绝加载（提示请更新
  UltiTools），而不是在之后的 GUI 操作中出错；被拒绝时不注册任何命令、监听器、任务或 GUI 入口。Minecraft 1.21
  及以上仍可在 UltiTools 6.3.0 及以上运行。无法读取版本时只警告并照常启动。
- Opt-in `expiry.retention-days` (`0` by default). Only old, read mail with all item and command
  attachments settled is permanently deleted, from both boxes. Unread mail and pending value never
  expire. Existing `mail-expire-days` values remain ignored; enabling requires choosing the new key.
  Back up storage first: opting in includes existing eligible mail. No pending attachment is destroyed or
  returned by expiry. A deletion that fails for any reason is logged with the mail id and does not stop
  the rest of the pass (UltiKits/UltiMail#69). See "Optional mail expiry" in the README for timing, reload
  and storage details (UltiKits/UltiMail#34).
- 新增：可主动开启的邮件过期清理，默认关闭；只删除到期、已读且附件已处理的邮件。旧配置不会自动启用，
  启用会清理符合条件的历史邮件，请先备份。未读邮件、待领取物品和待执行命令始终保留。单封邮件删除失败
  （任何原因）会记录邮件 id，不影响同一轮其余邮件的清理。
- The repository now ships the MIT `LICENSE` file that the README already linked to, and `pom.xml`
  declares the licence (UltiKits/UltiMail#56).
- 仓库补上了 README 早已链接的 MIT `LICENSE` 文件，`pom.xml` 也声明了该许可证。

### Documentation

- README "Known limitations" explains how a third-party plugin that deletes a sender's copy on a shared
  database can race recipient operations on another server, and what to coordinate (UltiKits/UltiMail#47).
- README "Compatibility verification" records the limits of the historical 2.0.0 reference check and the
  result of the full reference audit for this release (UltiKits/UltiMail#51, #68).
- `FEATURES.md` no longer claims that the join notification leaves `{0}` unfilled; the unread count is
  substituted (UltiKits/UltiMail#46).
- README「已知限制」说明了共享数据库上第三方插件删除发件人副本与其他服务器上的收件人操作之间的竞争及需要的协调；
  README「兼容性核查」记录了 2.0.0 旧核查的局限以及本版本完整引用核查的结果；`FEATURES.md` 删除了“加入通知不填充
  `{0}`”的过时说法。

## [2.0.0] - 2026-10-21

### Changed

- This version requires UltiTools 6.3.0 or later and raises `api-version` in `plugin.yml` from `620`
  (the released 1.1.0 declaration) to `630`. Upgrade UltiTools before replacing the module JAR;
  older frameworks refuse this module at load with a warning that the UltiTools version is outdated,
  naming `UltiMail`. This module uses `DataOperator.updateCounted`, which frameworks 6.2.1 to 6.2.5
  do not provide (UltiKits/UltiMail#7, UltiKits/UltiTools-Reborn#544).
- 本版本需要 UltiTools 6.3.0 或更高版本，并将 `plugin.yml` 中的 `api-version` 从 `620`（已发布的 1.1.0 的声明）
  提高到 `630`。更换模块 JAR 前请先升级 UltiTools；旧框架会在加载时拒绝本模块，并给出点名 `UltiMail` 的
  “UltiTools 版本过旧”警告。本模块使用的 `DataOperator.updateCounted` 在 6.2.1 至 6.2.5 的框架中不存在
  （UltiKits/UltiMail#7、UltiKits/UltiTools-Reborn#544）。
- `plugin.yml` now declares `identify-string: ultimail`, the key of this module's entry in the UltiCloud
  catalogue. The framework's update check and `/upm update` skip a module that does not declare it, so this
  module now takes part in both: a later published version carrying the same key is reported at startup and
  can be installed with `/upm update` (UltiKits/UltiTools-Reborn#474).
- `plugin.yml` 现在声明 `identify-string: ultimail`，即本模块在 UltiCloud 模块目录中的条目键。框架的更新检查和
  `/upm update` 会跳过未声明该键的模块，因此本模块现在会参与两者：带有同一键的更高发布版本会在启动时提示，
  并可用 `/upm update` 安装（UltiKits/UltiTools-Reborn#474）。
- Message and title settings in `config/mail.yml` — the new-mail notice (`messages.mail-received`), the
  server name recall mails carry (`recall.server-name`), and the recall mail and email texts
  (`recall.subject`, `recall.content`, `email.recall-subject`, `email.recall-content`) — are written in the
  server's language when the module starts, and the file is what the module shows (for example
  `recall.subject: '[{SERVER}] Come back to us'` and `recall.server-name: Minecraft Server` under
  `language: en`); previously they were fixed Chinese text, so `language: en` had no effect on the new-mail
  notice or on recall mails. A setting that is still built-in text — in any language, or a default an
  earlier version shipped — follows `language`: it is rewritten when the module starts or after
  `/ul reload`. A setting you edited is kept, so a `recall.server-name` you set to your server's name stays
  as it is. To keep a built-in text but stop it following `language`, change at least one character
  (UltiKits/UltiMail#22). The text written is this module's built-in text: edit these settings in
  `config/mail.yml`; an edit of the extracted language file does not change them (earlier versions never
  read them from the language file either). The new-mail notice names the sender `{SENDER}`, as before.
- `config/mail.yml` 中的消息与标题设置——新邮件提醒（`messages.mail-received`）、召回邮件使用的服务器名称
  （`recall.server-name`）以及召回邮件和电子邮件的文本（`recall.subject`、`recall.content`、`email.recall-subject`、
  `email.recall-content`）——在模块启动时按服务器语言写入，文件内容即模块显示的内容；此前它们是写死的中文，
  `language: en` 对新邮件提醒和召回邮件都不起作用。仍为内置文本（任一语言的内置文本，或旧版本的出厂默认值）的设置会跟随
  `language`：模块启动或执行 `/ul reload` 后改写为当前语言的文本。你改过的设置保持不变，因此你已改成自己服务器名字的
  `recall.server-name` 会原样保留。若想保留内置文本又不让它跟随语言，请至少改动一个字符（UltiKits/UltiMail#22）。
  写入的是本模块的内置文本：请在 `config/mail.yml` 中修改这些设置；修改已解压的语言文件不会改变它们（旧版本同样从不从
  语言文件读取它们）。新邮件提醒仍用 `{SENDER}` 表示发件人。

### Fixed

- A mail change whose stored row has been removed in the meantime is now reported as not saved, on every storage
  type. If an administrator deleted a mail from storage, or another server on a shared database did, while a
  player had the mailbox open, clicking that mail still marked the claim as saved and handed over the attachment
  (and ran its attached commands) from a mail that no longer existed. Now the claim is refused with `Your claim
  could not be recorded, so nothing was given. Please try again.`, the attached commands do not run, and the
  failure is logged; marking a mail read and deleting a mail log it the same way. Before, only the JSON storage
  reported a missing row, with an error (UltiKits/UltiMail#44).
- 邮件的存储行在此期间被移除时，对该邮件的改动现在在所有存储类型上都按“未保存”处理。此前若管理员或共享数据库上的另一台服务器在玩家打开
  收件箱期间删除了某封邮件，点击该邮件仍会记为已领取，并从已不存在的邮件里发放附件、执行附带命令。现在领取会被拒绝
  （`Your claim could not be recorded, so nothing was given. Please try again.`），附带命令不会执行，并记录日志；标记已读和删除邮件
  同样记录日志。此前只有 JSON 存储会报告缺行，并且报的是错误（UltiKits/UltiMail#44）。
- A mail's attached commands now run on the server tick after you click the mail in the mailbox (`/mail read`)
  instead of inside the click. The framework now runs a command at the moment it is dispatched, so an attached
  command that opens or closes a GUI (`/kits`, another module's menu, `/mail sentgui`) would otherwise have run
  inside the click event, which Paper does not allow, and could fail or leave the mailbox in a broken state.
  The mail is still recorded as run before anything runs, a command that fails is still logged and does not
  stop the ones after it, and the commands still run in their written order and only once. The attachment
  claim in the same click now happens first, so an attached command that gives items can no longer take the
  inventory slots the claim needs. `/mail read <number>`
  typed as a command is unchanged (UltiKits/UltiMail#43).
- 在收件箱（`/mail read`）中点击邮件时，邮件附带的命令现在在点击之后的下一个服务器 tick 执行，而不是在点击事件内执行。
  框架现在在命令被派发的当下就运行它，因此会开关界面的附带命令（`/kits`、其他模块的菜单、`/mail sentgui`）
  原本会在点击事件内执行，Paper 不允许这样做，可能失败或让收件箱处于异常状态。邮件仍然先于任何命令被记录为已执行，
  失败的命令仍会记录日志且不会中断后面的命令，命令仍按书写顺序且只执行一次。同一次点击中的附件领取现在先于命令执行，
  因此发放物品的附带命令不会再占用领取所需的背包格子。以命令形式输入的 `/mail read <序号>`
  不变（UltiKits/UltiMail#43）。
- `config/mail.yml` now writes its comments in the server's language. Twenty comments (every setting in the
  file) used to be Chinese-only, so a fresh install under `language: en` got a file with Chinese comments.
  Each is now a language-file key that the framework resolves in the server's `language` every time it
  writes the file, with an English and a Chinese entry in `lang/en.yml` and `lang/zh.yml`. On an existing
  server the comments the framework wrote on these twenty settings, the Chinese ones earlier versions wrote
  included, switch to the server's language at the next start, and after you change `language` and run
  a bare `/ul reload`; values are untouched, and a comment you wrote yourself is kept as you wrote it
  (UltiKits/UltiTools-Reborn#611) (UltiKits/UltiMail#42).
- `config/mail.yml` 的注释现在跟随服务器语言。此前有二十条注释（文件中的每个设置）只有中文，`language: en`
  的全新安装得到的文件注释是中文。现在每条注释都是一个语言文件键，框架每次写入文件时按服务器的 `language` 解析，
  `lang/en.yml` 与 `lang/zh.yml` 各有英文和中文条目。已有服务器上框架在这二十个设置上写下的注释（包括旧版本写下的中文注释）
  会在下次启动时、以及你修改 `language` 并执行不带参数的 `/ul reload` 后切换为服务器语言；设置值不受影响，你自己写的注释保持原样
  （UltiKits/UltiTools-Reborn#611）（UltiKits/UltiMail#42）。

- The attachment selector (`/sendmail <player> <subject> attach` for a sender with
  `ultimail.admin.multiattach`) now takes items by shift-click from your own inventory, into the first
  free attachment slot, and by dragging into the attachment area; before, both were refused and only a
  plain click placed an item. When the page already holds as many attachments as it accepts
  (`max-items`, at most 45), a shift-click or drag that would add one is refused with
  `Too many attachments! Maximum <n> items` and the stack stays in your inventory; for
  `/sendmail … attach` that limit is now `max-items` (default 27), the same limit the send is checked
  against, where the window used to allow 45. A drag into the bottom button row is still refused
  (UltiKits/UltiMail#32). This check replaces a shift-click guard that
  could never fire (UltiKits/UltiMail#26).
- 附件选择界面现在支持从自己背包 shift-click 放入物品（放进第一个空的附件格），也支持拖拽放入附件区域；此前两者都会被拒绝，
  只能逐个点击放入。界面中的附件已达上限（`max-items`，最多 45）时，会增加附件的 shift-click 或拖拽会被拒绝并提示上限，物品留在背包中；
  对 `/sendmail … attach` 而言，该上限现在就是 `max-items`（默认 27），与发送时的检查一致，此前窗口允许 45 个。
  拖入底部按钮行仍会被拒绝（UltiKits/UltiMail#32）。该检查取代了一个永远不会触发的 shift-click 守卫（UltiKits/UltiMail#26）。

- `/mail delete`, `/mail delall` and `/mail delread` no longer stop part-way when the storage cannot
  record a deletion. `/mail delete` answers `The mail could not be deleted because the storage did not
  record it. Please try again.`; `delall` and `delread` carry on with the other mails, report how many
  they deleted, and add `<n> mail(s) could not be deleted because the storage did not record it; they
  are still in your inbox. Please try again.` Before, a database error escaped the command after some
  mails were already deleted and the player saw only a generic error (UltiKits/UltiMail#38).
- 存储无法记录删除时，`/mail delete`、`/mail delall`、`/mail delread` 不再中途停止。`/mail delete` 会提示邮件没有被删除；
  `delall` 和 `delread` 继续处理其余邮件，报告已删除的数量，并另行提示有多少封因存储未能记录而没有被删除、仍在收件箱中。
  此前数据库错误会在部分邮件已删除后中断命令，玩家只看到通用错误（UltiKits/UltiMail#38）。

- A value inserted into a console line or a recall mail is shown exactly as written: every
  placeholder of the line is filled in one pass. Before, a value containing a later placeholder was
  rewritten — a server installed under a directory whose name contains `{KEY}` or `{REASON}` got a
  removed-key warning naming a path that does not exist, a failed recall email whose error text
  contained `{EMAIL}` named the wrong address, and a `recall.server-name` containing `{SENDER}` or
  `{PLAYER}` had it replaced in recall mails and emails (UltiKits/UltiMail#37).
- 控制台日志和召回邮件中插入的值按原样显示：同一行的所有占位符一次性替换。此前，值中若包含后面的占位符会被再次替换——
  安装目录名含 `{KEY}` 或 `{REASON}` 的服务器，已移除配置键警告会给出不存在的路径；召回电子邮件发送失败时，错误文本含
  `{EMAIL}` 会显示错误的地址；`recall.server-name` 含 `{SENDER}` 或 `{PLAYER}` 时会在召回邮件中被替换（UltiKits/UltiMail#37）。

- A mail's attachment and its attached commands are now recorded as claimed before they are handed
  over, and a claim that cannot be recorded is refused instead of being repeatable. When the storage
  cannot record the claim, `/mail claim` and the mailbox window answer
  `Your claim could not be recorded, so nothing was given. Please try again.` and give nothing; when it
  cannot record that the attached commands ran, none of them runs and the reader is told to read the
  mail again. An attached command that fails, or that the server reports as not run (an unknown command), is
  logged with the mail and the command, is not run again, and no longer stops the commands after it.
  `/mail claim` on an attachment that cannot be read now answers `This mail has no attachments!` instead of reporting 0 items claimed, and a storage error
  while marking a mail read is logged instead of aborting the read. A mail whose attached commands an
  earlier version left unfinished (a command that failed part-way, or a failed record) runs them once
  more when it is next read, then never again. For plugins that call `MailService`, `claimItems` keeps
  its signature and returns no items for a refused claim; the new `claimAttachment` also tells a
  refused claim apart from one with nothing to claim (UltiKits/UltiMail#31).
- 修复：邮件附件与附带命令先写入已领取记录再发放，记录写失败时拒绝领取，不再可以重复领取。存储无法记录领取时，`/mail claim`
  和收件箱界面会回复「领取记录无法保存，未发放任何物品，请重试。」且不发放任何物品；无法记录附带命令已执行时，一条命令都不执行，
  并提示读者重新阅读邮件。执行失败或被服务器报告为未执行（如未知命令）的附带命令会连同邮件和命令一起记入日志，不会再次执行，也不再阻止其后的命令。对无法读取的附件执行
  `/mail claim` 现在回复「这封邮件没有附件！」，而不是报告领取了 0 个物品；标记邮件已读时的存储错误会被记入日志，不再中断阅读。
  旧版本未执行完附带命令的邮件（命令中途失败或记录写入失败），下次阅读时会把这些命令再执行一次，之后不再执行。调用 `MailService` 的插件：
  `claimItems` 签名不变，被拒绝的领取返回空数组；新增的 `claimAttachment` 还能区分「被拒绝」与「无可领取」（UltiKits/UltiMail#31）。

- `/mail help` now lists `/mail sentgui`, and each help line shows its command once, as does the
  attach line of `/sendmail` help. Those lines used to print the command twice, because the language
  file's help text already starts with it (UltiKits/UltiMail#21).
- `language: en` now applies to the unread-mail notice another module can send through UltiMail's
  mail service, which was fixed Chinese text (UltiKits/UltiMail#21), and to everything `/recall`
  prints — the permission refusal, the progress and summary lines and its help — and to the recall
  mail and email text (UltiKits/UltiMail#22). The three commands' descriptions (shown by `/help`)
  follow `language` too.
- The join notification now shows the real unread count, one pair of brackets around
  `[Click to view]`, and colour where it used to show `&` codes: it read
  `&e[Mail] &fYou have &a{0} &funread mail(s)! [&e[Click to view]]`. Clicking it still opens the
  inbox (UltiKits/UltiMail#24).
- The enable line on the console now follows `language` (it looked up a Chinese sentence that no
  language file carried), and under `language: zh` the join notification's hover text comes from the
  Chinese language file (UltiKits/UltiMail#28). `language: zh` also applies to the console lines that
  were fixed English text: a failed mail read, claim, command run, update or item conversion, a
  failed recall email, the missing-UltiLogin line of `/recall`, a selector that cannot be closed when
  the module unloads (now logged through the module's own logger), and the warning about a key this
  version no longer reads. Their English wording is unchanged, except that the warning for a
  leftover `messages.new-mail` no longer says the notification leaves the count out.
- `/mail help` 现在会列出 `/mail sentgui`，而且每行帮助只显示一次命令，`/sendmail` 帮助中关于附件的那一行也是如此。
  此前这些行都会把命令打印两遍，因为语言文件里的帮助文本本身已经以命令开头（UltiKits/UltiMail#21）。
- `language: en` 现在对其他模块可通过 UltiMail 的邮件服务发送的未读邮件提醒生效（原先是写死的中文，UltiKits/UltiMail#21），
  也对 `/recall` 打印的全部内容生效——权限拒绝、进度与汇总行以及帮助——并对召回邮件和电子邮件的文本生效
  （UltiKits/UltiMail#22）。三个命令的描述（由 `/help` 显示）也跟随 `language`。
- 登录时的邮件提醒现在会显示真实的未读数量、`[Click to view]` 只有一对方括号，原先显示 `&` 代码的地方现在显示为颜色：
  此前它显示为 `&e[Mail] &fYou have &a{0} &funread mail(s)! [&e[Click to view]]`。点击它仍会打开收件箱
  （UltiKits/UltiMail#24）。
- 控制台上的启用日志现在跟随 `language`（它原先查找的是任何语言文件都没有的中文句子），`language: zh` 下登录提醒的
  悬停文本来自中文语言文件（UltiKits/UltiMail#28）。`language: zh` 也对原先写死为英文的控制台日志生效：读取、领取、
  执行命令、更新邮件或转换物品失败，召回电子邮件发送失败，`/recall` 找不到 UltiLogin 的提示、模块卸载时无法关闭附件选择界面（现在通过本模块自己的日志器输出），
  以及本版本不再读取的配置键的警告。它们的英文措辞不变，只是残留的 `messages.new-mail` 的警告不再说提醒会漏掉数量。

- Reloading this module (`/ul reload UltiMail`, or `/ul reload` for every module) now re-reads
  `config/mail.yml` and refreshes the language files, so an edited value such as
  `max-subject-length` applies to the next mail without a restart. Previously this module's reload
  method replaced the framework's and only logged a line, so neither step ran. UltiTools 6.3.0 also
  reports `@ConditionalOnConfig` drift and logs its own per-module reload line at this point
  (UltiKits/UltiMail#20).
- Unloading this module (`/upm uninstall UltiMail`) now runs the framework's command
  unregistration and then its listener unregistration, so the module's commands are really removed
  and its listeners stop firing. Its unload hook returns items from open attachment selectors before
  the listeners are removed. Previously this module's
  unload method replaced the framework's and only logged a line, so after `/upm uninstall UltiMail`
  both its commands and its listeners stayed active until the server restarted (UltiKits/UltiMail#20).
- An item placed in the attachment selector is now given back when that GUI is closed without
  clicking Confirm — the selector reached by `/sendmail <player> <subject> attach` for a sender
  holding `ultimail.admin.multiattach`, and by `/mail sendall <content> items`. Previously the item
  was destroyed: the module recognised the closing page by the inventory's holder, which the GUI
  library always leaves empty, so the code that gives items back could never run. The items come
  back exactly once, and any stack the sender's inventory no longer has room for is dropped at
  their feet instead of vanishing (UltiKits/UltiMail#27).
- The three other points where a mail attachment is handed back now also drop what no longer fits
  at the sender's feet instead of destroying it: the items above `max-items` when Confirm is
  clicked, a content prompt that ends without sending, and a send the server refuses (for
  example an unknown receiver). Each of these previously discarded whatever the sender's inventory
  could not hold (UltiKits/UltiMail#27).
- Unloading this module (`/upm uninstall UltiMail`) now hands back every item still sitting in an
  open attachment selector, and closes that selector, before the module stops listening. Previously
  those items were destroyed: the code that gives them back runs from an inventory-close event, and
  unloading the module unregisters its listeners, so no close event could reach it. An item placed
  in that GUI exists only in memory until the mail is created, which is why there was nothing to
  recover afterwards (UltiKits/UltiMail#27).
- An attachment waiting at the content prompt is now given back whenever that prompt ends without
  the mail being sent, however it ends: typing `cancel` in any capitalisation, the prompt's
  120-second timeout, the sender leaving the server, or another plugin ending the prompt.
  Previously only the exact lower-case word `cancel` gave it back. Typing `Cancel` or `CANCEL`
  ended the prompt by a different route, printed nothing at all, and destroyed the attachment —
  so a sender who held one copper ingot, ran `/sendmail <player> <subject> attach` and then typed
  `Cancel` was left with no ingot, nothing on the ground and no mail. The sender is now also told
  their send was cancelled on every one of those routes, instead of only some of them
  (UltiKits/UltiMail#27).
- 重载本模块（`/ul reload UltiMail`，或对所有模块执行 `/ul reload`）现在会重新读取 `config/mail.yml`
  并刷新语言文件，修改后的 `max-subject-length` 等配置无需重启即可对下一封邮件生效。此前本模块的
  重载方法替换了框架的重载方法且只输出一行日志，这两步都不会执行。UltiTools 6.3.0 还会在此时报告
  `@ConditionalOnConfig` 漂移并输出框架自身的模块重载日志（UltiKits/UltiMail#20）。
- 卸载本模块（`/upm uninstall UltiMail`）现在会先由框架注销命令，再注销监听器，本模块的命令会被真正移除，
  其监听器也不再触发。模块的卸载钩子会在监听器被移除之前归还打开着的附件选择界面中的物品。此前本模块的卸载方法替换了框架的卸载方法且只输出一行日志，
  因此执行 `/upm uninstall UltiMail` 后，其命令和监听器都会保持生效，直到服务器重启（UltiKits/UltiMail#20）。
- 放入附件选择界面的物品在未点击"确认"就关闭该界面时会被归还——该界面可由持有
  `ultimail.admin.multiattach` 的发送者执行 `/sendmail <玩家> <主题> attach`，或执行
  `/mail sendall <内容> items` 打开。此前物品会被销毁：模块通过容器 holder 判断关闭的是哪个界面，
  而 GUI 库打开界面时 holder 始终为空，因此归还物品的代码永远不会执行。现在物品只会被归还一次，
  发送者背包放不下的部分会掉落在其脚下，而不再消失（UltiKits/UltiMail#27）。
- 另外三处归还邮件附件的位置现在同样会把放不下的物品掉落在发送者脚下，而不再销毁：点击"确认"时超出
  `max-items` 的部分、内容输入在未发送的情况下结束、以及服务器拒绝发送（例如收件人不存在）。此前这三处
  都会丢弃发送者背包容纳不下的物品（UltiKits/UltiMail#27）。
- 卸载本模块（`/upm uninstall UltiMail`）现在会在模块停止监听之前，把仍留在打开着的附件选择界面中的
  每一件物品归还发送者，并关闭该界面。此前这些物品会被销毁：归还物品的代码由容器关闭事件触发，而卸载
  模块会注销其监听器，因此不会有任何关闭事件到达它。放入该界面的物品在邮件创建之前只存在于内存中，
  所以事后也无从恢复（UltiKits/UltiMail#27）。
- 等在内容输入提示处的附件，现在只要该提示在邮件未发出的情况下结束就会被归还，无论以何种方式结束：
  输入任意大小写的 `cancel`、该提示 120 秒超时、发送者离开服务器，或由其他插件结束该提示。此前只有
  输入全小写的 `cancel` 才会归还。输入 `Cancel` 或 `CANCEL` 会走另一条路径结束该提示，既不输出任何
  提示也会销毁附件——因此手持一个铜锭、执行 `/sendmail <玩家> <主题> attach` 后输入 `Cancel` 的发送者，
  既拿不回铜锭，地上也没有掉落物，邮件同样不存在。现在上述每一条路径都会告知发送者发送已取消，而不再
  只有其中一部分会告知（UltiKits/UltiMail#27）。

### Removed

- 27 language-file entries that no code displayed, from `lang/en.yml` and `lang/zh.yml`: the
  `gui_*` page and button words (the pages use UltiTools' own), the `delete_confirm_*` lines (there is
  no delete confirmation page), the `send_*` lines that other entries replaced (`input_content_prompt`,
  `mail_sent_success`, `error_no_item_in_hand`), `attachment_gui_title`, `lore_subject`,
  `lore_items_count`, `error_no_permission`, `sendall_no_permission` (a permission refusal comes from
  UltiTools' own message), `arg_number`, `arg_content` and `notify_mail_received` (the new-mail notice
  is `messages.mail-received` in `config/mail.yml`, whose built-in text is `mail_received`); and
  `notify_hover_hint` from `lang/en.yml`, whose text the join notification now reads from `notify_hover_text`.
- 从 `lang/en.yml` 与 `lang/zh.yml` 中移除 27 条从未被任何代码显示的条目：`gui_*` 翻页与按钮文字（页面使用 UltiTools 自带的）、
  `delete_confirm_*`（并不存在删除确认页面）、已被其他条目取代的 `send_*`（`input_content_prompt`、`mail_sent_success`、
  `error_no_item_in_hand`）、`attachment_gui_title`、`lore_subject`、`lore_items_count`、`error_no_permission`、
  `sendall_no_permission`（权限拒绝消息来自 UltiTools 自身）、`arg_number`、`arg_content` 与 `notify_mail_received`
  （新邮件提醒是 `config/mail.yml` 中的 `messages.mail-received`，其内置文本为 `mail_received`）；并从 `lang/en.yml` 中移除
  `notify_hover_hint`，登录提醒的悬停文本现在读取 `notify_hover_text`。

- The module's own console lines on unload and on reload (Chinese sentences meaning "UltiMail
  disabled!" and "UltiMail configuration reloaded!", printed in Chinese under either `language`
  setting), and the never-consulted `mail_disabled` and `mail_reloaded` language keys that
  described them. UltiTools 6.3.0 logs one reload line per module (`Module 'UltiMail' reloaded.`)
  (UltiKits/UltiMail#20).
- The `mail-expire-days` setting in `config/mail.yml` (default `30`). It never took effect in any
  version: nothing read it, this module has no mail expiry of any kind, and a mail was always kept
  until a player deleted it, whatever the value. Mail behaviour is unchanged. Removing the setting
  is not a rejection of mail expiry: a real implementation, which among other things has to decide
  what happens to a mail whose attachment was never claimed, is tracked as a feature request in
  UltiKits/UltiMail#34. A server upgraded from an earlier version keeps the key in its `mail.yml`,
  because the framework never deletes a key from an operator's file; while it is there, the module
  logs one warning at startup and on every reload of this module (`/ul reload` or
  `/ul reload UltiMail`), naming the file and the key, and the key can simply be deleted
  (UltiKits/UltiMail#23).
- The `messages.new-mail` and `messages.mail-sent` settings in `config/mail.yml`. Neither ever took
  effect: nothing read them, so editing them never changed what a player saw. The unread-mail
  notification on join and the confirmation a sender gets after sending already take their text
  from this module's language file, entries `notify_new_mail` and `mail_sent_success` in
  `lang/<language>.yml` beside the `config` folder, so they follow the server's `language` setting.
  To customise them, copy the official language file to one whose name starts with its language code and
  a hyphen (for example `lang/en-myserver.yml`), edit the entries there and set `language: en-myserver` in
  `plugins/UltiTools/config.yml`; an edit made in the official file itself is restored at the next start or module reload,
  the edited file kept as `.bak` (UltiKits/UltiTools-Reborn#616). Their placeholders differ from the removed keys': `notify_new_mail`
  carries `{0}` where the old key used `{COUNT}`, and `mail_sent_success` takes the receiver's
  name as `{RECEIVER}` (not `{PLAYER}`); text pasted across with the old placeholder is refused by
  the framework, which then uses the bundled text. The join notification now fills `{0}` with the
  unread count (UltiKits/UltiMail#24). Removing these unused settings does not change what players see.
  `messages.mail-received`, the setting
  for the message an online receiver gets when a mail arrives, is read and stays. A server upgraded
  from an earlier version keeps both removed keys in its `mail.yml`; while either is there, the
  module logs one warning for it at startup and on every reload of this module, naming the file,
  the key and the language entry that now holds the text, and the key can simply be deleted
  (UltiKits/UltiMail#23).
- 移除本模块在卸载与重载时输出的"UltiMail 已禁用！"与"UltiMail 配置已重载！"控制台行，以及未被使用的
  `mail_disabled`、`mail_reloaded` 语言键。UltiTools 6.3.0 会为每个模块输出一行重载日志
  （UltiKits/UltiMail#20）。
- 移除 `config/mail.yml` 中的 `mail-expire-days` 设置项（默认 `30`）。它在任何版本中都从未生效：没有任何代码
  读取它，本模块也没有任何形式的邮件过期，无论取值为何，邮件都会一直保留到玩家自行删除为止。邮件的行为不变。
  移除该设置项并不代表否决邮件过期功能：真正的实现需要决定的事情之一，是附件从未领取的邮件过期后如何处理，
  该功能请求由 UltiKits/UltiMail#34 跟踪。从旧版本升级的服务器，其 `mail.yml` 中仍会保留该键，因为框架从不删除
  运维文件中的键；只要该键还在，本模块会在启动时以及每次重载本模块时（`/ul reload` 或
  `/ul reload UltiMail`）记录一条警告，指出文件与键名，直接删除该键即可（UltiKits/UltiMail#23）。
- 移除 `config/mail.yml` 中的 `messages.new-mail` 与 `messages.mail-sent` 设置项。二者都从未生效：没有任何代码
  读取它们，修改它们从未改变玩家看到的内容。玩家登录时的未读邮件提醒，以及发送者发出邮件后收到的确认消息，
  本来就从本模块的语言文件读取文本——`config` 文件夹旁 `lang/<语言>.yml` 中的 `notify_new_mail` 与
  `mail_sent_success` 条目——因此会跟随服务器的 `language` 设置。要自定义它们，请把官方语言文件复制为以其语言代码加连字符开头的文件
  （例如 `lang/zh-myserver.yml`），在副本中修改这些条目，并在 `plugins/UltiTools/config.yml` 中设置 `language: zh-myserver`；
  直接修改官方文件的改动会在下次启动或模块重载时被恢复，修改过的文件保留为 `.bak`（UltiKits/UltiTools-Reborn#616）。这两个条目的占位符与被移除的
  键不同：`notify_new_mail` 使用 `{0}`（旧键为 `{COUNT}`），`mail_sent_success` 以 `{RECEIVER}`
  （而非 `{PLAYER}`）表示收件人名称；照搬旧占位符的文本会被框架拒绝，并改用内置文本。登录提醒现在会把未读数量
  填入 `{0}`（UltiKits/UltiMail#24）。移除这些未使用的设置不会改变玩家看到的内容。
  同一段中的 `messages.mail-received`（在线收件人收到新邮件时看到的消息）会被读取，予以保留。从旧版本升级的
  服务器，其 `mail.yml` 中仍会保留这两个被移除的键；只要其中任一个还在，本模块会在启动时以及每次重载本模块时
  为它记录一条警告，指出文件、键名以及现在保存该文本的语言条目，直接删除该键即可（UltiKits/UltiMail#23）。

## [1.1.0] - 2026-02-18

- First and only release of this repository. The repository has been at `1.1.0` since its initial commit, and
  no 1.0.0 was ever published from it, so the number does not mark a step from an earlier release. It was
  chosen before the module version rules (UltiKits/UltiTools-Dev-Doc#7 and #12) were written; those rules apply
  from the next release on (UltiKits/UltiMail#7). This release declared `api-version: 620`, although its JAR
  already used framework methods that exist only from UltiTools 6.2.1. The README's update log lists what it
  contains.
- 本仓库首个也是唯一一个发布版本。仓库从初始提交起即为 `1.1.0`，从未发布过 1.0.0，因此这个版本号并不表示相对某个更早
  发布的升级。它是在模块版本号规范（UltiKits/UltiTools-Dev-Doc#7 与 #12）落地之前定的；规范从下一版起适用
  （UltiKits/UltiMail#7）。该版本声明的是 `api-version: 620`，但其 JAR 已经使用了 UltiTools 6.2.1 起才有的框架方法。
  其包含的功能见 README 的更新日志。
