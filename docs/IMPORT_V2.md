# MoneyCat 结构化导入（0.8.0 / schema v6）

本文件说明 **0.8.0 已实现的行为**。所有计算只在本机；XLSX/CSV 不离开设备。

## 1. 字段分层

| 层 | 字段/数据库列 | 说明 |
|---|---|---|
| 交易性质 | `type` | EXPENSE / INCOME / TRANSFER / REFUND / ADJUSTMENT / UNKNOWN。分类从不决定性质。 |
| 分类 | `category`、`original_category` | 分类只是用途标签；“交易类型=转账”不会被当成性质。 |
| 统计 | `exclude_from_stats`、`stats_reason` | 内部转账、单边待配对、未知性质/分类暂不计。用户显式“是否计入统计”列可覆盖默认，但单边待配对始终不计。 |
| 账户方向 | `account_id`、`transfer_from_account_id`、`transfer_to_account_id`、`transfer_direction`、`transfer_scope`、`pair_state` | 内部转账两边记账；外部转账按出/入方向。 |
| 币种金额 | `amount_cents`（Integer 最小单位）、`currency` | 解析用 BigDecimal，拒绝超过 2 位小数；不同币种不混算。 |
| 退款 | `linked_expense_id`、`refund_policy` | 默认 LINK：唯一匹配原支出才冲减；未关联仍待确认。 |
| 来源 | `classification_source`、`classification_rule_id`、`external_txn_no`、`import_batch_id` | 记录是显式列、用户规则、关键词、默认或人工修正等来源；当前 UI 尚未提供规则编辑器。 |

## 2. 已支持格式与列

- 微信/支付宝官方账单：沿用原列名，例如微信“交易时间/交易类型/交易对方/商品/收/支/金额(元)/支付方式/当前状态/交易单号/商户单号/备注”；支付宝常见的“交易分类”会规范化到 MoneyCat 分类。
- 通用账单列名别名：日期（交易时间/日期/记账时间）、金额、借方金额、贷方金额、收支方向、交易性质、分类/交易分类、交易对方/商户、说明/商品、账户/支付方式、转出账户、转入账户、流水号/订单号、当前状态、币种、手续费、是否计入统计。
- 数字：千分位、¥/￥/$、括号负数、正负号、借贷列；日期：常见文本、Excel 1900/1904 序列号及日期样式。
- XLSX：全部工作表、表头不在首行、合并表头区、重复表头、空行、隐藏行（保留 hidden 标记）、公式的缓存结果。公式未缓存会当缺值报告，不执行宏或重新算公式。

## 3. 已实现规则

1. **内部转账默认不计收支**：零钱提现/充值、明确转出+转入账户、信用卡还款等；两边余额仍调整。信用卡账户类型为 `CREDIT_CARD`，还款减少负债。
2. **手续费拆分**：带手续费列且 >0 时另建一笔 EXPENSE；本金仍按原性质处理。
3. **成对转账防双计**：同批两条方向相反、同金额同币种、72 小时内且账户可区分的单边行，唯一匹配后合成一条 INTERNAL，只写一次余额，两条来源都保留。
4. **单边转账待配对**：缺另一方账户、候选不唯一或无法确认时 `pair_state=UNPAIRED`，状态 PENDING，`exclude_from_stats=1`，不记支出也不提前改余额。
5. **退款/冲正**：同商户、同币种、30 天内、原金额≥退款额的候选中，同额优先；只有候选唯一才自动关联。未关联保持 REFUND_UNLINKED；不擅自抵扣。
6. **未知不猜**：未知性质→UNKNOWN；未知分类→UNKNOWN_CATEGORY；未知/缺失账户→MISSING_ACCOUNT；都保持 PENDING，不进统计。可信的既有用户分类规则、内置商户关键词与历史学习仍可用于建议分类。
7. **去重**：有流水号用 账户提示、时间、金额、币种、对方、流水号 组成 `dedup_fingerprint`，并沿用 import 来源 session；没有流水号用同一组字段的指纹。重复导入只跳过，不覆盖手动修正；同金额同商户不同流水号保留。
8. **批次与回滚**：结构化导入一次事务写 transaction、来源、import_batches、import_items、audit_log。`LedgerStore.rollbackImportBatch(id)` 删除所有本批交易；若之后人工改过或批次外退款已关联，整批拒绝并给出原因。
9. **迁移 v5→v6**：新增字段与 import_batches/import_items/import_rules/audit_log；旧记录初始 `classification_source=''`。只把 `TRANSFER + transfer_direction=INTERNAL` 和 `TRANSFER + transfer_direction=IN` 的旧记录改为不计统计并记录原因；外部转出、原“不计收支”和已关联退款不重写。报表实时计算，无缓存可过期。

