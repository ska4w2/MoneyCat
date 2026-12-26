# MoneyCat 像素猫视觉规范（0.7.1）

> 设计关键词：**温暖、治愈的像素小账本**。猫只作为情绪和信息提示，不把整页做成游戏画面。
> 本文件描述展示层。金额、余额、预算、统计、去重、导入导出、数据库和采集/OCR 规则不在本规范内。
> 静态预览与素材分配的可视化定稿只保存在开发机的 `design-preview/`（整个目录被 `.gitignore` 排除，不随公开仓库发布）；下面的规范保留完整说明。

## 1. 日/夜主题

- 两套独立的颜色资源：`res/values/colors.xml`（白天）与 `res/values-night/colors.xml`（夜晚）。Activity 通过 `getColor(...)`、系统 `?android:colorBackground` 与资源限定符自动取对应颜色。
- 默认白天，不随系统时间自动换。设置 → 外观 → **夜间模式** 手动切换：`ThemeManager.setNight()` 保存 `ui_night_mode`，用 `AppCompatDelegate.setDefaultNightMode` 重建页面，不重建数据库。
- 状态栏/导航栏颜色跟随 `bg`；夜间状态栏图标为浅色。启动时在 `LedgerApp.onCreate` 调 `ThemeManager.applySaved()`，窗口 `uiMode` 配置变更由 AppCompat 处理。

| 语义 | 白天 | 夜晚 |
|---|---|---|
| 页面底 `bg` | `#F7F3E9` 奶油纸 | `#242424` 深炭 |
| 卡片 `surface` / `surface_alt` | `#FFFDF6` / `#F5EEDF` | `#2F2F31` / `#393735` |
| 主文字 `ink` / 次文字 `muted` | `#33302E` / `#8A8378` | `#F0EBE2` / `#ABA398` |
| 描边 `line` / `line_soft` | `#E7DDC9` / `#EFE6D5` | `#48433C` / `#3C3833` |
| 主按钮 `accent` / 按下 / 按钮文字 | `#E8A33D` / `#D18B28` / `#38240A` | `#E8A33D` / `#CC8A2B` / `#2C1E09` |
| 浅金高亮 `accent_soft` / `accent_ink` | `#F9E8BA` / `#6D4610` | `#443720` / `#F0BE71` |
| 主卡 `hero_bg` → `hero_bg_end` | `#FFF8E9` → `#FFF1DA` | `#30302F` → `#2B2A29` |
| 主卡光晕 `hero_glow` | `#FFE9BA` | `#40341E` |
| 主卡标题/副标题 | `#33302E` / `#7D7468` | `#F0EBE2` / `#B5AC9F` |
| 支出 `expense` | `#C1574E` 陶土红 | `#E68C81` 珊瑚红 |
| 收入 `income` | `#5E864D` 柔绿 | `#8EBC7E` 提亮柔绿 |
| 硬阴影 `card_shadow` | `#DED1BC` | `#191919` |
| 预算轨道 `budget_track` | `#EFE0C3` | `#4A4237` |
| 小标签 `chip_bg` / `chip_border` | `#F3E8D1` / `#E5D6BC` | `#39342C` / `#4C4438` |
| 夜间警示贴纸底 `night_sticker` | `#F4E6CF` | `#F2E3C9` |
| 禁用 `control_disabled` | `#D8CEBC` | `#514C45` |

兼容别名：旧代码里的 `teal`、`teal_dark`、`teal_soft`、`amber` 等不再是墨绿色系，已被映射到金棕/浅金（白天 `teal=#8A5A16`、`teal_soft=#F6E3BB`；夜晚 `teal=#E8B15D`、`teal_soft=#453923`）。新样式优先使用 `accent*`、`hero*`、`expense`、`income` 等语义名。

## 2. 字体与字号

- 字体文件在 `res/font/unifont.otf`，来自用户提供的 `unifont-16px.otf`（本地私有资产，不进公开仓库）。样式在 `res/values/themes.xml` / `res/values/dimens.xml`。
- **Unifont**：页面标题、金额（含余额/预算/统计大数）、区块标题、空状态主标题、主按钮文字、品牌字标。用 `android:fontFamily="@font/unifont"`，字距略放松，保证像素字形清楚。
- **系统无衬线**：正文、说明、交易标题、分类/账户/时间元信息、输入文字、开关与标签、备注，使用默认系统字体；不要为了“像素感”牺牲可读性。
- 字阶（sp，`res/values/dimens.xml`）：页面主标题 24–26、余额大数 32–36、月份/区块大标题 19–22、主按钮 16、流水标题 15、正文/说明 12–14、小标签 10–11。行距略宽，银行卡号/订单号类不展示，备注允许换行不截断。
- 色彩对比：白天主文字在奶油底 ≥ 7:1；夜晚暖白在深炭底 ≥ 11:1。次文字与禁用文字只用于非关键说明。不要用颜色作为唯一状态标记，待确认/不计收支同时显示文字或图标。

