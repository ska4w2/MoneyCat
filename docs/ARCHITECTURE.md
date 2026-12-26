# 架构（MoneyCat 0.8.0-stage3）

## 组件

```
UI (Main/Pending/TransactionEdit/ManualEntry/RefundLink/Settings/Stats/CategoryRules)
  │ 读取/确认/编辑
  ▼
LedgerApp ── 后台打开 SQLCipher 账本；whenReady 回调
  │
  ├── LedgerStore：accounts / balance_adjustments / transactions / transaction_sources / category_rules / account_source_rules
  ├── BalanceCalculator：只统计 CONFIRMED；内部转账不改变总余额
  ├── RefundMatcher：候选唯一才自动关联退款
  ├── DbKeyManager：Android Keystore 包装 SQLCipher 口令
  ├── CaptureState：无障碍/通知监听连接状态与最近事件时间，社交转账收入开关
  ├── CategoryAdvisor：用户规则 → 学习规则 → 近 30 天历史 → 内置兜底
  ├── SpendingStatistics：按月汇总分类/每日净额（退款冲减封顶）
  ├── ReportScheduler / ScheduledReportWorker：WorkManager 账单提醒
  ├── TransactionNotifier：自动入账后的本地记账完成通知
  ├── SourceDiscovery：用户开启的 60 秒通知来源/渠道观察窗口（仅元数据，内存中）
  ├── AccountSourceResolver / AccountSourceBackfill：通知来源 → 账户解析与未分配历史回填
  └── OcrEngine：Tesseract 单次初始化/识别/释放

AccessibilityCaptureService
  └── CaptureCoordinator
        ├── NodeSnapshotter：有界 BFS，复制文本/类名/viewId，不持有 NodeInfo
        ├── PageSignalDetector：强锚点/拒绝锚点/支付 Activity
        ├── PaymentTextParser：金额/商户/类型/页面时间/置信度/原因
        ├── CapturePipeline：建交易/并来源/冲突/退款/通知
        └── takeScreenshot → 冻结 Bitmap → OcrEngine

NotificationCaptureListener
  └── CapturePipeline.recordNotification（只补充）
```

## 采集链路

1. 无障碍服务只订阅微信/支付宝；`onAccessibilityEvent` 第一行包名过滤，避免依赖其他应用。
2. 事件进入 `CaptureCoordinator`，250ms 去抖；先记录完整窗口清单，再在每个采集步骤内重新获取窗口（`getWindows()`），优先目标包当前前台窗口，失败时用事件源根作兜底。不持有 Window 对象，节点读取后立即回收。
3. 仅由真正的 Activity 类判断页面身份；`android.widget.FrameLayout`、`TextView`、AndroidX 控件等控件类不会覆盖当前 Activity。聊天 Activity 仍然整页丢弃。
4. `PageSignalDetector`：
   - 命中拒绝锚点（确认付款、待支付、支付失败、聊天、输入金额等）直接丢弃。
   - 必须同时有支付成功/收款/转账/退款等标题锚点、正金额、标题紧跟金额、以及至少两类页面结构依据；只有强锚点或 Activity 名像支付页不再足够。
   - 空树、文本极少、顶部为聊天/商品页等直接拒绝，**空树不再触发 OCR**。
5. 首次检测只记为候选；约 220ms 后重新读取并解析，窗口、包名、Activity、会话和代次必须一致，再通过严格门控与字段一致复核，才插入 `transactions`（`status=PENDING`）和 `transaction_sources`。不一致会丢弃或最多重试两次；新事件、切换包/窗口/聊天会推进代次并取消旧回调。
6. OCR 只在这笔已稳定入待确认的支付页缺少商户或金额时触发一次。截图前先冻结：`takeScreenshot` 回调把 `HardwareBuffer` 复制为软件 `Bitmap` 并关闭 buffer；回调后重新确认仍是同一包、同一窗口、同一代次，才交 Tesseract 识别（每次新建并回收 TessBaseAPI），失败的截图/OCR 不创建新交易。
7. OCR 结果合并进同一交易：只填空字段；金额/商户冲突不覆盖，追加 `SOURCE_CONFLICT`；OCR 失败追加 `CAPTURE_FAILED`。通知缺字段可在同一窗口补拍一次，但仍受上述单次与代次校验。
8. 通知按 package/金额/类型/商户匹配 120 秒内已有记录，只追加 source；没有匹配则生成低置信待确认记录，再按来源规则尝试归属账户（无匹配规则时回退同类型唯一账户推断）。

