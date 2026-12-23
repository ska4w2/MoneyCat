package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class CapturePipelineNotificationTest {

    @Test
    public void mergesUniqueSameTypeAndSameCounterparty() {
        Transaction candidate = transaction(TransactionType.TRANSFER, "张三");
        ParsedFields parsed = parsed(TransactionType.TRANSFER, "张三");
        assertSame(candidate, CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void rejectsDifferentCounterparty() {
        Transaction candidate = transaction(TransactionType.TRANSFER, "张三");
        ParsedFields parsed = parsed(TransactionType.TRANSFER, "李四");
        assertNull(CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void rejectsTypeMismatch() {
        Transaction candidate = transaction(TransactionType.INCOME, "张三");
        ParsedFields parsed = parsed(TransactionType.TRANSFER, "张三");
        assertNull(CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void multipleCandidatesNeverAutoMerge() {
        List<Transaction> candidates = Arrays.asList(
                transaction(TransactionType.TRANSFER, "张三"),
                transaction(TransactionType.TRANSFER, "张三"));
        assertNull(CapturePipeline.chooseNotificationMatch(
                candidates, parsed(TransactionType.TRANSFER, "张三")));
    }

    @Test
    public void rejectsTypeMismatchForExpense() {
        Transaction candidate = transaction(TransactionType.EXPENSE, "星巴克");
        ParsedFields parsed = parsed(TransactionType.INCOME, "星巴克");
        assertNull(CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void rejectsDifferentMerchantForExpense() {
        Transaction candidate = transaction(TransactionType.EXPENSE, "星巴克");
        ParsedFields parsed = parsed(TransactionType.EXPENSE, "瑞幸咖啡");
        assertNull(CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void uniqueCandidateIsFallbackWhenMerchantIsMissing() {
        Transaction candidate = transaction(TransactionType.INCOME, "张三");
        ParsedFields parsed = parsed(TransactionType.INCOME, "");
        assertSame(candidate, CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed));
    }

    @Test
    public void refundCandidateIsNeverMerged() {
        Transaction candidate = transaction(TransactionType.REFUND, "张三");
        assertNull(CapturePipeline.chooseNotificationMatch(
                Collections.singletonList(candidate), parsed(TransactionType.TRANSFER, "张三")));
    }

    @Test
    public void extractsCounterpartyFromNotificationText() {
        assertEquals("张三", PaymentTextParser.extractCounterparty("微信支付", "收到张三的转账 20.00元"));
        assertEquals("李四", PaymentTextParser.extractCounterparty("微信支付", "李四向你转账 20.00元"));
        assertEquals("", PaymentTextParser.extractCounterparty("微信支付", "微信支付到账 20.00元"));
    }

    private static Transaction transaction(TransactionType type, String merchant) {
        Transaction transaction = new Transaction();
        transaction.type = type;
        transaction.merchant = merchant;
        return transaction;
    }

    private static ParsedFields parsed(TransactionType type, String merchant) {
        ParsedFields fields = new ParsedFields();
        fields.type = type;
        fields.merchant = merchant;
        return fields;
    }
}