## 3. 形状、卡片与背景

- 背景：`bg_paper.xml` 是底色上很淡的 4dp/像素点阵（非动画、非位图），避免纯色页死板但不干扰读数。
- 卡片：`bg_card.xml` 大圆角 18–22dp，细 1–2dp 暖色描边，右下 1–3dp 实心偏移阴影（用 `layer-list` 而不是模糊阴影），像贴纸手账。主要区块之间 14–18dp 间距。
- 主按钮：琥珀实心圆角 14dp；次按钮：surface + 描边；危险操作：red_soft 底 + red 字。按下用 ripple/颜色变化，禁用用 `control_disabled`。可点目标高度 ≥ 48dp。
- 小标签：圆角胶囊 `bg_pill*`，类型/状态/预算百分比等；颜色由语义决定（成功绿、警告金、危险红、普通中性）。不额外堆叠同类标签。
- 输入框：surface 底、细描边、圆角 12dp、深色 hint；焦点时描边 accent。Spinner 与 EditText 外观统一，弹窗沿用主题。

## 4. 猫素材系统

### 4.1 两套独立素材

- 白天：`app/src/main/assets/cats/day/`，夜晚：`assets/cats/night/`，仅由 `CatArt` 按当前 `uiMode` 选目录并 `CatAssets.load` 读取。文件名分别为 `cat_alert.png`、`cat_fish.png`、`cat_happy.png`、`cat_more.png`、`cat_question.png`、`cat_sleep.png`，白天还含 `cat_music.png`，夜晚还含 `cat_heart.png`；另有 `coin.png`。
- 夜晚娱乐绝对不用白天的 `cat_music`；白天不出现 `cat_heart`。两套所有普通猫均由用户提供的原图复制，不做重绘；加载用 nearest-neighbor（`BitmapFactory` 缩放关闭滤波、`BitmapDrawable.setFilterBitmap(false)`），保持硬像素边。等比 fitCenter，不拉伸、不裁掉自带气泡。
- `CatAssets.load` 对夜晚 `cat_alert` 加 `night_sticker` 暖米色小贴纸底（原图气泡内透明，深色底上黑描边会消失）。其它猫保留透明底，直接放在卡片上。
- 猫图一律 `importantForAccessibility=no` / `contentDescription=null`；情绪负载是图片，状态含义由旁边文字承担。
- 素材和 Unifont 仅是本地私有资源，不上传任何外部服务、不进公开仓库。`.gitignore` 排除 `app/src/main/assets/cats/` 与 `app/src/main/res/font/unifont.otf`。当前构建仍引用 `@font/unifont`，因此公开源码树需要另行提供字体（或以后增加无私有字体时的替代样式）才能完成资源编译；`CatAssets.load` 运行期遇猫图缺失只跳过图片、不会让账本崩溃。私有素材随本地 APK 安装。

### 4.2 语义映射（`ui/CatArt`）

纯展示映射，绝不写回交易；输入为空/不在白名单时安全回退到 `cat_more`（白天）或夜晚 `cat_heart` 之外的 `cat_more`，不会错用另一套。

| 条件（按优先级） | 白天猫 | 夜晚猫 | 说明 |
|---|---|---|---|
| 待确认、金额缺失/0、分类为“未分类”、类型或方向存疑 | `cat_question` | `cat_question` | 有不确定就让用户知道，不装懂 |
| `TransactionType.INCOME` | `cat_happy` | `cat_happy` | 收入（红包、收款） |
| 已确认的第一笔流水（空→有） | `cat_happy` | `cat_happy` | 当天第一笔也可用开心猫，属于展示 |
| 支出且金额 ≥ `CatArt.LARGE_EXPENSE_CENTS = 50_000`（¥500） | `cat_alert` | `cat_alert` | 大额提醒，仅头像，不代表预算超支/异常；白天白气泡、夜晚垫贴纸 |
| 分类餐饮 | `cat_fish` | `cat_fish` | 正餐及一般餐饮 |
| 分类“娱乐”（游戏充值等） | `cat_music` | `cat_heart` | 夜晚用爱心猫，绝不混用 |
| 本地时间 23:00–05:59 的普通支出 | `cat_sleep` | `cat_sleep` | 夜宵等夜间流水；不拿睡觉猫代娱乐 |
| 其他 | `cat_more` | `cat_more` | 购物、日用等普通消费兜底 |

