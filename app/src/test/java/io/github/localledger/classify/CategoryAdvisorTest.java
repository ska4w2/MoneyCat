package io.github.localledger.classify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;

import io.github.localledger.model.Categories;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class CategoryAdvisorTest {
    @Test
    public void userMerchantRuleWinsBeforeLearningAndGuess() {
        CategoryRule rule = user("星巴克", "", "餐饮");
        CategoryAdvisor advisor = new CategoryAdvisor(
                Collections.singletonList(rule), new ArrayList<>());
        Transaction target = expense("星巴克");
        CategoryAdvisor.Advice advice = advisor.advise(target);
        assertEquals("餐饮", advice.category);
        assertTrue(advice.fromUserRule);
        assertEquals("预设商户规则", advice.reason);
        assertEquals("餐饮", advisor.presetCategory(target));
    }

    @Test
    public void keywordRuleMatchesMerchantAndPresetOnlyUsesUserRules() {
        CategoryAdvisor advisor = new CategoryAdvisor(
                Collections.singletonList(user("", "咖啡", "餐饮")), new ArrayList<>());
        Transaction target = expense("上海咖啡有限公司");
        assertEquals("餐饮", advisor.advise(target).category);
        assertEquals("餐饮", advisor.presetCategory(target));
        assertNull(advisor.presetCategory(expense("滴滴出行")));
        assertEquals("交通", advisor.advise(expense("滴滴出行")).category);
    }

    @Test
    public void confirmedHistoryBeatsBuiltInGuess() {
        ArrayList<Transaction> history = new ArrayList<>();
        history.add(confirmed("小馆", "购物"));
        history.add(confirmed("小馆", "购物"));
        history.add(confirmed("小馆", "购物"));
        CategoryAdvisor advisor = new CategoryAdvisor(new ArrayList<>(), history);
        CategoryAdvisor.Advice advice = advisor.advise(expense("小馆"));
        assertEquals("购物", advice.category);
        assertTrue(advice.reason.contains("历史"));
    }

    @Test
    public void learnedCategoryWithoutMerchantStillHelps() {
        CategoryRule rule = new CategoryRule();
        rule.category = "餐饮";
        rule.kind = CategoryRule.KIND_LEARNED;
        rule.hitCount = 2;
        CategoryAdvisor advisor = new CategoryAdvisor(
                Collections.singletonList(rule), new ArrayList<>());
        assertEquals("餐饮", advisor.advise(expense("")).category);
    }

    private static CategoryRule user(String merchant, String keyword, String category) {
        CategoryRule rule = new CategoryRule();
        rule.merchantNorm = merchant;
        rule.keyword = keyword;
        rule.category = category;
        rule.kind = CategoryRule.KIND_USER;
        rule.enabled = true;
        return rule;
    }

    private static Transaction expense(String merchant) {
        Transaction transaction = new Transaction();
        transaction.merchant = merchant;
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 1200L;
        transaction.category = Categories.NONE;
        transaction.eventTime = 1_764_550_000_000L;
        return transaction;
    }

    private static Transaction confirmed(String merchant, String category) {
        Transaction transaction = expense(merchant);
        transaction.category = category;
        transaction.status = TransactionStatus.CONFIRMED;
        return transaction;
    }
}