### 规则优先级（本期实际落地）

- 独立性质/分类列 → 用户既有商户/关键词分类规则 → 内置商户关键词 → 明确默认（转账/调整）。无法落到可信分类就待确认。
- 手工改动不在重导时被覆盖（重复行直接跳过）。**导入规则编辑器、可按流水号/账户配置的规则命中表尚未做界面；`import_rules` 只建了结构，当前没有读写 API。**

## 4. 脱敏合成样例与期望表

文件：

- [moneycat-synthetic.xlsx](../app/src/test/resources/import-samples/moneycat-synthetic.xlsx)
- [moneycat-synthetic.csv](../app/src/test/resources/import-samples/moneycat-synthetic.csv)
- 自动断言：[LedgerImportV2Test](../app/src/test/java/io/github/localledger/importing/LedgerImportV2Test.java)

合成样例共 3 个工作表，账单页有：表头在第 5 行（前面是合并标题）、两条重复表头、空行、隐藏行、¥ 千分位、括号负数、日期样式序列号、手续费、一笔双边内部转账、一笔单边转账、未知分类、一笔消费和一笔退款。

| 流水号 | 性质 | 分类 | 是否计入统计 | 账户方向 | 备注/期望 |
|---|---|---|---|---|---|
| SIM-001 | EXPENSE | 餐饮 | 是 | 微信零钱 出 | 1,234.50 元，CONFIRMED |
| SIM-002 | INCOME | 其他 | 是（收入） | 银行卡 入 | ¥8,000.00，CONFIRMED |
| SIM-003 | TRANSFER / INTERNAL / PAIRED | 转账 | 否 | 微信零钱 → 银行卡 | 500.00；两边余额变动，支出不变 |
| SIM-004 | TRANSFER / INTERNAL | 转账 | 否 | 招商银行储蓄卡 → 招商银行信用卡 | 2,000.00 还款，不计支出 |
| SIM-004:fee | EXPENSE | 其他 | 是 | 招商银行储蓄卡 出 | 3.50 手续费单独计入 |
| SIM-005 | TRANSFER / INTERNAL | 转账 | 否 | 招商银行储蓄卡 → 支付宝余额 | 100.00 充值 |
| SIM-006 | TRANSFER | 转账 | 否 | 只有微信零钱 出 | 77.00，待配对，PENDING，不算支出 |
| SIM-007 | EXPENSE | 未分类 | 否（待确认） | 现金 出 | UNKNOWN_CATEGORY，PENDING |
| SIM-008 | EXPENSE | 餐饮 | 是 | 现金 出 | “(45.60)”=45.60；日期由 Excel 序列号解析 |
| SIM-009 | INCOME | 其他 | 是（收入） | 银行卡 入 | 99.99；隐藏行仍读取且 hidden=true |
| SIM-010 | EXPENSE | 购物 | 是 | 微信零钱 出 | 200.00，退款的原支出 |
| SIM-011 | REFUND（LINK） | 购物 | 冲减原支出 | 微信零钱 入 | 200.00；与 SIM-010 唯一关联变 CONFIRMED |

同一批两张单边行（PAIR-OUT、PAIR-IN）的另一个内联 CSV 测试会合成 1 条内部转账、2 个来源，证明只记一次。按合成样例的账户余额预期（六个账户各期初 1,000.00 元）依次为：-734.50、9,599.99、-1,103.50、3,000.00、1,100.00、954.40；总支出 1,283.60 元。CSV 样例的“1,234.50”解析为 123,450 分并识别退款。

## 5. 验证状态与限制

- 已做：158 个 JVM 单测通过（新增 6 个 v2 导入测试）、lint 0 error、APK PASS。
- 对用户提供的真实微信账单做了解析 sanity check：1 个工作表、452 条候选、0 解析错误，未保存或打印个人明细；它没有替代完整导入/迁移验收。
- 未做：没有安卓真机/模拟器，所以 v5→v6 迁移、SQLCipher 实际批次写入/撤销、界面预览和最终截图录屏尚未真机验证。升级前务必导出 JSON。
- 保留原币种；非 CNY 的行标为待人工且暂不计入现有人民币统计，不做汇率换算。不提供“退款按收入/排除”的完整规则 UI；“refund_policy”默认 LINK 已落地。导入规则管理界面与按流水号/账户的用户规则引擎是下一阶段。