- 金币猫 `coin.png` 的最终来源：从用户提供的 `cat_coin.mp4` 抽帧里裁出金币（去除视频背景/底部生成器水印），气泡与猫身采用同套官方 `cat_happy.png` 模板，因此气泡粗细与其它猫一致；夜晚同法用夜晚素材。原视频不进 APK。
- 首页主卡猫咪旁独立小字「今天也有好好记账」，放在猫的左侧，不覆盖原生气泡。统计页洞察：白天用 `cat_music`，夜晚用 `cat_heart`。

### 4.3 动效

- 金币猫的轻动效只在 `MainActivity` 头卡与 `StatsActivity` 月总览：`CatMotion.start(view)` 启动 `ObjectAnimator` 对 `translationY` 做 0 → −4dp → 0、2400ms、`RESTART`、加减速插值；页面 `onPause` 调 `CatMotion.stop` 归零。无后台任务，无视频解码，也不扩展到大猫/列表猫。
- 设置 → 外观 → **金币猫动画**（默认开）保存 `ui_coin_animation`。`ThemeManager.isCoinAnimationEnabled` 为假，或系统动画缩放为 0（`Settings.Global.ANIMATOR_DURATION_SCALE` 读取失败也视为关闭）时，只显示静态金币猫。
- `CatMotion` 用 `view.setTag(animator)` 保存引用，不使用自定义 `R.id`（资源合并会导致编译期 R.id 不稳定）。

## 5. 页面规范

### 5.1 首页（`activity_main.xml`）

- 顶部：左品牌「MoneyCat」+ 像素爪印（Unifont + 橙金），右侧主题胶囊（白天亮橙圆 / 夜晚月亮）。主题胶囊是静态状态提示，不是业务按钮；真正的切换在设置页。
- 余额主卡（原 `balance_total` 等 ID 保留）：日期/问候、金币猫右侧、总余额大号 Unifont，下留「已确认入账 · 待确认 xx 暂不计入」。
- 月报卡：本月总支出（含转账、退款冲正）与本月收入（只算收入）双列，用红/绿；口径说明小字。
- 月预算卡：若已设置显示 已用/预算、剩余、百分比胶囊、分段像素进度条；未设置显示「未设置预算」。**只读** `BudgetSummary`，不改计算。
- 快捷动作：`+ 记一笔` 琥珀主按钮；`收支统计` 次按钮带月份胶囊；`导入历史`、`批量管理` 用次按钮/小胶囊，保持原有点击业务。
- 待确认入口：问号猫 + 「有 N 笔等我猜分类」，右侧「去看看 →」。原通知栏/权限/DB 错误卡保留原 ID、逻辑，只换主题样式；未授权时仍可点。
- 最近流水：`RecyclerView` + `TransactionAdapter`。每条左侧自适应猫气泡（24–32dp 宽，最多 36dp 高），标题、分类/时间/账户元信息、右侧金额；已确认/待确认、转账、不计收支等状态用胶囊；`item_prediction` 与「按推测入账」按钮仍仅在待确认且有预测时显示。**「不计收支」的小标签**是纯展示；编辑页才有实际开关。
- 空账本：`recent_empty` 容器用 `cat_happy` 图 +「今天还没有流水」+ 说明 + 「＋ 记下第一笔」按钮；空态点击行为同为新增流水，原加载失败/错误 Toast 保留。其它列表空态统一使用小像素猫 + 一行解释，不用整屏大猫。
- 点流水仍进 `TransactionEditActivity`；点「收支统计」仍进 `StatsActivity`；点待确认/批量/设置/导入导出行为不变。不要因为视觉重排改变 View ID 或顺序导致旧测试/权限逻辑失效。

### 5.2 统计页（`activity_stats.xml`）

- 顶栏：返回 + 大标题「收支统计」+ 日/夜胶囊；月份切换行。
- 月度总览卡：Unifont 大号月总支出、金币猫（轻动效）、预算/剩余胶囊、本月收入、预算已用%。显示口径「含转账 · 已冲正退款」「预算已用 xx%」。
- 洞察卡：按当月第一高占比分类（排除 0 金额），白天 `cat_music` 若娱乐最高，否则按分类映射；夜晚用夜景爱心猫等。文案只复述现有统计（金额与占比），只展示一个分类，不新增预测/算法。
- 分类环形图 `PieChartView`：**在小区块用 Android Canvas 画后按最近邻放大的思路只影响边缘外观**，实际实现是把矩形扇区在低分辨率画布上画弧并最近邻放大；颜色取 `chart_1..9`，相邻扇区之间留 1–2 像素底色间隙形成阶梯虚线感；中心写本月总支出；占比仍是 `amount / total`。不要改 `SpendingStatistics`、分类聚合、金额精度或金额显示格式。
- 图例：双列小卡，每项颜色方块、分类名、百分比、金额，最多 5 项，超过归「其他」。颜色与扇区顺序一致，扇区大号/金额跟现有统计相同。
- 热力图 `CalendarHeatmapView`：保留原“周一开头、7 列、当月天数、未来/无消费浅格、等级由金额决定、最费钱一天”等数据计算；只把 drawable 改为像素小格、取新 `heat_*` 颜色、夜晚亮度反转（浅格深底，高值亮金），今天的 `heat_today_stroke` 保留。下方只展示现有汇总和说明，不再加新点击功能。
- 数据口径不变：月支出来自 `SpendingStatistics`/`MonthlyExpenseCalculator`（含转账、退款按原支出冲正、排除 `excludeFromStats`），月收入来自 `MonthlyIncomeCalculator`，预算来自 `BudgetSummary`。图表不负责统计。

