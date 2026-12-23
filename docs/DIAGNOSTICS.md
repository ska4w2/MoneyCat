# Moneycat 采集诊断（0.6.3–0.6.5）

## 现场证据

用户 OPPO Find X8 / ColorOS 17.0.1（Android 17，SDK 37）的 0.6.2 trace 显示：

- 系统确实还在向无障碍服务分派目标包事件；旧版账本停在 12 月 16 日的通知自动记录，之后只有 17 日一条用户手动记录。
- 12 月 21 日复现窗口内，19 次 `SNAPSHOT` 全部只有 **5 个节点、文本长度为 0、敏感节点计数为 0**，读取自 `getRootInActiveWindow()`。事件类多是 `LinearLayout`、`ViewGroup` 等控件，而不是 Activity。
- 因此 0.6.2 的门控只看到空树，无法读到“支付成功”页；同时事件 Activity 被控件类覆盖，可能让旧页判断与 OCR 在其它页面误触发。

这个结论只针对那一次微信前台支付的 trace，不等于所有 Android 17/OEM 都同因。

## 0.6.3 改了什么

1. **主窗口选择**：`NodeSnapshotter.captureWindows()` 遍历 `AccessibilityService.getWindows()`，在目标 App 的可见窗口中按 active/focused、窗口类型和面积选主窗口；可交互事件源根作为兜底，读取后回收。不会永久保存 NodeInfo。
2. **真实 Activity 保护**：只有真实的 App Activity 类才能更新当前页面类；`FrameLayout` / `TextView` 等控件的窗口事件不会把页面类改坏。聊天 Activity 仍硬拒绝。
3. **严格支付门控**：必须同时看到成功/收款/转账/退款等标题锚点、正金额、标题在金额附近，以及至少两类结构证据；选择页、商品页、聊天页里的泛词不触发。空树不再触发 OCR。
4. **稳定复核**：候选确认后再读一次，两次的类型、金额、商户必须一致；不一致则重读，最多三次，避免过渡动画、浮层或瞬间页面写错账。
5. **按需 OCR 不变**：只有已确认的支付页缺少商户或金额时才单次触发；仍会交叉验证金额，只有满足高置信条件才自动确认。不轮询、不常驻截屏，Bitmap 与 TessBaseAPI 用完释放。
6. **持久诊断开关**：采集诊断页新增“持续记录详细采集诊断”（默认关闭）。不启动 120 秒排查也能记录窗口、门控拒绝、稳定重试、OCR、通知阶段；最多 160 条，重复阶段自动折叠。

## 使用方法

1. 先导出完整账本 JSON 备份，再覆盖安装 0.6.3（不要卸载：账本和 Keystore 口令会丢失）。
2. 打开 App 正常解锁，确认无障碍服务、通知使用权、截图能力仍开启。
3. 开启“设置 → 采集诊断 → 持续记录详细采集诊断”，然后按平常流程在微信完成一笔支付，停在“支付成功”页 5–10 秒，留意系统通知。不需要先点 120 秒排查。
4. 回到 Moneycat：先看“待确认/最近记录”是否新增。无论是否新增，都在诊断页停止/关闭持续记录，点“导出诊断 JSON”并发给开发者；最好同时附带账本 JSON。
5. 诊断 JSON 默认不含金额、商户、正文、通知标题正文或截图。页面摘要开关默认关闭，只有排查才打开。

## 事件怎么读

| 事件 | 含义 |
|---|---|
| `ACCESSIBILITY_EVENT` | 系统把微信/支付宝事件送进 Moneycat；extra 包含事件类型、窗口 ID、类名、是否 armed |
| `WINDOW_UNAVAILABLE` | 没有找到同时满足目标包和前台条件的主窗口；extra 有窗口候选与原因 |
| `SNAPSHOT` | 第一次读取的主窗口结果；extra 有窗口列表（ID、类型、active/focused、节点数、文本长度、是否选中）以及主窗口计数 |
| `PAGE_NOT_DETECTED` | 页面没有通过严格门控：看 reason（如空树、标题位置不足、金额缺失、辅助结构不足、聊天页） |
| `PARSED` | 第一次通过门控并解析出的字段（不表示已入账；金额/商户只记录是否存在） |
| `STABILITY_WAIT` / `STABILITY_RETRY` / `STABILITY_ABORTED` / `STABILITY_DISCARDED` | 等待二次读取、重试、三次仍不稳定而放弃，或上下文已切换而丢弃 |
| `PARSED_STABLE` / `ACCESSIBILITY_RECORDED` | 二次稳定复核通过并解析；写入页面记录 |
| `OCR_NEEDED` / `OCR_SKIPPED` / `OCR_*` | 仅在稳定支付页缺商户/金额、字段齐全或被跳过时出现；OCR 失败看错误码 |
| `NOTIFICATION_CONNECTED` / `NOTIFICATION_EVENT` / `NOTIFICATION_RECORDED` | 通知监听连接、收到目标 App 通知、解析入库；0.6.5 的 `NOTIFICATION_EVENT` 带各文本字段长度/行数，不含正文 |
| `NOTIFICATION_SKIPPED` | 通知被过滤；reason 区分开关、关键词或空内容 |