## 页面型转账/收款自动确认（0.6.4）

- 规则版本 4 将“已收款、已收钱、收到转账、已收钱到账”等列入可识别的明确收款结果；`PaymentTextParser` 用独立的收款锚点与“确认收款/收款成功”等已选文案区分收款，避免被“转账”关键词抢判为支出。带“还款”子类型的页面仍保留为还款语义。
- 自动记账不等待通知：`CaptureCoordinator` 通过窗口门控和稳定复核写入 ACCESSIBILITY 记录（或 OCR 合并）后，`CapturePipeline.tryAutoConfirmTransferPage` 只在类型为 `TRANSFER`（方向 OUT）或满足到账语义的 `INCOME`、金额有效、无退款/来源冲突且无剩余待确认原因时设为 `CONFIRMED`；普通 `EXPENSE/INCOME/TRANSFER` 不会被这条路径放宽。
- 页面确认的 `TRANSFER` 自动标为外部转出（`OUT`），仍按 `EXPENSE + TRANSFER` 计入总支出；`INCOME` 为收入，不计支出。对应账户按包名和账户规则推断；没有可用账户时保留未分配，不伪造资金去向。
- 通知到达后仍走 120 秒匹配：同包、同类型、同金额（双方商户非空时还须归一化商户相同）只追加来源或补页面时间；无匹配时不会仅凭通知文本生成一笔新的转账/收款。

## 通知文本提取与诊断（0.6.5）

- `NotificationCaptureListener` 先收集 `EXTRA_TITLE`、`EXTRA_TEXT`、`EXTRA_BIG_TEXT`、`EXTRA_SUB_TEXT`，再补 `EXTRA_TICKER_TEXT`、`EXTRA_SUMMARY_TEXT`、`EXTRA_INFO_TEXT`、`EXTRA_TITLE_BIG`、`EXTRA_CONVERSATION_TITLE`、`EXTRA_TEXT_LINES` 与 `EXTRA_MESSAGES` 的文本；`NotificationTexts.combine()` 按原顺序去重后以换行合并，交 `PaymentTextParser`。
- 取出的正文仍只用于已有金额、类型、对方昵称解析和 `NOTIFICATION_RECORDED`/`NOTIFICATION_SKIPPED` 分流，不改变页面确认、通知只补充或收入开关策略。
- 目标 App 的 `NOTIFICATION_EVENT` 诊断 extra 增加各文本字段的长度、文本行数、消息条数与 `visibility`，均为无正文元数据；`extracted_chars` 帮助区分通知未到达、正文截断和关键词过滤。

## 采集诊断（0.6.3）

- `CaptureTrace` 在采集关键阶段调用 `record/recordIfArmed`，使用应用私有 SharedPreferences，环形保留最多 160 条；时间戳相同或附近 1.5 秒内的同阶段同包/同类事件折叠并累计 `repeat`。120 秒支付追踪窗口仍用于门控明细；用户可在诊断页开启“持续记录详细采集诊断”，让非 window 级事件也记录（`recordIfCollecting` 的 `verboseCaptureEnabled()`），用于复现“全部页面均无截图”。
- `CaptureStatus` 区分无障碍开关、服务是否连接、本次自检窗口是否收到事件；`CaptureState` 增加通知监听器连接/断开与最近目标通知时间。设置页与诊断页分开显示系统授权和应用侧真实连接时间。
- `report.CaptureDiagnosticsReport` 导出不含正文/金额/商户/截图的结构化 JSON；`includeSanitizedSummary` 默认关闭，开启后才在 trace 上记录脱敏短页面摘要。trace 不写数据库，数据库 schema 与导出 schema 均不变。
- 通知监听器新增连接/断开记录与重连（Android 12+ `requestRebind`；仅监听器自身，不重启系统服务）。诊断仍不轮询或截屏；详见 [`DIAGNOSTICS.md`](DIAGNOSTICS.md)。