### 5.3 编辑、详情与其余页面

- 共用 day/night token、Unifont 标题/金额、圆角卡片、theme/style；表单控件高度、点击热区保持。
- `TransactionEditActivity`：保留原字段与保存逻辑，增加账户、转账方向、不计收支开关、分类预测行；保存前不因视觉修改改变校验条件。
- `PendingActivity`：问号/预测猫映射；新批量、忽略、恢复与一键确认按钮只调现有 `AutoPostPolicy` 与 store 方法，不新增自动确认条件。
- `SettingsActivity`：外观卡（夜间模式、金币猫动画）、统计口径说明仍只读；预算设置/分类规则入口保留。关闭动画/切夜后立即生效或重建，不写交易。
- 账号/账户/预算/分类规则/批量管理/来源账户/诊断/导入预览等其余页面：全部依靠换色 token 与共享 drawable 适配日夜；不改变字段、路由、数据库或统计。
- 空状态：统一 `TextView` + 顶部小像素猫（`CatAssets.setCompoundDrawableTop`），文案保持现状；可选主按钮沿用原 ID/行为。
- 启动图标：`mipmap-anydpi-v26/ic_launcher*.xml` 的 adaptive foreground 使用 `@drawable/ic_launcher_cat`，本地 `drawable-nodpi/ic_launcher_cat.png`（白天开心猫），`drawable-night-nodpi/ic_launcher_cat.png`（夜晚开心猫）；背景为 `@color/launcher_background`（日 #E8A33D / 夜 #242424）。旧矢量 `ic_launcher_foreground.xml` 不再引用。

## 6. 可访问性与限制

- 猫图不参与 TalkBack；按钮/开关有中文 `contentDescription` 或可见文本；最小触控 48dp。不要仅凭颜色区分收入/支出，转账/不计收支有文字标签。
- 字体为 16px 位图式 Unifont，在超大系统字号下可能显宽；标题/金额 TextView 允许缩放并避免固定高度裁切；长商户名、备注换行，金额保持右对齐。预览使用 430dp 逻辑宽，需在 360dp 左右窄屏实测不溢出（尚未真机回归）。
- 输入/弹窗/Toast 文案均走 `strings.xml`，不在代码里新拼用户可见文本。日期/金额格式复用原工具类；金额显示不改千分位/小数/符号规则。
- 视觉改版不改任何业务数据；`CatArt` 选择、动画开关、日夜选择只在展示层/UI prefs 中，不进入交易表、导出 JSON 或统计。
- 已在 JVM 上验证：151 个单测（含 `CatArtTest` 5 项），`Packed` 资源/Manifest/AAPT2/16KB/权限/SQLCipher/OCR 资产通过；没有真机连接，UI 的最终实际渲染、字体缺字、动画流畅度与各页面深色对比还需安装目测。

## 7. 本地素材与预览

- `design-preview/assets/`：解包后的白天/夜晚原图、透明金币猫、抽帧候选；`design-preview/out/`：`home-day.png`、`home-night.png`、`stats-day.png`、`stats-night.png`、`empty-day.png`、`empty-night.png` 和局部检查图。全部是本地假数据，不属于 APK 业务数据。
- 复现预览：`design-preview/tools/render.py`（需 Edge 与 Pillow 环境），静态 HTML 内联本地素材和 Unifont；不访问网络、不上传。
- `.gitignore` 排除本地原始 zip、字体文件、`design-preview/` 输出/缓存以及 `app/src/main/assets/cats/` 与 `app/src/main/res/font/unifont.otf`；公开仓库只包含生成脚本/规范/纯代码。


## 0.8.0 界面补齐

- 标签/按钮/标题默认 Unifont，正文、备注和输入正文保留系统字体；最近流水与待确认/空状态的素材名统一为 `cat_*.png`。
- `PixelBudgetBar` 只读 ProgressBar 的 progress，分 18 格；不改预算计算。
- `CoinView` 只绘制透明金币层，`CatMotion` 5 秒 0→360°；`coin_shell.png` 为静止猫和气泡，可在设置中关闭动画。
- 本月收支前为独立 8dp 红/绿点；未分配只显示金额，不催促补账户。