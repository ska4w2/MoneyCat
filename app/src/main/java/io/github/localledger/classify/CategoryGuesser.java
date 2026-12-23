package io.github.localledger.classify;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;

/**
 * 待确认记录的离线、低开销分类猜测。只读最近的历史记录和用户学习权重，
 * 不写库、不联网、不阻塞 UI；调用方在 IO 线程执行。
 */
public final class CategoryGuesser {

    public static final class Guess {
        public final String category;
        public final String reason;
        public final double confidence;

        Guess(String category, String reason, double confidence) {
            this.category = category;
            this.reason = reason;
            this.confidence = confidence;
        }
    }

    private CategoryGuesser() {
    }

    /**
     * @param target          待确认交易
     * @param history         最近 30 天交易（可包含 target，内部会跳过）
     * @param learnedCategory 该商户或全局已学习的分类，没有传 null
     */
    public static Guess guess(Transaction target, List<Transaction> history,
                              String learnedCategory) {
        if (target == null) return null;
        String learned = validCategory(learnedCategory);
        if (learned != null) {
            return new Guess(learned, "学习习惯", 0.82d);
        }

        Guess byHistory = guessByHistory(target, history);
        if (byHistory != null) return byHistory;

        int minute = minuteOfDay(target.eventTime);
        if ((minute >= 11 * 60 && minute < 13 * 60 + 30)
                || (minute >= 17 * 60 + 30 && minute < 20 * 60 + 30)) {
            return new Guess("餐饮", "时间段", 0.55d);
        }
        if (minute >= 7 * 60 && minute < 9 * 60) {
            return new Guess("交通", "时间段", 0.55d);
        }

        if (target.amountCents == null || target.amountCents <= 0) return null;
        if (target.amountCents < 2000L) {
            return new Guess("餐饮", "金额区间", 0.35d);
        }
        if (target.amountCents < 10000L) {
            return new Guess("购物", "金额区间", 0.35d);
        }
        return new Guess("其他", "金额区间", 0.30d);
    }

    private static Guess guessByHistory(Transaction target, List<Transaction> history) {
        if (history == null || history.isEmpty() || target.amountCents == null
                || target.amountCents <= 0) {
            return null;
        }
        int targetMinute = minuteOfDay(target.eventTime);
        long tolerance = Math.max(1L, target.amountCents / 10L);
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Long> latest = new HashMap<>();

        for (Transaction candidate : history) {
            if (candidate == null || (target.id > 0 && candidate.id == target.id)) continue;
            if (candidate.status != TransactionStatus.CONFIRMED) continue;
            if (candidate.type != target.type) continue;
            if (candidate.amountCents == null || candidate.amountCents <= 0) continue;
            if (Math.abs(candidate.amountCents - target.amountCents) > tolerance) continue;
            if (minuteDistance(targetMinute, minuteOfDay(candidate.eventTime)) > 60) continue;
            String category = validCategory(candidate.category);
            if (category == null) continue;
            counts.merge(category, 1, Integer::sum);
            latest.merge(category, candidate.eventTime, Math::max);
        }
        if (counts.isEmpty()) return null;

        String best = null;
        int bestCount = -1;
        long bestTime = Long.MIN_VALUE;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            int count = entry.getValue();
            long time = latest.getOrDefault(entry.getKey(), 0L);
            if (count > bestCount || (count == bestCount && time > bestTime)) {
                best = entry.getKey();
                bestCount = count;
                bestTime = time;
            }
        }
        if (best == null) return null;
        double confidence = Math.min(0.80d, 0.58d + bestCount * 0.05d);
        return new Guess(best, "历史习惯", confidence);
    }

    private static String validCategory(String value) {
        String safe = Categories.safe(value);
        return Categories.NONE.equals(safe) ? null : safe;
    }

    private static int minuteOfDay(long epochMillis) {
        LocalTime time = Instant.ofEpochMilli(epochMillis)
                .atZone(ZoneId.systemDefault()).toLocalTime();
        return time.getHour() * 60 + time.getMinute();
    }

    private static int minuteDistance(int first, int second) {
        int diff = Math.abs(first - second);
        return Math.min(diff, 24 * 60 - diff);
    }
}