## 页面检测与解析

- 规则集中在 `config/RuleConfig.java`，带 `RULE_VERSION`。
- 强锚点：支付成功、付款成功、转账成功、退款成功、收款成功、交易成功、已支付、已付款、退款到账、已到账、已收款、已收钱、收到转账、已收钱到账、还款成功、扣款成功、支付完成。
- 拒绝锚点：确认付款、待支付、支付失败、付款失败、转账失败、退款失败、请输入金额、输入金额、聊天、发送消息、语音输入。
- 金额：`PaymentTextParser` 调 `AmountParser`，只取明确金额；解析失败返回 null，不猜。
- 商户：取“商户/收款方/付款给/转账给/对方/商家/店铺”等标签后的值，清理状态词/订单号/时间，长度上限 30。
- 类型：确认收款/到账结果（`INCOME_RECEIPT_ANCHORS`）> 退款 > 转账 > 其他收入 > 支出；还款识别“资金流转-还款”。类型不明进 `TYPE_UNKNOWN`。
- 页面时间：完整日期、月日、时间标签三种格式；非法日期返回 null；金额不会被当时间。
- 置信度：强锚点/金额/商户/类型/非空文本加权，上限 0.95；低于 0.65 或字段缺失进待确认。

## 数据模型

- `accounts`：账户名称、类型、期初余额/日期、归档、排序。
- `balance_adjustments`：余额校准差额、原因、时间。
- `transactions`：交易主表；`account_id` 归属账户；`transfer_direction` 为 OUT/IN/INTERNAL；内部转账保存 `transfer_from_account_id`/`transfer_to_account_id`；`pending_reasons` 用 `|` 分隔枚举名；`linked_expense_id` 指向原支出；`refunded` 标记原支出是否已被退款关联。
- `transaction_sources`：每个来源的通道、状态、金额/商户、时间、置信度、脱敏摘要/SHA、通知时间、meta、session、`text_empty`。
- `category_rules`：用户提前设置的预设规则（`rule_kind=USER`，按商户或关键词）和用户确认/修改分类后写入的学习规则（`LEARNED`，`merchant` 为空表示全局）；存储 `enabled` 与 `hit_count`；待确认推荐时读取。
- `account_source_rules`：来源账户规则（`package_name`、可空 `channel_id`/`keyword`、`account_id`、`priority`、`enabled`）；银行 App 的 `channel_id`/`keyword` 归一化为空，只按来源 App 匹配，不存卡号/尾号。
- schema v1→v2 在单事务中建账户/调整表、ALTER 交易、创建默认账户、旧交易归默认、`user_version=2`；v2→v3 单事务给 `category_rules` 加 `rule_kind`/`enabled`，`user_version=3`；v3→v4 单事务新增 `account_source_rules`，`user_version=4`；失败回滚。

## 通知来源账户映射

- `SourceDiscovery` 仅在用户主动开始的 60 秒窗口内观察通知：记录 App 包名、应用名、渠道 ID/名称、最近时间、次数；不保存通知标题/正文，不落盘，窗口过期后仍可在当前进程查看上次结果。
- `NotificationCaptureListener` 先处理来源扫描（任何 App），再只对微信/支付宝做正式通知文本解析；未开启扫描时不记录其他 App 的来源。
- `AccountSourceResolver` 先过滤停用规则、归档账户和不存在的账户；同一来源优先匹配带渠道的规则，其次同渠道且带关键词，再同 App 关键词，最后整个 App；同级多条指向不同账户时返回 `AMBIGUOUS`，不猜。
- 自动规则归属只用于通知来源的新交易；待确认与编辑页可手动改账户。`AccountSourceBackfill` 只处理仍为 `account_id=NULL`、渠道为 `NOTIFICATION`、已确认且非转账的历史交易；不覆盖任何已分配账户。
- 来源规则随 JSON 导出/导入（schema 5；该规则自 schema 4 引入）：按账户名称+类型映射；账号 ID 不直接导出。旧 schema 1/2/3 导入时没有来源规则。

