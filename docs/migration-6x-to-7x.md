# Migrating UltiMail text from 6.x to 7.x

Stop the server, then back it up, including its `plugins/UltiTools/pluginConfig/UltiMail/` files, before upgrading.
A file copied while the server runs can lack the newest mail. Mail storage, mailbox data and
attachment serialisation are unchanged; this is a TEXT-migration note only.

## Recall changes in 4.0.0

UltiMail 3.0.0 registered `/recall` and `/callback`. Its 21 settings included ten `email.*`
entries, including two recall text templates. Enabling email displayed an email count even
though the address lookup failed. For the original settings and key map, see the
[3.0.0 migration guide](https://github.com/UltiKits/UltiMail/blob/v3.0.0/docs/migration-6x-to-7x.md).

From 4.0.0 on, replace `/recall` with `/mail recall`. Both `/mail recall` and `/callback` send
only in-game mail to offline players. The summary omits the email count. UltiMail 4.0.0 ignores
`email.*` on startup and reload. After upgrading, you can remove that section from
`config/mail.yml`, including any saved SMTP credentials.

## Migrating to the current build

- The old `plugins/UltiTools/pluginConfig/UltiMail/lang/en.yml` / `zh.yml` overrides are **no longer read**. The framework
  now loads this module's message catalogues from
  `plugins/UltiTools/pluginConfig/UltiMail/messages/<locale>.yml` (create it, copy the shipped
  catalogue from inside the jar as a starting point, then edit).
- Text is **MiniMessage**, not `{PLACEHOLDER}` + colour codes: replace `&a` style codes with
  `<green>` style tags and `{0}`/`{COUNT}`/`{SENDER}`-style tokens with the named arguments each
  entry uses (`<count>`, `<sender>`, `<receiver>`, ...). A key's arguments are visible in the
  shipped catalogue text itself.
- After editing an override, apply it with `/ul reload UltiMail`.
- Text settings in `config/mail.yml` (`messages.mail-received`, `recall.server-name`,
  `recall.subject`, `recall.content`): if you never
  edited them they now follow the message catalogue above in each viewer's language automatically.
  If you DID edit them, your text still wins verbatim and keeps working with `&` colour codes and
  the `{SERVER}`/`{SENDER}`/`{PLAYER}` tokens. To follow the catalogue instead, restore the shipped
  default text in `config/mail.yml`.
- Removed config keys (the module warns once per leftover key at start and on reload, and names the
  file): `mail-expire-days` (expiry now uses `expiry.retention-days`), `messages.new-mail` (the join
  notification now takes its text from `mail.notify.new_mail`), and `messages.mail-sent` (the send
  confirmation now takes its text from `mail.sent.confirmation`). Delete the keys to silence the
  warning; the warning texts themselves are the `mail.removed_key.*` entries.
- The old `config_comment_*` entries live on as the `mail.config.*` keys of the message catalogue:
  they are what the framework writes as `config/mail.yml` comments, in the server's language
  (`config_comment_max_items` -> `mail.config.max_items`, and so on for all eleven).
- The three old `arg_*` entries (command argument names) are gone: the 7.x command layer takes
  argument names from the command signatures themselves.
- Two old log entries have no replacement because the code paths are gone:
  `log_attachment_close_failed` (the 6.x attachment-GUI listener was replaced by the framework GUI
  pages, which close inventories themselves) and `log_config_default_save_failed` (writing the
  default `config/mail.yml` is the framework's job now; a failure there aborts startup with the
  framework's own message).

## Key map: 6.x `lang/*.yml` -> 7.x `messages/<locale>.yml`

| New key | Former Chinese | Former English |
| --- | --- | --- |
| `mail.claim.already_claimed` | 附件已经领取过了！ | Items already claimed! |
| `mail.claim.inventory_full` | 背包空间不足！需要 {0} 个空位 | Inventory full! Need {0} empty slots |
| `mail.claim.no_items` | 这封邮件没有附件！ | This mail has no attachments! |
| `mail.claim.not_recorded` | 领取记录无法保存，未发放任何物品，请重试。 | Your claim could not be recorded, so nothing was given. Please try again. |
| `mail.claim.success` | 成功领取了 {0} 个物品！ | Successfully claimed {0} items! |
| `mail.command.description` | 邮件系统 | Mail system |
| `mail.command.recall.description` | 召回玩家回归服务器 | Invite players back to the server |
| `mail.command.sendmail.description` | 发送邮件 | Send mail |
| `mail.commands.not_recorded` | 无法记录此邮件附带命令的执行状态，因此一条命令都没有执行。请重新阅读邮件以重试。 | This mail's attached commands could not be recorded as run, so none of them ran. Read the mail again to retry. |
| `mail.delete.all_success` | 已删除所有邮件！ | All mails deleted! |
| `mail.delete.batch_not_recorded` | 有 {COUNT} 封邮件因存储未能记录而没有被删除，它们仍在收件箱中。请重试。 | {COUNT} mail(s) could not be deleted because the storage did not record it; they are still in your inbox. Please try again. |
| `mail.delete.claim_first` | 请先领取附件再删除邮件！ | Please claim attachments before deleting! |
| `mail.delete.not_recorded` | 存储未能记录删除，邮件没有被删除。请重试。 | The mail could not be deleted because the storage did not record it. Please try again. |
| `mail.delete.read_success` | 已删除所有已读邮件！ | All read mails deleted! |
| `mail.delete.success` | 邮件已删除！ | Mail deleted! |
| `mail.detail.content` | 内容:  | Content:  |
| `mail.detail.content_label` | 内容:  | Content:  |
| `mail.detail.delete_hint` | 使用 /mail delete {0} 删除此邮件 | Use /mail delete {0} to delete this mail |
| `mail.detail.header` | === 邮件详情 === | === Mail Detail === |
| `mail.detail.items_claimed` | [附件已领取] | [Items Claimed] |
| `mail.detail.items_hint` | [有附件] 使用 /mail claim {0} 领取 | [Has Items] Use /mail claim {0} to claim |
| `mail.detail.sender` | 发件人:  | From:  |
| `mail.detail.subject` | 标题:  | Subject:  |
| `mail.detail.time` | 时间:  | Time:  |
| `mail.error.invalid_index` | 无效的邮件编号！ | Invalid mail number! |
| `mail.error.player_only` | 只有玩家可以执行此命令！ | Only players can execute this command! |
| `mail.gui.close` | 关闭 | Close |
| `mail.gui.empty` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.gui.inbox.title` | 收件箱 - {0} | Inbox - {0} |
| `mail.gui.mail.name` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.gui.next_page` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.gui.previous_page` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.gui.selector.cancel` | 取消 | Cancel |
| `mail.gui.selector.confirm` | 确认附件 | Confirm |
| `mail.gui.selector.hint` | 请在打开的GUI中放入要附加的物品 | Put items to attach in the opened GUI |
| `mail.gui.selector.limit` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.gui.selector.title` | 选择附件物品 (最多 {0} 个) | Select attachments (max {0} items) |
| `mail.gui.sent.title` | 发件箱 - {0} | Sentbox - {0} |
| `mail.help.cancel_hint` | 输入 'cancel' 可取消发送 | Type 'cancel' to cancel |
| `mail.help.claim` | /mail claim <编号> - 领取附件 | /mail claim <number> - Claim attachments |
| `mail.help.delall` | /mail delall - 删除所有邮件 | /mail delall - Delete all mails |
| `mail.help.delete` | /mail delete <编号> - 删除邮件 | /mail delete <number> - Delete mail |
| `mail.help.delread` | /mail delread - 删除已读邮件 | /mail delread - Delete read mails |
| `mail.help.header` | === UltiMail 帮助 === | === UltiMail Help === |
| `mail.help.inbox` | /mail inbox - 查看收件箱 | /mail inbox - View inbox |
| `mail.help.read` | /mail read - 打开收件箱GUI | /mail read - Open inbox GUI |
| `mail.help.read_index` | /mail read <编号> - 阅读邮件 | /mail read <number> - Read mail |
| `mail.help.recall.custom` | 发送自定义召回消息 | Send a custom recall message |
| `mail.help.recall.default` | 发送默认召回消息 | Send the default recall message |
| `mail.help.recall.header` | === 召回系统帮助 === | === Recall Help === |
| `mail.help.sendall` | /mail sendall <内容> - 群发邮件 (管理员) | /mail sendall <content> - Broadcast mail (Admin) |
| `mail.help.sendmail.attach` | /sendmail <玩家> <标题> attach - 发送带附件邮件 | /sendmail <player> <subject> attach - Send mail with attachment |
| `mail.help.sendmail.header` | 发送邮件帮助 | Send Mail Help |
| `mail.help.sendmail.line` | /sendmail <玩家> <标题> - 发送邮件 | /sendmail <player> <subject> - Send mail |
| `mail.help.sendmail.text` | 发送文字邮件 | Send text mail |
| `mail.help.sent` | /mail sent - 查看发件箱 | /mail sent - View sentbox |
| `mail.help.sentgui` | /mail sentgui - 打开发件箱GUI | /mail sentgui - Open sentbox GUI |
| `mail.inbox.empty` | 收件箱为空！ | Inbox is empty! |
| `mail.inbox.entry` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.inbox.header` | === 收件箱 ({0} 封) === | === Inbox ({0} mails) === |
| `mail.inbox.hint` | 使用 /mail read <编号> 查看邮件 | Use /mail read <number> to view mail |
| `mail.inbox.status.claimed` | [已领取] | [Claimed] |
| `mail.inbox.status.has_items` | [有附件] | [Has Items] |
| `mail.inbox.status.read` | [已读] | [Read] |
| `mail.inbox.status.unread` | [未读] | [Unread] |
| `mail.input.content_prompt` | 请输入邮件内容 (输入 'cancel' 取消): | Please enter mail content (type 'cancel' to cancel): |
| `mail.log.claim_failed` | 领取附件失败：{ERROR} | Failed to claim items: {ERROR} |
| `mail.log.command_failed` | 邮件 {MAIL} 附带的命令执行失败，且不会再次执行：{COMMAND} - {ERROR} | An attached command of mail {MAIL} failed and will not be run again: {COMMAND} - {ERROR} |
| `mail.log.command_rejected` | 邮件 {MAIL} 附带的命令被服务器报告为未执行（未知命令，或其处理器报告失败），且不会再次执行：{COMMAND} | An attached command of mail {MAIL} was reported as not run (an unknown command, or one whose handler reported failure) and will not be run again: {COMMAND} |
| `mail.log.commands_failed` | 执行邮件命令失败：{ERROR} | Failed to execute mail commands: {ERROR} |
| `mail.log.deserialize_failed` | 反序列化物品失败：{ERROR} | Failed to deserialize items: {ERROR} |
| `mail.log.enabled` | UltiMail 已启用！ | UltiMail has been enabled! |
| `mail.log.expiry_delete_failed` | 无法清理过期邮件 {MAIL}，将在下一轮重试：{ERROR} | Could not expire mail {MAIL}; it will be retried on the next pass: {ERROR} |
| `mail.log.expiry_scan_failed` | 无法扫描过期邮件，将在下一轮重试：{ERROR} | Could not scan mail for expiry; the next pass will retry: {ERROR} |
| `mail.log.mark_read_failed` | 将邮件标记为已读失败：{ERROR} | Failed to mark mail as read: {ERROR} |
| `mail.log.removed_key_check_failed` | 无法检查 {FILE} 中已移除的配置键；模块将跳过这项检查继续运行。 | Could not check {FILE} for removed configuration keys; the module continues without that check. |
| `mail.log.serialize_failed` | 序列化物品失败：{ERROR} | Failed to serialize items: {ERROR} |
| `mail.log.update_failed` | 更新邮件失败：{ERROR} | Failed to update mail: {ERROR} |
| `mail.lore.click_to_claim` | 点击领取附件 | Click to claim items |
| `mail.lore.click_to_read` | 点击阅读 | Click to read |
| `mail.lore.content` | 内容: | Content: |
| `mail.lore.from` | 来自: {0} | From: {0} |
| `mail.lore.preview` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.lore.read` | §7● 已读 | §7● Read |
| `mail.lore.time` | 时间: {0} | Time: {0} |
| `mail.lore.to` | 发给: {0} | To: {0} |
| `mail.lore.unread` | §a● 未读 | §a● Unread |
| `mail.notify.click_to_view` | &e[点击查看] | &e[Click to view] |
| `mail.notify.hover_text` | 点击打开收件箱 | Click to open inbox |
| `mail.notify.new_mail` | &e[邮件] &f你有 &a{0} &f封未读邮件！ | &e[Mail] &fYou have &a{0} &funread mail(s)! |
| `mail.notify.received` | &e[邮件] &f你收到了来自 &a{SENDER} &f的新邮件！ | &e[Mail] &fYou received a new mail from &a{SENDER}&f! |
| `mail.notify.unread` | &e[UltiMail] &a你有 {COUNT} 封未读邮件! 使用 /mail 查看 | &e[UltiMail] &aYou have {COUNT} unread mail(s)! Use /mail to view |
| `mail.recall.content` | 亲爱的玩家，{SERVER}想念你了！  快回来看看吧，我们期待与你重逢！  发送者: {SENDER} | Dear player, {SERVER} misses you!  Come back and take a look, we look forward to seeing you again!  Sender: {SENDER} |
| `mail.recall.done` | 召回通知发送完成！ | Recall notifications sent! |
| `mail.recall.failed` | 失败: {COUNT} 封 | Failed: {COUNT} |
| `mail.recall.game_mails` | 游戏内邮件: {COUNT} 封 | In-game mails: {COUNT} |
| `mail.recall.no_permission` | 你没有权限执行此命令！ | You don't have permission to run this command! |
| `mail.recall.players_found` | 共找到 {COUNT} 名注册玩家 | Found {COUNT} registered players |
| `mail.recall.sending` | 正在发送召回通知... | Sending recall notifications... |
| `mail.recall.server_name` | Minecraft服务器 | Minecraft Server |
| `mail.recall.subject` | [{SERVER}] 回归召唤 | [{SERVER}] Come back to us |
| `mail.send.attachment_added` | 已添加 {0} 个附件 | Added {0} attachments |
| `mail.send.attachment_failed` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.send.cancelled` | 邮件发送已取消。 | Mail sending cancelled. |
| `mail.send.content_too_long` | 邮件内容过长！最多 {0} 字符 | Content too long! Maximum {0} characters |
| `mail.send.cooldown` | 发送邮件太频繁，请稍后再试！ | Sending mail too frequently, please wait! |
| `mail.send.items_too_many` | 附件物品过多！最多 {0} 个 | Too many attachments! Maximum {0} items |
| `mail.send.no_item_in_hand` | 请在主手拿着要附加的物品！ | Please hold the item to attach in your main hand! |
| `mail.send.player_not_found` | 找不到玩家 {0}！ | Player {0} not found! |
| `mail.send.subject_too_long` | 邮件标题过长！最多 {0} 字符 | Subject too long! Maximum {0} characters |
| `mail.sendall.no_recipients` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sendall.progress` | 正在发送... ({0}/{1}) | Sending... ({0}/{1}) |
| `mail.sendall.sent` | 已向所有玩家发送邮件！ | Mail sent to all players! |
| `mail.sendall.storage_failed` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sendall.storage_partial` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sendall.storage_unknown` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.confirmation` | 邮件已发送给 {RECEIVER}！ | Mail sent to {RECEIVER}! |
| `mail.sent.empty` | 发件箱为空！ | Sentbox is empty! |
| `mail.sent.entry` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.header` | === 发件箱 ({0} 封) === | === Sentbox ({0} mails) === |
| `mail.sent.status.claimed` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.status.has_items` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.status.read` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.status.unread` | *(new in 3.0.0)* | *(new in 3.0.0)* |
| `mail.sent.to_label` | 发给 | To |
| `mail.startup.framework_required` | UltiMail 在低于 Minecraft 1.21 的版本上需要 UltiTools 6.4.0 或更高版本 (server: {SERVER}, UltiTools: {FRAMEWORK})。请更新 UltiTools。 | UltiMail needs UltiTools 6.4.0 or later on Minecraft versions below 1.21 (server: {SERVER}, UltiTools: {FRAMEWORK}). Please update UltiTools. |
| `mail.startup.version_unknown` | UltiMail 无法确定启动兼容性 (server: {SERVER}, UltiTools: {FRAMEWORK})。将跳过版本检查并继续启动。 | UltiMail could not determine startup compatibility (server: {SERVER}, UltiTools: {FRAMEWORK}). Continuing without the version check. |

## `mail.removed_key.*` (warning texts for the removed config keys)

| New key | Replaces |
| --- | --- |
| `mail.removed_key.warning` | the 6.x hard-coded warning line |
| `mail.removed_key.reason_expire_days` | `removed_key_reason_mail_expire_days` |
| `mail.removed_key.reason_new_mail` | `removed_key_reason_new_mail` |
| `mail.removed_key.reason_mail_sent` | `removed_key_reason_mail_sent` |
