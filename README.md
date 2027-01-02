# UltiMail

[![UltiTools-API](https://img.shields.io/badge/UltiTools--API-7.17.0%2B-blue)](https://github.com/UltiKits/UltiTools-Reborn)

UltiMail 是基于 UltiTools-API 框架开发的游戏内邮件系统插件模块，支持玩家之间发送邮件、附带物品，以及管理员群发功能。

## ✨ 功能特性

- 📬 **完整的邮件系统** - 发送、接收、阅读、删除邮件
- 📦 **物品附件支持** - 可以将物品作为附件发送给其他玩家
- 🖥️ **图形化界面** - 分页式收件箱/发件箱 GUI
- 📢 **群发邮件** - 管理员可向全服玩家群发邮件（支持多物品附件）
- 🔔 **登录通知** - 玩家进服并能走动后提示未读邮件数量（可点击打开收件箱）；有登录插件时在登录之后提示
- 🗑️ **批量删除** - 一键删除所有邮件或已读邮件
- ⚙️ **命令执行 API** - 支持邮件携带命令（收件人阅读邮件时触发）
- 🌐 **多语言支持** - 内置中英文语言包

## 📋 命令

### 玩家命令

| 命令 | 权限 | 描述 |
|------|------|------|
| `/mail inbox` | `ultimail.use` | 查看收件箱列表 |
| `/mail read` | `ultimail.use` | 打开收件箱 GUI |
| `/mail read <编号>` | `ultimail.use` | 阅读指定邮件 |
| `/mail sent` | `ultimail.use` | 查看发件箱列表 |
| `/mail sentgui` | `ultimail.use` | 打开发件箱 GUI |
| `/mail claim <编号>` | `ultimail.use` | 领取邮件附件 |
| `/mail delete <编号>` | `ultimail.use` | 删除指定邮件 |
| `/mail delall` | `ultimail.use` | 删除所有邮件 |
| `/mail delread` | `ultimail.use` | 删除所有已读邮件 |
| `/sendmail [<玩家>]` | `ultimail.send` | 打开写信页，可先填好收件人 |
| `/sendmail <玩家> <标题>` | `ultimail.send` | 填好收件人和标题，直接写正文 |
| `/sendmail <玩家> <标题> attach` | `ultimail.send` | 同上，并附上手中的物品（有 `ultimail.admin.multiattach` 时先打开选择界面） |
| `/sendmail --chat <玩家> <标题> [attach]` | `ultimail.send` | 在聊天里输入正文，适合打不开窗口的客户端 |

### 管理员命令

| 命令 | 权限 | 描述 |
|------|------|------|
| `/mail sendall <内容>` | `ultimail.use` + `ultimail.admin.sendall` | 向全服玩家群发邮件 |
| `/mail sendall <内容> items` | `ultimail.use` + `ultimail.admin.sendall` | 群发带附件邮件（打开选择 GUI） |
| `/mail recall [message...]` or `/callback [message...]` | `ultimail.recall` plus OP or `ultimail.recall.admin` | Send offline players in-game mail with the configured text or a custom message. |

Both broadcast commands require `ultimail.use` and `ultimail.admin.sendall`. Recall has separate permissions.

**Administrator migration (#87)**

Recall sends one in-game mail to each offline player with a Bukkit name or a UUID listed as a
recipient in stored mail. Players without either are skipped. A custom message replaces the body
and keeps the configured subject. Old `email.*` settings in `config/mail.yml` are ignored and can be removed.
The summary shows known players, in-game deliveries and any failures.

Replace standalone `/recall` in scripts, command blocks and console jobs with `/mail recall`.
UltiEssentials can now own `/recall` for a different operation. UltiMail registers `/callback`
separately, so existing callback scripts still work. Neither recall route requires `ultimail.use`. Use `/mail recall help` or `/callback help`
to check usage without sending mail. In custom `mail.help.recall.default` and
`mail.help.recall.custom` translations, use `<command>` for the full command including the slash.
This lets each help page show its own route if another plugin owns the other command.

## 🔐 权限节点

| 权限 | 描述 | 默认 |
|------|------|------|
| `ultimail.use` | 使用 `/mail`（包括查看收件箱） | OP |
| `ultimail.send` | 使用 `/sendmail` 发送邮件 | OP |
| `ultimail.admin.sendall` | 群发邮件 | OP |
| `ultimail.admin.multiattach` | 发送邮件时使用多物品附件 GUI | OP |

普通玩家需要显式授予相应权限。只需查看收件箱的玩家授予 `ultimail.use`，需要发送邮件的玩家授予
`ultimail.send`。

## 📦 安装

1. 确保服务器已安装 [UltiTools-API](https://github.com/UltiKits/UltiTools-Reborn) 7.17.0 或更高版本（UltiTools-API 7.17.0 or later；本模块声明 `api-version: 71700`，更早的框架会拒绝加载它）
2. 将 `UltiMail.jar` 放入 `plugins/UltiTools/plugins/` 目录
3. 重启服务器（`/ul reload` 只重载配置，不会加载新的模块 JAR）

**或通过 UPM 安装:**
```
/upm install UltiMail
```

### Upgrading from 5.1.x / 从 5.1.x 升级

- Update UltiTools-API to 7.17.0 or later first, then stop the server, replace the UltiMail JAR and start it. Settings and stored mail need no migration.
- `/sendmail <player> <subject>` now opens a window. Scripts, macros and bots that answer the chat prompt need `/sendmail --chat <player> <subject> [attach]`, which asks for the message in chat as before.
- Bare `/sendmail` opens an empty page. `/sendmail help` shows the help.
- Broadcast mail takes its subject from `mail.sendall.subject`. If you changed `mail.sendall.sent` to set the subject, set the new key.

- 先把 UltiTools-API 更新到 7.17.0 或更高版本，再停服替换 UltiMail JAR 并启动。配置和已存邮件无需迁移。
- `/sendmail <玩家> <标题>` 现在会打开窗口。靠聊天输入正文的脚本、宏和机器人要改用 `/sendmail --chat <玩家> <标题> [attach]`，之后的聊天输入和以前一样。
- 单独输入 `/sendmail` 会打开空白的写信页，查看帮助用 `/sendmail help`。
- 群发邮件的标题改由 `mail.sendall.subject` 决定。如果用 `mail.sendall.sent` 改过标题，请改设新键。

## ⚙️ 配置文件

### 主配置 (`config/mail.yml`)

```yaml
# 是否在玩家登录时通知未读邮件
notify-on-join: true

# 登录通知最短延迟（秒，0-60）；玩家走出第一步后才提示
notify-delay: 3

# 新邮件通知消息模板
messages:
  mail-received: "&e[邮件] &f你收到了来自 &a{SENDER} &f的新邮件！"
```

### Optional mail expiry

Expiry is off by default. In `plugins/UltiTools/pluginConfig/UltiMail/config/mail.yml`,
set the new setting below, then run `/ul reload UltiMail`:

```yaml
expiry:
  retention-days: 0 # 0 = disabled; choose 1-365 to enable
```

With `retention-days: 30`, a background pass every 1200 server ticks (about one minute at normal
speed, first pass one minute after load) permanently removes mail that was sent at least 30 full
24-hour days ago **only if it is read and has no unclaimed items or unexecuted commands**. The shared
row is removed from both inbox and sentbox, even if one side has not deleted it. Unread mail and mail
with pending items or commands are retained indefinitely; expiry never returns, grants or executes
attachments. Already recorded command attempts count as executed, even when a command was rejected.
Mail stays visible until the pass removes it. This is an asynchronous full-table scan, not a bounded
batch; very large tables still require storage capacity planning. With JSON storage, deletions follow
the framework's normal cache-flush durability contract.

Stop the server and back up mail storage before opting in (while the server runs, a copied file can lack the
newest mail): enabling applies to existing mail as well as new mail, using
its original sending time. Setting `0` and reloading stops future passes from deleting mail; it does
not recover rows already removed, and a pass already running finishes with its previous setting.
The old `mail-expire-days` key is **still ignored** (and warned about). An old `mail-expire-days: 30`
never enables the new feature and is not migrated or overwritten. A failed scan or deletion is logged
and retried on the next pass; a failed deletion does not stop other eligible mail being removed.
A mailbox GUI opened before a purge can still show the removed mail's text until reopened; it cannot
claim pending value from expiry because such mail is never eligible for deletion.

邮件过期默认关闭。主动设置新键 `expiry.retention-days` 为 `1-365` 并执行 `/ul reload UltiMail` 后，
后台每 1200 tick 检查一次，只永久删除自发送起达到天数、已读且没有待领取物品或待执行命令的邮件，
收件箱和发件箱共用的记录会一起删除。未读邮件和仍有待领取附件或待执行命令的邮件始终保留。
旧的 `mail-expire-days: 30` 仍无效，不会自动启用或迁移。启用前请先停服再备份
（服务器运行时复制的文件可能缺少最新的邮件）；改回 `0` 只停止后续清理，
不能恢复已删邮件，正在运行的一轮仍按原设置完成。这里的天数从发送时间计算，每天为 24 小时。

## ⚠️ Known limitations / 已知限制

**Writing a mail without the panel pack.** On a small screen, such as 1280x720 at GUI scale 3, the page for the
message has to be scrolled to reach Send, and the button covers about two pixels of the character count below the
text. The client draws this page itself and gives the text field a fixed height.

**不装面板资源包时写信。** 小屏幕（如 1280x720、界面尺寸 3）上，正文页要往下滚动才能看到「发送」，按钮还会盖住正文下方字数约 2 像素。
这一页由客户端绘制，输入框高度固定。

**Shared database: older UltiMail versions can undo a sender's deletion.** UltiMail 3.0.0 and earlier store a
whole mail when its receiver reads it, claims its items or runs its commands. If such a server shares a database
with another server, a mail whose sender's copy a third-party plugin has deleted through the other server can
reappear in the sender's sentbox (UltiMail's own commands delete only the receiver's copy). The same can happen
when another plugin stores whole `MailData` rows itself instead of calling `MailService`. Update UltiMail on all servers that share the database at the same time. This version changes only
the state that an action is about, so an inbox that was opened earlier no longer undoes the deletion
(UltiKits/UltiMail#47).

**共享数据库：旧版 UltiMail 可能撤销发件人的删除。** UltiMail 3.0.0 及更早版本在收件人阅读邮件、领取附件或触发附带命令时，
会写回整封邮件。这样的服务器若与另一台服务器共用数据库，第三方插件在另一台服务器上删除的发件人一侧邮件可能重新出现在
发件箱中（UltiMail 自带命令只删除收件人一侧）。其他插件不调用 `MailService`、自行写回整条 `MailData` 记录时也可能如此。请同时更新共用该数据库的所有服务器上的 UltiMail。本版本只修改
当前操作涉及的状态，之前打开的收件箱不会再撤销该删除（UltiKits/UltiMail#47）。

**Status columns edited outside UltiMail.** UltiMail stores `read_status`, `claimed_status`, `commands_executed`,
`deleted_by_sender` and `deleted_by_receiver` in `mail_messages` as 0 or 1. If a manual edit or an external
script leaves `NULL` or text in one of them, items of that mail cannot be claimed, its attached commands do not
run and it cannot be deleted. The log says `other writes kept changing mail <id>`. To repair the mail, stop
every server that uses the database, back it up and set that column to 0 (no) or 1 (yes). If you do not know
whether items were handed over or commands ran, check the server logs before you set `claimed_status` or
`commands_executed` to 0. Rows written by UltiMail itself are not affected (UltiKits/UltiMail#130).

**在 UltiMail 之外改过的状态列。** UltiMail 在 `mail_messages` 表中用 0 或 1 保存 `read_status`、`claimed_status`、
`commands_executed`、`deleted_by_sender` 和 `deleted_by_receiver`。若手工修改或外部脚本把其中某列写成 `NULL` 或文字，
这封邮件的附件无法领取，附带命令不会执行，邮件也无法删除，日志会出现 `other writes kept changing mail <邮件 ID>`。
修复时，先停止使用该数据库的所有服务器并备份，再把该列改为 0（否）或 1（是）。若不确定附件是否已发放或命令是否已执行，
把 `claimed_status` 或 `commands_executed` 改为 0 之前，请先查看服务器日志。UltiMail 自己写入的记录不受影响
（UltiKits/UltiMail#130）。

**A stop can take longer when MySQL accepts connections but does not answer writes.** For each mail whose attached
commands were about to run when the server stops, and for each broadcast that is still storing its mails, UltiMail
waits for one write: up to about 60 seconds with the default `mysql.socketTimeout` of 30 seconds, because closing a TLS connection can take as long again. Without TLS
it is about 30 seconds. The driver uses TLS when MySQL offers it. Usually this is no mail or one
(UltiKits/UltiMail#131). A running server can pause in the same way, for example while it stores a `/sendmail` mail
or the first mail of `/mail sendall <content> items` (UltiKits/UltiMail#143).

**MySQL 能连接但不响应写入时，停服可能变慢。** 停服时每有一封附带命令正要执行的邮件，或一次仍在存入邮件的群发，UltiMail 就要等待一次写入。`mysql.socketTimeout`
默认为 30 秒，而关闭 TLS 连接可能再等同样长的时间，因此最长约 60 秒；不使用 TLS 时约 30 秒。只要 MySQL 支持，驱动就会使用 TLS。
通常没有或只有一封（UltiKits/UltiMail#131）。服务器运行期间也可能这样停顿，例如存入 `/sendmail` 的邮件
或 `/mail sendall <内容> items` 的第一封邮件时（UltiKits/UltiMail#143）。

**A broadcast does not continue after a restart.** If the server stops while `/mail sendall` is still storing its
mails, the mails that are stored stay valid and the others are not sent. The server log then has a WARNING that starts
with `The broadcast of <player>`: it says how many mails are stored and lists the UUIDs of the players who did not
get one. Attached items are not returned, because the stored mails hold them (UltiKits/UltiMail#143).

**群发不会在重启后继续。** `/mail sendall` 仍在存入邮件时服务器停止，已存入的邮件有效，其余的不会发送。服务器日志会有一条以
`The broadcast of <玩家>` 开头的 WARNING，写明已存入多少封，并列出没有收到邮件的玩家 UUID。附带的物品不会退还，因为它们
在已存入的邮件中（UltiKits/UltiMail#143）。

**Returned items that do not fit are dropped.** When UltiMail returns items, for example the attachment of a cancelled
`/sendmail`, the unused items of the attachment selector or a broadcast that was not sent, what does not fit in the
inventory is dropped at the player's feet. As of UltiTools-API 7.10.1, only that player can pick these items up,
so we recommend updating the framework.

**退还的物品放不下时会掉落。** UltiMail 退还物品时（例如取消 `/sendmail` 后的附件、附件选择界面中未使用的物品，或未发出的群发），
背包放不下的部分掉落在玩家脚下。从 UltiTools-API 7.10.1 起，这些物品只有该玩家本人能捡起，建议更新框架。

**`messages: {}` adds two extra WARNINGs (non-`zh` servers).** UltiMail ships a default for
`messages.mail-received` in `config/mail.yml`. If you deliberately write the whole `messages` section as an
explicit empty value (`messages: {}`, `messages: ~` or `messages: null`), the file is never changed: UltiMail runs
on its default text, and on a server whose `language` is not `zh` the log shows three WARNINGs instead of one.
The first is the framework's own ("the section messages is written as an explicit empty value, which the
framework does not change"). The other two come from UltiMail's own start-up save, which the framework declines:
"the module's changes to 'messages.mail-received' were not written ..." when the server starts, and
"... holds module UltiMail changes that were never saved; they are not written and are dropped ..." when the
server stops. On a `zh` server the default text already equals the server-language text, so UltiMail has nothing
to save and only the framework's single WARNING appears. Nothing is lost and nothing is overwritten. To have the
defaults put back, leave the line ending after the colon (`messages:` and nothing else; `~` and `null` count as
an explicit empty value), or write the keys you want under it (`mail-received: ...`); to stay quiet, do not
write an empty value for a section that has defaults. This is documented rather than worked around in code
because it only occurs when an operator writes an explicit empty value on purpose (UltiKits/UltiMail#48).

**`messages: {}` 会多出两条 WARNING（仅限 `language` 不是 `zh` 的服务器）。** UltiMail 在 `config/mail.yml` 中为
`messages.mail-received` 提供默认值。若你特意把整个 `messages` 段写成显式空值（`messages: {}`、`messages: ~` 或
`messages: null`），文件不会被改动：UltiMail 使用默认文本。服务器 `language` 不是 `zh` 时，日志中会出现三条
WARNING 而不是一条。第一条来自框架（"该段被写成显式空值，框架不会更改它"）；另外两条来自 UltiMail 自己的启动保存被框架
拒绝："模块对 'messages.mail-received' 的更改未写入"（服务器启动时），以及服务器停止时的"有从未保存的
更改，将被丢弃"。`language` 为 `zh` 时，默认文本本身就是服务器语言的文本，UltiMail 无需保存，只会出现框架的一条
WARNING。不会丢失任何内容，也不会覆盖你的配置。想让默认值被补回，请让该行在冒号后结束（`messages:` 后不写任何内容；
`~` 和 `null` 同样算显式空值），或在其下写出你想要的键（`mail-received: ...`）；想避免这些警告，请不要为带有默认值的段
写空值。这只在运维人员有意写下显式空值时出现，因此只在文档中说明，不在代码中绕过（UltiKits/UltiMail#48）。

**A mail text whose last word is `items` or `attach`.** The mail content of `/mail sendall` and the subject of
`/sendmail` may hold several words. A final word `items` (for `/mail sendall`) or `attach` (for `/sendmail`) is
read as the attachment switch, not as text: `/mail sendall Server restart items` broadcasts "Server restart" with
attachments, and `/sendmail Alex Meeting attach` sends the subject "Meeting" with an attachment. A content or
subject that should itself end with that word cannot be sent as written; reword it (for example
`... items list`). The flag word on its own, or no text at all, sends nothing and shows the command's usage.

**以 `items` 或 `attach` 结尾的邮件文字。** `/mail sendall` 的内容和 `/sendmail` 的标题可以包含多个词。最后一个词若是
`items`（`/mail sendall`）或 `attach`（`/sendmail`），会被当作附件开关而不是文字：`/mail sendall Server restart items`
群发内容为“Server restart”的带附件邮件，`/sendmail Alex Meeting attach` 发送标题为“Meeting”的带附件邮件。若内容或标题
本身就要以这个词结尾，无法按原样发送，请换一种写法（例如 `... items list`）。只写这个词、或什么文字都不写时，不会发送，
并显示该命令的用法。

## 🖼️ GUI 预览

### 收件箱和发件箱

- 用 `/mail read` 打开收件箱，或用 `/mail sentgui` 打开发件箱。每页最多 8 封，有「写信」按钮时 7 封。面板中同一页的玩家名字左对齐，有长名字时整列加宽。悬停可看完整名字、时间和预览，收纳袋图标表示附件待领取。没有面板材质包时显示普通对话框，列表按钮使用白字，用 ✉ 标记待领附件。
- 选中邮件可在对话框中分页查看全文和附件明细，点「返回列表」回到原页。发件箱只供查看。
- 打开收件箱中的邮件会标为已读并触发待执行的命令。需要物品时另点「领取附件」，请预留背包空位。
- 有 `ultimail.send` 权限时，收件箱有「写信」，玩家来信有「回复」。「删除」会先确认；附件没领取的信要先领取才能删除。

### 写信页

- 第一页填收件人和标题，也可以点「添加附件」放入物品；点「下一步」写正文。「改标题和附件」回到第一页，已写的内容都会保留。
- 没有 `ultimail.admin.multiattach` 时可附 1 组物品，有则最多 `max-items` 组。
- 发送被拒时页面会说明原因，文字和附件都还在。关闭页面、断线或死亡会退回附件，但不保留文字。
- 客户端无法显示对话框时，写信用 `/sendmail --chat`；收信先用 `/mail inbox` 查看收件箱编号，再用 `/mail read <编号>` 阅读正文或 `/mail claim <编号>` 领取附件。`/mail sent` 可查看发件列表，阅读已发邮件全文需要客户端支持对话框。

### 附件选择 GUI

- 从写信页点「添加附件」打开，确定或取消后都回到写信页。有 `ultimail.admin.multiattach` 时，`/sendmail <玩家> <标题> attach` 会先打开它。
- 上方 45 格都能放物品。底栏中央的纸张显示已选组数和实际可放上限（最多 45 组），每个非空格算一组。
- 用普通左键或右键点击左侧屏障取消并退回物品，点击右侧绿宝石确定选择。Shift 点击、数字键等操作不会触发这两个按钮。用 `--chat` 写信时接着输入正文，群发则继续处理已输入的内容。
- 如果新窗口替换了旧窗口，紧接着断线，两个窗口里尚未确认的物品都会退回一次。

## 🔌 API 使用

### 获取 MailService

独立的 Bukkit 或 Paper 插件只需使用下方的 UltiTools-API 编译依赖。在 Bukkit `plugin.yml` 中设置
`depend: [UltiTools]`，并在 UltiMail 模块加载后获取服务。

```java
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.services.GameMailService;

UltiToolsPlugin module = UltiToolsPlugin.getPluginManager().getPluginList().stream()
    .filter(plugin -> "UltiMail".equals(plugin.getPluginName()))
    .findFirst()
    .orElseThrow(() -> new IllegalStateException("UltiMail is not loaded"));
GameMailService gameMail = module.getBeanRegistry().getBean(GameMailService.class);
boolean sent = gameMail.sendSystemMail("targetPlayer", "系统通知", "服务器将于今晚维护");
```

`GameMailService` 支持单独发送邮件（可附物品）、发送系统邮件、查询未读数和通知玩家。
群发、读取邮件列表和附加命令使用下面的 `MailService`。

下面的 `MailService` 示例适用于与 UltiMail 共用模块类加载器的 UltiTools 模块。
将 `UltiMail.jar` 加入编译类路径，在模块的 `plugin.yml` 中设置 `loadAfter: [UltiMail]`，
并在 UltiMail 加载后获取服务。部署时将 UltiMail 作为独立模块安装。

```java
import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;

UltiMail module = UltiToolsPlugin.getPluginManager().getPluginList().stream()
    .filter(UltiMail.class::isInstance)
    .map(UltiMail.class::cast)
    .findFirst()
    .orElseThrow(() -> new IllegalStateException("UltiMail is not loaded"));
MailService mailService = module.getBeanRegistry().getBean(MailService.class);
```

### 发送邮件

请分别运行以下示例。同一发送者成功发送邮件后，需等待 `send-cooldown` 设定的时间再发送下一封。

```java
// 发送纯文本邮件
boolean success = mailService.sendMail(
    senderPlayer,           // 发送者
    "targetPlayer",         // 接收者名称
    "邮件标题",             // 标题
    "邮件内容",             // 内容
    null                    // 无附件
);

// 发送带物品附件的邮件
ItemStack[] items = new ItemStack[] { itemStack1, itemStack2 };
mailService.sendMail(sender, "target", "标题", "内容", items);

// Attach a trusted, administrator-defined reward.
List<String> commands = List.of("console:minecraft:give %player% minecraft:diamond 1");
mailService.sendMail(sender, "target", "标题", "内容", items, commands);
```

接收者不在线、服务器也没有缓存其名称时，按名称发送会在当前线程查询，可能要等待网络。在主线程发送前，请先用
`resolveReceiver` 查到 UUID。它在后台查询，然后回到主线程继续；请在回调里再扣除物品：

```java
mailService.resolveReceiver(sender, "target", receiverUuid ->
    mailService.sendMail(sender, receiverUuid, "target", "标题", "内容", items));
```

返回 `false` 表示邮件没有存入，可以把物品退还给玩家。抛出 `DataAccessException` 表示无法确认邮件是否已存入：
等数据库恢复后，先按服务器日志中的邮件 ID 核对，再决定是否退还或重发，否则物品可能重复。`GameMailService` 的发送方法规则相同。

### 群发邮件

```java
// Broadcast asynchronously to all other players without attachments.
mailService.sendToAll(senderPlayer, "服务器将于今晚维护", null);
```

### 查询邮件

```java
// 获取未读邮件数
int count = mailService.getUnreadCount(playerUUID);

// 获取收件箱
List<MailData> inbox = mailService.getInbox(playerUUID);

// 获取发件箱
List<MailData> sentbox = mailService.getSentMails(playerUUID);
```

### 领取附件

```java
// Get the list once, before the first claim.
for (MailData mail : mailService.getInbox(player.getUniqueId())) {
    MailService.ClaimResult result = mailService.claimAttachment(mail, player);
}
```

Call `claimAttachment` on the server thread. What does not fit in the inventory is kept in the player's mailbox as a new
unclaimed mail named `Returned items`, so process only the list of mails that you got before the first claim.

请在主线程调用 `claimAttachment`。背包放不下的部分会作为一封新的未领取邮件「退还的物品」保存在玩家的邮箱中，所以请只处理
调用前取到的邮件列表。

### 命令执行模式

收件人通过 `/mail read <编号>` 或在收件箱 GUI 中打开邮件时，会触发附带的命令。命令中的
`%player%` 会替换为收件人的名称。以 `console:` 开头的命令由控制台执行，只应附加由可信管理员定义
的此类命令。没有此前缀的命令以收件人的身份执行。

系统在执行命令前先写入「已执行」标记。如果写入失败，命令不会执行，再次阅读邮件可以重试。
如果命令已提交执行但被服务器拒绝，再次阅读邮件时不会自动重试该命令。

```java
List<String> commands = List.of("console:minecraft:give %player% minecraft:diamond 1");
mailService.sendMail(sender, receiverName, subject, content, items, commands);

// To invoke manually, pass the recipient Player first.
mailService.executeMailCommands(player, mail);
```

### MailData 实体

下面列出 `MailData` 的主要字段。

```java
public class MailData extends BaseDataEntity<String> {
    private String senderUuid;  // Sender UUID, or null for system mail
    private String receiverUuid; // Receiver UUID as text
    private String senderName;  // 发送者名称
    private String receiverName;// 接收者名称
    private String subject;     // 标题
    private String content;     // 内容
    private String items;       // Base64 编码的物品数组
    private String commands;    // JSON 格式的命令列表
    private boolean read;       // 是否已读
    private boolean claimed;    // 附件是否已领取
    private boolean commandsExecuted; // 命令是否已执行
    private long sentTime;      // Send time in milliseconds since the Unix epoch
}
```

从邮件对象 `mail` 读取发送者标识、接收者 UUID 和发送时间。玩家发送的邮件使用 UUID 字符串作为
发送者标识。系统邮件（包括召回邮件）的发送者标识是 `null`；4.0.0 及更早版本存入的召回邮件则是 `"SYSTEM"`。
将发送者标识解析为 UUID 前，请先区分这两种情况。

```java
String senderUuid = mail.getSenderUuid();
String receiverUuid = mail.getReceiverUuid();
long sentTime = mail.getSentTime();
```

## 🔄 与旧版 UltiTools 的区别

| 功能 | UltiTools 5.x | UltiMail 6.x |
|------|---------------|--------------|
| 命令系统 | 手动注册 | 注解驱动 |
| 数据存储 | 文件/MySQL 混合 | DataOperator ORM |
| GUI | InventoryManager | BasePaginationPage |
| 群发邮件 | ❌ | ✅ |
| 批量删除 | ❌ | ✅ |
| 命令执行 | ❌ | ✅ API |
| 可点击通知 | ❌ | ✅ Adventure API |
| 多物品附件 | ❌ | ✅ 管理员 |

## 📁 文件结构

```
UltiMail/
├── src/main/java/com/ultikits/plugins/mail/
│   ├── UltiMail.java              # 主类
│   ├── commands/
│   │   ├── MailCommand.java       # /mail 命令
│   │   └── SendMailCommand.java   # /sendmail 命令
│   ├── config/
│   │   └── MailConfig.java        # 配置实体
│   ├── entity/
│   │   └── MailData.java          # 邮件数据实体
│   ├── gui/
│   │   ├── MailboxGUI.java        # 收件箱 GUI（含回复和删除）
│   │   ├── ComposePage.java       # 写信页
│   │   ├── SentboxGUI.java        # 发件箱 GUI
│   │   └── AttachmentSelectorPage.java # 附件选择 GUI
│   ├── listener/
│   │   ├── ItemNameListener.java          # 提前加载玩家语言的物品名
│   │   ├── MailNotifyListener.java        # 登录通知
│   │   └── AttachmentSelectorQuitListener.java # 退出时结算附件选择页
│   └── service/
│       └── MailService.java       # 邮件服务
└── src/main/resources/
    └── messages/
        ├── zh.yml                 # 中文消息目录（MiniMessage + 具名参数）
        └── en.yml                 # English message catalogue (MiniMessage, named arguments)
```

## 🛠️ 开发依赖

```xml
<dependency>
    <groupId>com.ultikits</groupId>
    <artifactId>UltiTools-API</artifactId>
    <version>7.17.0</version>
    <scope>provided</scope>
</dependency>
```

### Compatibility verification / 兼容性核查

The dependency above is a build input; `plugin.yml`'s `api-version: 71700` is the framework level
checked at module load. Matching those declarations is not, by itself, a complete binary-compatibility proof.
UltiTools-API [7.17.0 is available on Maven Central](https://repo.maven.apache.org/maven2/com/ultikits/UltiTools-API/7.17.0/),
so the example uses the released dependency, not a snapshot.

The historical check recorded in [#50](https://github.com/UltiKits/UltiMail/pull/50) compared only
`Methodref` and `InterfaceMethodref` entries, with its 6.3.0 result taken against a local
6.3.0-SNAPSHOT build. It showed that `DataOperator.updateCounted` was absent from 6.2.1 and 6.2.5;
it did **not** check class or field references, or establish that every reference resolves against the
released 6.3.0 JAR. [#51](https://github.com/UltiKits/UltiMail/issues/51) records that limitation.

上面的依赖是构建输入；模块加载时检查的框架级别来自 `plugin.yml` 的 `api-version: 71700`，两者一致并不等于
完整的二进制兼容性证明。7.17.0 正式版已在 Maven Central 上可用，示例用的是正式版依赖而不是快照。旧检查只比较方法引用，6.3.0 一栏使用的是本地
SNAPSHOT；它证明旧框架缺少 `DataOperator.updateCounted`，但未核查类和字段引用，也未证明正式版能解析所有引用。

**2.1.0 reference audit.** The 2.1.0 JAR was checked with the framework's `LinkageAudit` (shipped in
UltiTools-API 6.4.0), which resolves every class, field and method reference the module makes into the
Paper/Bukkit/Adventure and UltiTools namespaces, by JVM descriptor and including interface methods and
inherited members. Against the **released** UltiTools-API 6.3.0 JAR with the Paper 1.21.11 API, nothing is
unresolved; all 19 UltiTools classes the module references exist in 6.3.0. Against UltiTools-API 6.4.0 with
the Paper 1.21.11 API and with the Paper 1.19.2 API, nothing is unresolved either. Reflection and
behaviour behind unchanged signatures are outside such an audit.

**2.1.0 引用核查。** 2.1.0 的 JAR 用框架自带的 `LinkageAudit`（UltiTools-API 6.4.0 起提供）核查过：它按 JVM 描述符
解析模块对 Paper/Bukkit/Adventure 与 UltiTools 的每个类、字段和方法引用（含接口方法和继承成员）。对照**正式版**
UltiTools-API 6.3.0 JAR 与 Paper 1.21.11 API，没有未解析的引用，模块引用的 19 个 UltiTools 类在 6.3.0 中都存在；
对照 UltiTools-API 6.4.0 与 Paper 1.21.11 API、Paper 1.19.2 API，同样没有未解析的引用。反射以及签名不变的行为变化
不在这类核查范围内。

**5.1.0 reference audit.** The clean-build candidate `UltiMail-5.1.0.jar` (SHA-256
`4de76abe041814540f92e5f057a378b9abb7ae935717698f1d774fa17f62ca76`) was checked against the
released UltiTools-API 7.15.0 JAR from Maven Central (SHA-256
`533b58911372d8c5bd02f6c6f068587036ee35a8edf1726812a77862bb6b2e90`). The candidate hash identifies
this check only. The release JAR will be built from the merge commit.

All 102 framework classes and 148 direct member references (13 fields, 89 methods and 46 interface
methods) resolved. The check matched names and JVM descriptors through superclasses and superinterfaces,
including inherited members. Seven further framework methods referenced through module classes also resolved. **0 unresolved symbols** against
7.15.0, compared with 78 against 7.8.0. This check excludes reflection and changes in behavior behind
unchanged signatures.

**5.1.0 引用核查。** 核查对象为干净构建的候选包 `UltiMail-5.1.0.jar` 和 Maven Central 上的正式版
UltiTools-API 7.15.0，两个 SHA-256 见上。候选包哈希仅标识本次核查对象，发布包将从合并提交构建。

102 个框架类和 148 个直接成员引用（13 个字段、89 个方法、46 个接口方法）均可解析。核查按名称和 JVM
描述符沿父类和父接口查找继承成员，另核对了通过模块类引用的 7 个框架方法。对照 7.15.0 有 **0 个未解析符号**，
对照 7.8.0 有 78 个。反射和签名不变的行为变化不在核查范围内。

**5.0.0 reference audit.** The clean-build candidate `UltiMail-5.0.0.jar` (SHA-256
`c6f24add1c0a74a20548546b931e918d1e4dea7a793af5cc7d932e37fa07f5de`) was checked against the
released UltiTools-API 7.15.0 JAR from Maven Central (SHA-256
`533b58911372d8c5bd02f6c6f068587036ee35a8edf1726812a77862bb6b2e90`). The candidate hash identifies
this check only. The release JAR will be built from the merge commit.

All 101 framework classes and 146 direct member references (13 fields, 87 methods and 46 interface
methods) resolved. The check matched names and JVM descriptors through superclasses and superinterfaces,
including six framework methods referenced through module classes. **0 unresolved symbols** against
7.15.0, compared with 78 against 7.8.0. This check excludes reflection and changes in behavior behind
unchanged signatures.

**5.0.0 引用核查。** 核查对象为干净构建的候选包 `UltiMail-5.0.0.jar` 和 Maven Central 上的正式版
UltiTools-API 7.15.0，两个 SHA-256 见上。候选包哈希仅标识本次核查对象，发布包将从合并提交构建。

101 个框架类和 146 个直接成员引用（13 个字段、87 个方法、46 个接口方法）均可解析。核查按名称和 JVM
描述符沿父类和父接口查找继承成员，另核对了通过模块类引用的 6 个框架方法。对照 7.15.0 有 **0 个未解析符号**，
对照 7.8.0 有 78 个。反射和签名不变的行为变化不在核查范围内。

**4.0.3 reference audit.** The audited JAR (`UltiMail-4.0.3.jar` from a clean build of commit `d8e775e`) has
SHA-256 `e03bc9d6125ddc04d3fc3c1b718863250337608a981136c0f22554f66d64a8e2`. This same JAR is the released one; it is not
rebuilt from the merge commit. It was checked against the **released** UltiTools-API 7.8.0 JAR from Maven Central
(SHA-256 `7589ec18f6de94c1d190ee14e3b7bad18e0e4d9d160dd4a21e81fa921c9bbe8c`) in the same way as 4.0.0: 71 classes and
96 members (3 field, 59 method and 34 interface-method references) of `com.ultikits.ultitools`. Unresolved symbols:
**0**. As a control, the same JAR checked against UltiTools-API 6.4.0 reports 80 unresolved symbols. Reflection and
behaviour behind unchanged signatures are outside such an audit.

**4.0.3 引用核查。** 核查对象 JAR（提交 `d8e775e` 的 clean build 产出的 `UltiMail-4.0.3.jar`）的 SHA-256 见上；发布的就是这一份 JAR，
不由合并提交重新构建。对照 Maven Central 上的**正式版** UltiTools-API 7.8.0 JAR（SHA-256 见上），核查方法与 4.0.0 相同：
`com.ultikits.ultitools` 的 71 个类和 96 个成员（字段 3、方法 59、接口方法 34）。未解析符号：**0**。作为对照，同一 JAR 对照
UltiTools-API 6.4.0 会报 80 个未解析符号。反射以及签名不变的行为变化不在这类核查范围内。

**4.0.2 reference audit.** The audited JAR (`UltiMail-4.0.2.jar` from a clean build of commit `adafba4`) has
SHA-256 `a713cc0ebf13f518b1eec39903c79845545e78989f775d878893f52e7e6d8f3d`. The released JAR is rebuilt from the
merge commit, so its hash differs. It was checked against the **released** UltiTools-API 7.8.0 JAR from Maven Central
(SHA-256 `7589ec18f6de94c1d190ee14e3b7bad18e0e4d9d160dd4a21e81fa921c9bbe8c`) in the same way as 4.0.0: 71 classes and
96 members (3 field, 59 method and 34 interface-method references) of `com.ultikits.ultitools`. Unresolved symbols:
**0**. As a control, the same JAR checked against UltiTools-API 6.4.0 reports 80 unresolved symbols. Reflection and
behaviour behind unchanged signatures are outside such an audit.

**4.0.2 引用核查。** 核查对象 JAR（提交 `adafba4` 的 clean build 产出的 `UltiMail-4.0.2.jar`）的 SHA-256 见上；发布的 JAR 由合并提交
重新构建，因此哈希不同。对照 Maven Central 上的**正式版** UltiTools-API 7.8.0 JAR（SHA-256 见上），核查方法与 4.0.0 相同：
`com.ultikits.ultitools` 的 71 个类和 96 个成员（字段 3、方法 59、接口方法 34）。未解析符号：**0**。作为对照，同一 JAR 对照
UltiTools-API 6.4.0 会报 80 个未解析符号。反射以及签名不变的行为变化不在这类核查范围内。

**4.0.1 reference audit.** The audited JAR (`UltiMail-4.0.1.jar` from a clean build of commit `8af4b21`) has
SHA-256 `ac4c13dc4f136c37262eef927b148f64c270883cf5dc2a114c2e7e49181f023b`. The released JAR is rebuilt from the
merge commit, so its hash differs. It was checked against the **released** UltiTools-API 7.8.0 JAR from Maven Central
(SHA-256 `7589ec18f6de94c1d190ee14e3b7bad18e0e4d9d160dd4a21e81fa921c9bbe8c`) in the same way as 4.0.0: 71 classes and
96 members (3 field, 59 method and 34 interface-method references) of `com.ultikits.ultitools`. Unresolved symbols:
**0**. As a control, the same JAR checked against UltiTools-API 6.4.0 reports 80 unresolved symbols. Reflection and
behaviour behind unchanged signatures are outside such an audit.

**4.0.1 引用核查。** 核查对象 JAR（提交 `8af4b21` 的 clean build 产出的 `UltiMail-4.0.1.jar`）的 SHA-256 见上；发布的 JAR 由合并提交
重新构建，因此哈希不同。对照 Maven Central 上的**正式版** UltiTools-API 7.8.0 JAR（SHA-256 见上），核查方法与 4.0.0 相同：
`com.ultikits.ultitools` 的 71 个类和 96 个成员（字段 3、方法 59、接口方法 34）。未解析符号：**0**。作为对照，同一 JAR 对照
UltiTools-API 6.4.0 会报 80 个未解析符号。反射以及签名不变的行为变化不在这类核查范围内。

**4.0.0 reference audit.** The audited JAR (`UltiMail-4.0.0.jar` from a clean build of commit `c810bca`) has
SHA-256 `b392a35e8f97165a30b45a9643b46a342f4469d9cef5a0db5b108f7ef1494253`. The released JAR is rebuilt from the
merge commit, so its hash differs. It was checked against the **released** UltiTools-API 7.8.0 JAR from Maven Central
(SHA-256 `7589ec18f6de94c1d190ee14e3b7bad18e0e4d9d160dd4a21e81fa921c9bbe8c`). Every `com.ultikits.ultitools`
reference in the module's class files was resolved in the framework JAR: 70 classes (including types named only in
descriptors, signatures and annotations) and 94 members (3 field, 58 method and 33 interface-method references,
matched by name and JVM descriptor, with inherited members found by walking superclasses and superinterfaces; one,
`DataAccessException.getMessage()`, resolves to `java.lang.Throwable`). Unresolved symbols: **0**. As a control, the
same JAR checked against UltiTools-API 6.4.0 reports 77 unresolved symbols. Reflection and behaviour behind unchanged
signatures are outside such an audit.

**4.0.0 引用核查。** 核查对象 JAR（提交 `c810bca` 的 clean build 产出的 `UltiMail-4.0.0.jar`）的 SHA-256 见上；发布的 JAR 由合并提交
重新构建，因此哈希不同。对照 Maven Central 上的**正式版** UltiTools-API 7.8.0 JAR（SHA-256 见上），逐个解析模块 class 文件中的
所有 `com.ultikits.ultitools` 引用：70 个类（含只出现在描述符、泛型签名和注解中的类型）和 94 个成员（字段 3、方法 58、接口方法 33，
按名字和 JVM 描述符匹配，继承成员沿父类和父接口查找；其中 `DataAccessException.getMessage()` 解析到 `java.lang.Throwable`）。
未解析符号：**0**。作为对照，同一 JAR 对照 UltiTools-API 6.4.0 会报 77 个未解析符号。反射以及签名不变的行为变化不在这类核查范围内。

**3.0.0 reference audit.** The audited JAR (`UltiMail-3.0.0.jar` from a clean build of commit `3955299`) has
SHA-256 `4858b5b0ba033cb3011e61b25db1513af5001f2e715e9067d6ff5c468e217de8`. The released JAR is rebuilt from the
merge commit; its class files are the same, and only the build timestamp in `pom.properties` differs. It was checked against the **released**
UltiTools-API 7.1.0 JAR from Maven Central (SHA-256
`98aa6b579b335301b86f57557967e41fe0f93932cceefbdc11b0b08b60d12db6`). Every `com.ultikits.ultitools` reference
in the module's constant pools (read with `javap`) was resolved in the framework JAR: 67 classes (including
types named only in descriptors, signatures and annotations) and 86 members (3 field, 52 method and 31
interface-method references, matched by name and JVM descriptor, with inherited members found by walking
superclasses and superinterfaces; one, `DataAccessException.getMessage()`, resolves to `java.lang.Throwable`).
Unresolved symbols: **0**. As a control, the same JAR checked against UltiTools-API 6.4.0 reports 77 unresolved
symbols. Reflection and behaviour behind unchanged signatures are outside such an audit.

**3.0.0 引用核查。** 核查对象 JAR（提交 `3955299` 的 clean build 产出的 `UltiMail-3.0.0.jar`）的 SHA-256 见上；发布的 JAR 由合并提交重新构建，class 文件与之相同（仅 `pom.properties` 时间戳不同）。核查对象 JAR 对照 Maven Central 上的**正式版**
UltiTools-API 7.1.0 JAR（SHA-256 见上）核查：用 `javap` 读出模块常量池中所有 `com.ultikits.ultitools` 引用，逐个在框架
JAR 中解析——67 个类（含只出现在描述符、泛型签名和注解中的类型）和 86 个成员（字段 3、方法 52、接口方法 31，按名字和
JVM 描述符匹配，继承成员沿父类和父接口查找；其中 `DataAccessException.getMessage()` 解析到 `java.lang.Throwable`）。
未解析符号：**0**。作为对照，同一 JAR 对照 UltiTools-API 6.4.0 会报 77 个未解析符号。反射以及签名不变的行为变化不在
这类核查范围内。

## 📝 更新日志

Changes not yet in a release, and every release from 2.0.0 on, are listed in
[CHANGELOG.md](CHANGELOG.md). 尚未发布的更改及 2.0.0 起的各版本见 [CHANGELOG.md](CHANGELOG.md)。

### v1.1.0

本仓库首个也是唯一一个发布版本（2026-02-18）。仓库从初始提交起即为 1.1.0，从未发布过 1.0.0；下面 v1.1.0 与 v1.0.0
两节列表在初始提交中即已存在，合起来就是 1.1.0 包含的内容，并不对应两次发布。这个版本号是在模块版本号规范
（UltiKits/UltiTools-Dev-Doc#7、#12）落地之前定的，规范从下一版起适用（UltiKits/UltiMail#7）。

The first and only release of this repository (2026-02-18). The repository has been at 1.1.0 since its initial commit
and no 1.0.0 was ever published; the v1.1.0 and v1.0.0 lists below were already in that initial commit and together
describe what 1.1.0 contains, not two releases. The number predates the module version rules
(UltiKits/UltiTools-Dev-Doc#7, #12), which apply from the next release on (UltiKits/UltiMail#7).

- ✅ 新增收件箱/发件箱 GUI
- ✅ 新增群发邮件功能
- ✅ 新增批量删除命令 (delall, delread)
- ✅ 新增可点击通知消息
- ✅ 新增命令执行 API
- ✅ 管理员支持多物品附件
- ✅ 完善 i18n 国际化

### v1.0.0（未发布 / never published）

- 🎉 初始版本
- 基础邮件收发功能
- 物品附件支持
- 登录通知

## 🌍 多语言支持

UltiMail 的文本随 jar 内置消息目录发布，按查看者语言渲染（MiniMessage + 具名参数）：

- `messages/zh.yml` - 简体中文
- `messages/en.yml` - English

覆盖文件放在 `plugins/UltiTools/pluginConfig/UltiMail/messages/<locale>.yml`；
框架配置 `plugins/UltiTools/config.yml` 的 `language` / `fallback-language` 决定默认与回退语言。
旧的 `plugins/UltiTools/pluginConfig/UltiMail/lang/` 目录已删除，不再读取。

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。

## 🤝 贡献

欢迎提交 Issue 和 Pull Request！

## 📞 支持

- GitHub Issues: [https://github.com/UltiKits/UltiTools-Reborn/issues](https://github.com/UltiKits/UltiTools-Reborn/issues)
- 文档: [https://doc.ultikits.com](https://doc.ultikits.com)