## 余额

- 只统计 `CONFIRMED`；待确认单独显示；归档账户不进入总余额。
- 已确认但账户不存在的交易计入“未分配金额”，不静默丢弃。
- 内部转账必须 from/to 都存在且不同，否则计未分配；外部转出扣款、转入加款。
- 期初日期仅展示，不按日期过滤历史。
- 校准生成 `balance_adjustments`，不修改历史流水。

## 退款

- 任何 `REFUND` 记录初始 `status=REFUND_UNLINKED`，用户可通过 `RefundLinkActivity` 手动选择一笔 `EXPENSE`（排除还款子类）确认。
- 自动关联由 `RefundMatcher` 完成：同包名、同商户、30 天内、已确认、未退款、原金额 ≥ 退款金额；同金额唯一优先，否则全部候选唯一才关联（支持部分退款）；多候选不猜。
- 关联后：退款记录 `linked_expense_id=原支出`，原支出 `refunded=1`；解除关联时两者恢复。
- 部分退款只记录实际退款金额，不按比例改原支出。

## 去重

- `dedupFingerprint = SHA256(package|type|amount|normalizeMerchant|eventTime/120000)`，用于来源指纹与去重辅助。
- 同包名、同类型（`EXPENSE`/`INCOME`）、同金额、同商户（双方都有商户时）、120 秒内跨通道重复：只合并来源，不新建主交易；任一商户为空时只在唯一候选时补来源，避免同金额不同商户误吞。
- 同商户 +/-120s 同金额但没有可合并来源：第二条仍建独立交易，追加 `MANUAL_REVIEW`，由用户确认是否重复。
- 通知与页面同金额、同类型、同商户 120s：只追加 source，不新建主交易。
- 同 session 的 OCR 结果合并到无障碍交易，不新建主交易。

## 分类规则与统计

- `CategoryAdvisor.advise()` 顺序：用户商户规则 → 用户关键词规则 → 学习商户规则 → 同商户已确认历史 → 内置关键词 → 无商户学习全局规则 → `CategoryGuesser`。`presetCategory()` 只返回用户规则命中，用于“应用到现有未分类账单”。
- 用户规则在 `CategoryRulesActivity` 新增/编辑/删除；`LedgerStore.upsertUserRule` 归一化商户或关键词后写入。`applyPresetsToUnclassified` 只更新 `category=未分类` 的交易，不触碰已分类记录。
- `SpendingStatistics.month(transactions, month, zone)` 统计当月 `EXPENSE+TRANSFER`：分类余额、每日净额、每日笔数；关联退款先按原支出 id 汇总，再按原支出金额封顶，避免负总额。未关联退款不抵扣。
- `PieChartView` 与 `CalendarHeatmapView` 用 Canvas 自绘；`StatsActivity` 按月加载现有账本，不保存派生汇总表。
- `ReportPeriods.latestClosed(now, zone)` 产出昨天、上月、上季；`shouldNotify` 要求周期结束晚于启用时间且 key 未送达；`ReportScheduler.ensureScheduled` 以 WorkManager 唯一周期任务约 00:05 运行；`ScheduledReportWorker` 调用 `MonthlyExpenseCalculator.sumBetween` 并用本地通知显示固定“截至23:59…”说明。

## 展示层（0.7.1）

