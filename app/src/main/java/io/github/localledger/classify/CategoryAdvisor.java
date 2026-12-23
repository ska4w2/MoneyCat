package io.github.localledger.classify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Categories;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Sanitizer;

/** 纯本地分类建议：用户预设优先，其后学习、历史、内置与时段金额。 */
public final class CategoryAdvisor {
    public static final class Advice {
        public final String category;
        public final String reason;
        public final double confidence;
        public final boolean fromUserRule;

        Advice(String category, String reason, double confidence, boolean fromUserRule) {
            this.category = category;
            this.reason = reason;
            this.confidence = confidence;
            this.fromUserRule = fromUserRule;
        }
    }

    private static final class Pair {
        final String type;
        final String merchant;

        Pair(String type, String merchant) {
            this.type = type;
            this.merchant = merchant;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Pair)) return false;
            Pair pair = (Pair) other;
            return type.equals(pair.type) && merchant.equals(pair.merchant);
        }

        @Override
        public int hashCode() {
            return 31 * type.hashCode() + merchant.hashCode();
        }
    }

    private static final class Weight {
        String category;
        int count;
        long latest;
    }

    private final List<Transaction> history;
    private final Map<String, CategoryRule> userMerchant = new HashMap<>();
    private final Map<String, CategoryRule> learnedMerchant = new HashMap<>();
    private final List<CategoryRule> userKeywords = new ArrayList<>();
    private final Map<Pair, Map<String, Weight>> merchantHistory = new HashMap<>();
    private CategoryRule learnedGlobal;

    public CategoryAdvisor(List<CategoryRule> rules, List<Transaction> history) {
        this.history = history == null ? Collections.emptyList() : history;
        if (rules != null) {
            for (CategoryRule rule : rules) {
                if (rule == null || !rule.enabled) continue;
                if (Categories.NONE.equals(Categories.safe(rule.category))) continue;
                if (rule.isKeyword()) {
                    if (rule.isUser()) userKeywords.add(rule);
                    continue;
                }
                String merchant = Sanitizer.normalizeMerchant(rule.merchantNorm);
                if (rule.isUser()) {
                    userMerchant.put(merchant, rule);
                } else {
                    if (merchant.isEmpty()) {
                        if (learnedGlobal == null || rule.hitCount > learnedGlobal.hitCount) {
                            learnedGlobal = rule;
                        }
                    } else {
                        CategoryRule current = learnedMerchant.get(merchant);
                        if (current == null || rule.hitCount > current.hitCount) {
                            learnedMerchant.put(merchant, rule);
                        }
                    }
                }
            }
        }
        Collections.sort(userKeywords, new Comparator<CategoryRule>() {
            @Override
            public int compare(CategoryRule left, CategoryRule right) {
                int byLength = Integer.compare(right.keyword.length(), left.keyword.length());
                return byLength != 0 ? byLength : Long.compare(right.updatedAt, left.updatedAt);
            }
        });
        buildMerchantHistory();
    }

    /** 可复用的历史与规则索引，供批量整理现有账单。 */
    public static CategoryAdvisor from(List<CategoryRule> rules, List<Transaction> history) {
        return new CategoryAdvisor(rules, history);
    }

    public Advice advise(Transaction target) {
        if (target == null) return null;
        String merchant = Sanitizer.normalizeMerchant(target.merchant);
        if (!merchant.isEmpty()) {
            CategoryRule exact = userMerchant.get(merchant);
            if (exact != null) {
                return new Advice(Categories.safe(exact.category), "预设商户规则", 0.98d, true);
            }
            for (CategoryRule keyword : userKeywords) {
                if (merchant.contains(keyword.keyword)) {
                    return new Advice(Categories.safe(keyword.category),
                            "预设关键词：“" + keyword.keyword + "”", 0.95d, true);
                }
            }
            CategoryRule learned = learnedMerchant.get(merchant);
            if (learned != null) {
                return new Advice(Categories.safe(learned.category), "已学习的商户习惯", 0.84d, false);
            }
            Advice byMerchant = byMerchantHistory(target, merchant);
            if (byMerchant != null) return byMerchant;
            String builtIn = MerchantCategoryMapper.map(target.merchant);
            if (builtIn != null) {
                return new Advice(builtIn, "内置商户关键词", 0.62d, false);
            }
        } else if (learnedGlobal != null) {
            return new Advice(Categories.safe(learnedGlobal.category), "无商户记录学习习惯",
                    0.72d, false);
        }

        CategoryGuesser.Guess guess = CategoryGuesser.guess(target, history, null);
        if (guess != null && !Categories.NONE.equals(Categories.safe(guess.category))) {
            return new Advice(guess.category, guess.reason, guess.confidence, false);
        }
        return null;
    }

    private Advice byMerchantHistory(Transaction target, String merchant) {
        Map<String, Weight> weights = merchantHistory.get(
                new Pair(target.type == null ? "" : target.type.wireName, merchant));
        if (weights == null || weights.isEmpty()) return null;
        Weight best = null;
        for (Weight weight : weights.values()) {
            if (best == null || weight.count > best.count
                    || (weight.count == best.count && weight.latest > best.latest)) {
                best = weight;
            }
        }
        if (best == null) return null;
        return new Advice(best.category, "同商户历史分类", Math.min(0.82d,
                0.68d + Math.max(0, best.count - 1) * 0.02d), false);
    }

    private void buildMerchantHistory() {
        for (Transaction item : history) {
            if (item == null || item.status != TransactionStatus.CONFIRMED) continue;
            String category = Categories.safe(item.category);
            if (Categories.NONE.equals(category)) continue;
            String merchant = Sanitizer.normalizeMerchant(item.merchant);
            if (merchant.isEmpty() || item.type == null) continue;
            Pair key = new Pair(item.type.wireName, merchant);
            Map<String, Weight> weights = merchantHistory.get(key);
            if (weights == null) {
                weights = new HashMap<>();
                merchantHistory.put(key, weights);
            }
            Weight weight = weights.get(category);
            if (weight == null) {
                weight = new Weight();
                weight.category = category;
                weights.put(category, weight);
            }
            weight.count++;
            weight.latest = Math.max(weight.latest, item.eventTime);
        }
    }

    /** 仅用于预设规则：返回 user 规则命中的分类，否则 null。 */
    public String presetCategory(Transaction target) {
        if (target == null) return null;
        String merchant = Sanitizer.normalizeMerchant(target.merchant);
        if (merchant.isEmpty()) return null;
        CategoryRule exact = userMerchant.get(merchant);
        if (exact != null) return Categories.safe(exact.category);
        for (CategoryRule keyword : userKeywords) {
            if (merchant.contains(keyword.keyword)) return Categories.safe(keyword.category);
        }
        return null;
    }
}
