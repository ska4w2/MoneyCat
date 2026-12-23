package io.github.localledger.config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 支付结果页锚点。0.6.3 起只把完整、靠顶部的成功标题作为强信号；
 * “已支付/已付款”是弱标题，需更多辅助结构。规则尚未在微信/支付宝多版本上校准。
 */
public final class RuleConfig {
    public static final int RULE_VERSION = 4;

    /** 可作为结果标题的完整成功文案。 */
    public static final List<String> STRONG_PAGE_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "你已收款资金已存入零钱", "你已收款", "你已收钱",
            "支付成功", "付款成功", "转账成功", "退款成功", "收款成功", "确认收款", "交易成功",
            "退款到账", "已到账", "还款成功", "扣款成功", "支付完成",
            "收款到账", "已收钱", "已收到转账", "已存入零钱"
    ));

    /** 弱标题；即便结构完整也要求至少两类辅助信息，不单独触发。 */
    public static final List<String> WEAK_PAGE_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "已支付", "已付款"
    ));

    /** 出现这些文案说明不是支付结果页，直接拒绝。 */
    public static final List<String> REJECT_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "确认付款", "待支付", "支付失败", "付款失败", "转账失败", "退款失败",
            "请输入金额", "输入金额", "聊天", "发送消息", "语音输入",
            "加入购物车", "立即购买", "去结算", "提交订单", "确认订单", "购物车",
            "选择规格", "商品详情", "确认收货", "待发货", "待收货",
            "退款申请", "申请退款", "退款中", "退款处理中", "售后", "领券", "优惠券"
    ));

    /** 结果页的辅助结构类别：至少命中一个类别才允许触发。 */
    public static final List<String> AUX_MERCHANT_LABELS = Collections.unmodifiableList(Arrays.asList(
            "商户", "收款方", "收款人", "付款方", "付款给", "转账给", "对方", "商家", "店铺"
    ));
    public static final List<String> AUX_METADATA_LABELS = Collections.unmodifiableList(Arrays.asList(
            "金额", "交易单号", "订单号", "支付时间", "付款时间", "转账时间", "收款时间",
            "退款时间", "到账时间", "支付方式", "付款方式", "交易时间", "账单详情",
            "原支付方式", "退款金额", "收款时间", "完成时间"
    ));
    public static final List<String> AUX_ACCOUNT_LABELS = Collections.unmodifiableList(Arrays.asList(
            "零钱", "银行卡", "余额", "已存入零钱", "到账"
    ));
    public static final List<String> AUX_ACTION_LABELS = Collections.unmodifiableList(Arrays.asList(
            "查看账单", "返回商家", "查看订单", "完成"
    ));

    public static final List<String> REFUND_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "退款", "退回", "退还", "已退"
    ));
    public static final List<String> INCOME_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "收款", "已收款", "入账", "收入", "到账", "已到账", "收到"
    ));
    /** 社交收款结果页；优先于“转账”判断，避免“确认收款”被误判为转出。 */
    public static final List<String> INCOME_RECEIPT_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "确认收款", "确认收钱", "收款成功", "收款到账", "收到转账", "已收到转账",
            "你已收款", "你已收钱", "已收款", "已收钱", "已存入零钱", "资金已存入零钱"
    ));
    public static final List<String> TRANSFER_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "转账", "还款", "资金流转"
    ));
    public static final List<String> REPAYMENT_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "还款", "花呗", "信用卡", "房贷", "车贷", "借呗", "白条"
    ));
    public static final List<String> EXPENSE_ANCHORS = Collections.unmodifiableList(Arrays.asList(
            "支付", "付款", "消费", "扣款", "支出", "已支付", "已付款"
    ));

    public static final Pattern PAYMENT_ACTIVITY = Pattern.compile(
            "(?i)(pay|payment|bill|receipt|trade|transfer|refund|success|order|cashier|checkout)");

    /** 微信/支付宝聊天 Activity。采集入口和 OCR 入口都以此做硬拦截。 */
    public static final Pattern CHAT_ACTIVITY = Pattern.compile(
            "(?i)(chat|chatting|chatroom|conversation|messageui|imui)");

    private RuleConfig() {
    }
}