- 视觉层只读现有账本与统计结果，不写回分类、金额或状态。`ThemeManager` 用 `AppCompatDelegate.setDefaultNightMode` 手动切换白天/夜晚，`res/values/colors.xml` 与 `res/values-night/colors.xml` 提供两套 token。
- `ui/CatArt` 根据待确认、缺金额/未分类、收入、大额（单笔支出 ≥ ¥500，仅展示）、餐饮、娱乐、深夜和兜底返回猫名；`ui/CatAssets` 按 `uiMode` 从 `assets/cats/day` 或 `assets/cats/night` 读取原图并保持最近邻；夜晚透明气泡 `cat_alert` 加暖米色贴纸底。`ui/CatMotion` 只在首页/统计页可见时跑 4dp `ObjectAnimator`，设置可关闭，无后台任务。
- `PieChartView` 的占比、`CalendarHeatmapView` 的等级阈值、`SpendingStatistics`/`BudgetSummary`/`MonthlyIncomeCalculator` 的计算均未改；统计页只改画布颜色、像素阶梯外观与布局。`CatArtTest` 仅测试展示映射。

## 安全

- SQLCipher 口令：32 随机字节转 hex；Keystore AES-GCM 包装，IV+ciphertext 存 SharedPreferences。
- `System.loadLibrary("sqlcipher")`，通过 `SQLiteDatabase.openOrCreateDatabase(File, password, null, null)` 打开。
- 无网络权限；无截图落盘。
- 导出 JSON/CSV 由 `LedgerExportService` 读取账本（含分类规则、来源账户规则、预算与不计收支标记），`LedgerExportFormatter` 输出 schema 5，经 SAF 写出；导入由 `ImportService` 解析、`ImportPlanner` 查重/可选合并预览，`LedgerStore.importBatch`/`importBatchWithMerges` 单事务写入，兼容旧 schema；不保留导入原文件。
- `allowBackup=false` + `dataExtractionRules` 排除敏感目录。

## 已知限制

- 无设备运行验证；旧账本迁移、余额、账户、退款自动关联、UI/采集/OCR/文件导入导出、WorkManager 定时触发需真机回归。
- 分类规则是本地启发式，不保证预测正确；用户应检查“按推测入账”的结果。
- 定时提醒依赖系统 JobScheduler；ColorOS 待机优化可能延后，不承诺准点。关闭期间不补发错过的更早周期。
- 分类推测是启发式，不保证准确；一键确认前应检查金额/商户/分类，尤其同商户同金额的连笔交易。
- 无前台服务；ColorOS 回收后可能漏记。
- 支付宝通知可能不可见；不做 adb 依赖。
- OCR 使用 `chi_sim+eng`，对支付页小字/深色模式的准确率需真实样本评估。


## 结构化导入（0.8.0）

- `ImportService.parseUri/parseText` 对非 JSON 账单使用 `LedgerImportParser`；XLSX 经 `XlsxWorkbookReader` 读取全部 sheet、隐藏标记、合并区与日期样式。
- `ImportService.preview` 先匹配/建议本地账户，再用既有 `CategoryAdvisor` 填可信分类；未知分类、缺账户、未配对转账保持 PENDING，`excludeFromStats=true` 暂不计统计。
- 性质、分类、流水号、账户方向、统计选择分别是独立字段；微信/支付宝官方 profile 只对明确的内部转账类型（充值、提现、信用卡还款）自动定内部转账。
- 转账配对：同一批内方向相反、同金额/币种、72 小时内且账户唯一的单边行合成一条 INTERNAL 交易，另一条作为来源证据，不重复写余额。内部/转入不进入支出。
- 退款唯一匹配：同商户、同币种、30 天内、原金额≥退款金额且唯一（同额优先）；否则保持 REFUND_UNLINKED。
- v6：transactions 增加统计原因、来源、原分类、配对/范围、批次、外部流水号与账户提示；新增 import_batches/import_items/import_rules/audit_log。`rollbackImportBatch` 删除本批未改动交易，发现后续修改或外部退款关联就拒绝。
- 本次没有把金额或汇率换算成统一币种，不跨币种合并统计；没有在真机执行迁移。

## 空树支付页 OCR（0.8.1）

