package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.PendingReason;

public class AccountSourceResolverTest {
    private static final String WX = "com.tencent.mm";

    @Test
    public void channelSpecificRuleWinsOverWholeAppRule() {
        List<Account> accounts = accounts(account(1, "微信零钱", AccountType.WECHAT),
                account(2, "微信经营", AccountType.OTHER));
        List<AccountSourceRule> rules = Arrays.asList(
                rule(1, WX, "", "", 1), rule(2, WX, "transfer", "", 2));
        AccountSourceResolver.Resolution result = AccountSourceResolver.resolve(
                WX, "transfer", "转账到账通知", rules, accounts);
        assertEquals(AccountSourceResolver.Outcome.MATCHED, result.outcome);
        assertEquals(Long.valueOf(2), result.accountId);
        assertEquals(2L, result.ruleId);
    }

    @Test
    public void keywordBeatsGeneralAndMissingChannelGoesUnmapped() {
        List<Account> accounts = accounts(account(1, "微信零钱", AccountType.WECHAT),
                account(2, "退款账户", AccountType.OTHER));
        List<AccountSourceRule> rules = Arrays.asList(
                rule(1, WX, "", "", 1), rule(2, WX, "", "退款", 2));
        AccountSourceResolver.Resolution matched = AccountSourceResolver.resolve(
                WX, "payment", "已退款到账", rules, accounts);
        assertEquals(AccountSourceResolver.Outcome.MATCHED, matched.outcome);
        assertEquals(Long.valueOf(2), matched.accountId);
        AccountSourceResolver.Resolution unmapped = AccountSourceResolver.resolve(
                WX, "other", "一般通知", Collections.singletonList(
                        rule(3, WX, "transfer", "", 1)), accounts);
        assertEquals(AccountSourceResolver.Outcome.UNMAPPED, unmapped.outcome);
        assertEquals(PendingReason.SOURCE_ACCOUNT_UNMAPPED, unmapped.pendingReason);
        assertNull(unmapped.accountId);
    }

    @Test
    public void bankRuleIgnoresChannelsAndKeywords() {
        List<Account> accounts = accounts(account(1, "银行卡", AccountType.BANK),
                account(2, "别的卡", AccountType.BANK));
        AccountSourceRule bank = rule(1, "com.example.bank", "transaction", "尾号1234", 1);
        AccountSourceResolver.Resolution result = AccountSourceResolver.resolve(
                "com.example.bank", "anything", "没有数字", Collections.singletonList(bank),
                accounts);
        assertEquals(AccountSourceResolver.Outcome.MATCHED, result.outcome);
        assertEquals(Long.valueOf(1), result.accountId);
    }

    @Test
    public void sameSpecificityDifferentAccountsIsAmbiguous() {
        List<Account> accounts = accounts(account(1, "账户一", AccountType.OTHER),
                account(2, "账户二", AccountType.OTHER));
        List<AccountSourceRule> rules = Arrays.asList(
                rule(1, "com.example.notify", "", "", 1),
                rule(2, "com.example.notify", "", "", 2));
        AccountSourceResolver.Resolution result = AccountSourceResolver.resolve(
                "com.example.notify", "", "", rules, accounts);
        assertEquals(AccountSourceResolver.Outcome.AMBIGUOUS, result.outcome);
        assertEquals(PendingReason.SOURCE_ACCOUNT_AMBIGUOUS, result.pendingReason);
        assertEquals(2, result.candidateAccountIds.size());
    }

    @Test
    public void disabledOtherPackageAndArchivedAccountProduceNoRule() {
        Account archived = account(1, "归档", AccountType.OTHER);
        archived.archived = true;
        AccountSourceRule disabled = rule(1, WX, "", "", 2);
        disabled.enabled = false;
        AccountSourceRule wrongPackage = rule(2, "com.example.other", "", "", 2);
        AccountSourceResolver.Resolution result = AccountSourceResolver.resolve(
                WX, "", "", Arrays.asList(disabled, wrongPackage),
                accounts(archived, account(2, "在用", AccountType.OTHER)));
        assertEquals(AccountSourceResolver.Outcome.NO_RULE, result.outcome);
        AccountSourceRule archivedRule = rule(3, WX, "", "", 1);
        AccountSourceResolver.Resolution noActive = AccountSourceResolver.resolve(
                WX, "", "", Collections.singletonList(archivedRule), accounts(archived));
        assertEquals(AccountSourceResolver.Outcome.NO_RULE, noActive.outcome);
    }

    private static Account account(long id, String name, AccountType type) {
        Account account = new Account();
        account.id = id;
        account.name = name;
        account.type = type;
        return account;
    }

    private static AccountSourceRule rule(long id, String pkg, String channel,
                                          String keyword, long accountId) {
        AccountSourceRule rule = new AccountSourceRule();
        rule.id = id;
        rule.packageName = pkg;
        rule.channelId = channel;
        rule.keyword = keyword;
        rule.accountId = accountId;
        rule.enabled = true;
        return rule;
    }

    private static List<Account> accounts(Account... values) {
        return new ArrayList<>(Arrays.asList(values));
    }
}