不是每个阶段都会出现：支付页完全识别时会看到 `SNAPSHOT` → `PARSED` → `STABILITY_WAIT` → `PARSED_STABLE` → `ACCESSIBILITY_RECORDED`；只有缺商户/金额才进入 `OCR_*`。

## 若仍不记账

拿到持续 trace 后按以下分流，不要先猜测：

- 只有 `SERVICE_*` 和 `ACCESSIBILITY_EVENT`，没有 `SNAPSHOT` / `WINDOW_UNAVAILABLE`：窗口读取可能异常或只到控件事件；把 trace 的 `extra` 发来，下一步针对窗口权限/类型调整。
- `SNAPSHOT` 的 `windows` 显示目标窗口存在，但主窗口无文本或窗口选错：说明微信/ColorOS 只向某个子窗口暴露节点，需对照窗口 ID、类型与事件来源；不要放开 OCR 到任意页面。
- `PAGE_NOT_DETECTED` 原因是标题位置/辅助结构/金额缺失：用 `PAGE_NOT_DETECTED` 的 reason 和有/无摘要对照真实支付页，再校准门控规则。
- 只有通知事件没有通知记录：看 `NOTIFICATION_SKIPPED`；微信/支付宝仍按尽力而为，不把通知作为唯一记账来源。
- 出现 `ACCESSIBILITY_RECORDED` 但账本没有交易：先检查用户是否点进“待确认”或是否在另一账户/旧版数据库；SQLCipher 初始化失败会在 App 内显示错误，不看 logcat 也应能看见。

## 0.6.5 通知诊断补充

0.6.4 已验证：微信转出成功页和无官方通知的收款结果可自动入账。若普通付款/扣款通知仍没有记账，请在仍能复现的真机上更新到 0.6.5：

1. 确认通知使用权仍授予 Moneycat；若系统升级后被撤回，重新授予后让监听器重新连接。
2. 到“设置 → 采集诊断 → 持续记录详细采集诊断”，然后正常触发一笔微信支付/扣款和一条普通通知，停在通知可见页面数秒。
3. 看 `NOTIFICATION_EVENT` 的 extra：`title_len`、`text_len`、`big_len`、`sub_len`、`ticker_len`、`summary_len`、`info_len`、`title_big_len`、`conversation_title_len`、`text_lines`、`message_lines`、`extracted_chars`、`visibility`。
   - 完全没有 `NOTIFICATION_EVENT`：先查监听连接与系统通知使用权；可能系统没有投递目标 App 的通知。
   - 有 `NOTIFICATION_EVENT` 但内容长度为 0：看 `NOTIFICATION_SKIPPED` 的 `empty_text`；可能是 ColorOS 隐藏了通知内容或当前通知样式未暴露文字。
   - 有文字但 `NOTIFICATION_SKIPPED` 的 `no_interest_keyword`：导出诊断 JSON，反馈原始通知文案（可自行打码金额/昵称），用于扩展关键词或解析锚点。
   - 出现 `NOTIFICATION_RECORDED`：账本里应产生/合并一条通知记录，再去待确认或最近记录检查是否重复和类型是否正确。
4. 导出诊断 JSON 与账本 JSON 一起反馈；正文和截图不会自动包含在诊断里。

新增的文本提取覆盖普通文本、ticker、summary/info、InboxStyle 文本行、MessagingStyle 消息文本；不保存发送者与时间戳。它不能绕过系统通知使用权，也不能读取应用未发布的原始账单数据。

## 隐私与版本

- 诊断 trace 只在应用私有 SharedPreferences `capture_trace_prefs`，本机、无网络、无自动上传。持续记录默认关闭。
- 只记录阶段、时间、包名简称、类名、窗口 ID、计数、长度、原因码和错误码；默认不记录正文、通知文字、金额、商户、订单号或截图。
- schema 保持 v4，无数据库迁移；导出 JSON 的 `verbose_capture_enabled` 表示开关状态。
- `versionCode 14`、`versionName 0.6.5-stage3`。完整构建/权限校验见仓库 `dist/verification.txt`。
- 0.6.3 的窗口读取与 0.6.4 的微信无通知转账/收款自动记账已由用户真机确认；0.6.5 新增通知文本字段和诊断增强尚未在真机复测。