- 正常页面仍需非空无障碍文本通过严格门控后才允许 OCR；0.8.1 只对一种例外开放：窗口事件出现同包支付类窗口（例如 OrderHandlerUI）后 5 秒内，同包目标窗口仍稳定为空、非聊天、截图能力可用且本会话尚未 OCR。
- CaptureCoordinator 记录 `PAYMENT_WINDOW_EVIDENCE`；空页先产生 `EMPTY_OCR_CANDIDATE`，260ms 后再次取窗口，仍为同一 windowId/代次/会话且为空才 `EMPTY_OCR_CONFIRMED` 并触发一次 OCR。
- OCR 结果继续经过 `PageSignalDetector` 的完整成功标题、附近金额、辅助结构门控；识别失败只记诊断，不生成占位交易。成功生成交易后把本 session 标为 accessibilityRecorded，避免后续无障碍再次记一笔。
- 普通 Lite 页面（无支付窗口证据）、聊天页、截图不可用、空文本多次或已试过的会话均不触发。

### 0.8.2 调整

- 0.8.1 的首次真机复现没有 OrderHandlerUI 窗口事件，因此证据判定补充：微信精确类名 `com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI` 本身可作为候选证据（仅 `com.tencent.mm` 包）。非支付包或聊天类仍拒绝。
- 该放宽只影响“是否进入一次 OCR 候选”；空窗口二次确认、单次会话限制和 OCR 文本的强标题/金额/辅助结构门控不变。

### 0.8.3 通知点开快捷入账

- 通知的 contentIntent 原本已指向该笔 TransactionEditActivity，但只有通过待确认列表进入时才携带推测结果。现在单据页加载待确认且分类为空的记录时，会在后台用 CategoryAdvisor 补算，随后显示“按推测入账”按钮。
- 快捷按钮复用编辑页保存流程，使用当前表单值，只把分类设为推测分类；允许未分配账户直接确认，和待确认列表的快捷入账一致。转账不显示该按钮，未关联原支出的退款也不显示。
- 判断和确认逻辑抽到纯 Java 类 PredictionQuickConfirm，待确认列表同步复用。

### 0.8.4 采集服务独立进程

- `AccessibilityCaptureService` 与 `NotificationCaptureListener` 声明为 `android:process=":capture"`、`android:stopWithTask="false"`。移除主界面任务栈时，主进程退出而采集进程保持运行，系统无障碍绑定不变。
- 因 Android 无障碍服务不能由普通应用自行重新启用，若 ColorOS 一键清理仍杀掉整个包或用户强行停止应用，只能由用户重新打开无障碍。主界面在状态为关闭时显示恢复提示和设置入口。
- 两个进程共享的 `CaptureState`、`CaptureTrace` 改用 `ProcessStateFile`：Properties 文件放在应用私有 `files/capture_state/`，读写用进程内锁加文件锁，写入采用临时文件加原子替换；首次使用从旧 SharedPreferences 迁移，不复制数据库口令。
- 采集进程不启动 WorkManager 周期报表调度，避免重复任务。数据库仍在主进程和采集进程各自打开 SQLCipher，依赖 SQLite 文件锁；本轮真机已验证主进程退出后采集进程仍能更新状态和接收微信事件，后续应避免在两个进程同时长时间批量写库。

### 0.8.5 前台服务保活

- 真机确认仅靠独立进程仍不够：ColorOS 清除最近任务时会把 `:capture` 一并杀掉，系统随后把无障碍服务加入 `crashed services`。
- 无障碍服务在清单中声明 `android:foregroundServiceType="specialUse"`，声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE` 权限及 specialUse 说明属性；`onServiceConnected` 时用低重要性静音常驻通知调用 `startForeground`，`onInterrupt`/`onUnbind`/`onDestroy` 时 `stopForeground`。
- 真机移除任务栈后，主进程和 `:capture` 均存活、无障碍仍绑定。前台服务豁免不能覆盖用户“强行停止应用”或系统更新后的强制停止，这两种情况仍需用户重新开启无障碍。