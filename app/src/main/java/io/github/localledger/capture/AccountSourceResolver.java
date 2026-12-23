package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.PendingReason;

/**
 * 纯本地、确定性的来源匹配：先限定来源 App，再比较渠道/关键词特异性。
 * 同优先级命中多个不同账户时不猜测，保留为歧义待确认。
 */
public final class AccountSourceResolver {
    public enum Outcome { MATCHED, AMBIGUOUS, UNMAPPED, NO_RULE }

    public static final class Resolution {
        public final Outcome outcome;
        public final Long accountId;
        public final long ruleId;
        public final PendingReason pendingReason;
        public final List<Long> candidateAccountIds;

        private Resolution(Outcome outcome, Long accountId, long ruleId,
                           PendingReason reason, List<Long> candidates) {
            this.outcome = outcome;
            this.accountId = accountId;
            this.ruleId = ruleId;
            this.pendingReason = reason;
            this.candidateAccountIds = candidates;
        }

        public boolean matched() {
            return outcome == Outcome.MATCHED;
        }
    }

    private AccountSourceResolver() {
    }

    public static Resolution resolve(String packageName, String channelId, String text,
                                     List<AccountSourceRule> rules, List<Account> accounts) {
        String pkg = packageName == null ? "" : packageName;
        String channel = channelId == null ? "" : channelId.trim();
        String haystack = text == null ? "" : text.toLowerCase(Locale.ROOT);
        Set<Long> activeAccounts = new HashSet<>();
        Set<Long> bankAccounts = new HashSet<>();
        if (accounts != null) {
            for (Account account : accounts) {
                if (account == null || account.archived) continue;
                activeAccounts.add(account.id);
                if (account.type == AccountType.BANK) bankAccounts.add(account.id);
            }
        }

        boolean anyForPackage = false;
        int bestSpecificity = -1;
        List<AccountSourceRule> bestRules = new ArrayList<>();
        if (rules != null) {
            for (AccountSourceRule rule : rules) {
                if (rule == null || !rule.enabled || !pkg.equals(rule.packageName)) continue;
                if (!activeAccounts.contains(rule.accountId)) continue;
                anyForPackage = true;
                boolean bank = bankAccounts.contains(rule.accountId);
                String wantedChannel = bank ? "" : safe(rule.channelId).trim();
                String wantedKeyword = bank ? "" : safe(rule.keyword).trim().toLowerCase(Locale.ROOT);
                if (!wantedChannel.isEmpty() && !wantedChannel.equals(channel)) continue;
                if (!wantedKeyword.isEmpty() && !haystack.contains(wantedKeyword)) continue;
                int specificity = (wantedChannel.isEmpty() ? 0 : 1)
                        + (wantedKeyword.isEmpty() ? 0 : 2);
                if (specificity > bestSpecificity) {
                    bestSpecificity = specificity;
                    bestRules.clear();
                }
                if (specificity == bestSpecificity) bestRules.add(rule);
            }
        }
        if (!anyForPackage) {
            return new Resolution(Outcome.NO_RULE, null, 0L, null, empty());
        }
        if (bestRules.isEmpty()) {
            return new Resolution(Outcome.UNMAPPED, null, 0L,
                    PendingReason.SOURCE_ACCOUNT_UNMAPPED, empty());
        }
        Set<Long> accountIds = new HashSet<>();
        for (AccountSourceRule rule : bestRules) accountIds.add(rule.accountId);
        if (accountIds.size() > 1) {
            return new Resolution(Outcome.AMBIGUOUS, null, 0L,
                    PendingReason.SOURCE_ACCOUNT_AMBIGUOUS, new ArrayList<>(accountIds));
        }
        long accountId = accountIds.iterator().next();
        long chosenRule = 0L;
        for (AccountSourceRule rule : bestRules) {
            if (rule.accountId == accountId && (chosenRule == 0L || rule.id < chosenRule)) {
                chosenRule = rule.id;
            }
        }
        return new Resolution(Outcome.MATCHED, accountId, chosenRule, null,
                java.util.Collections.singletonList(accountId));
    }

    private static List<Long> empty() {
        return java.util.Collections.emptyList();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
