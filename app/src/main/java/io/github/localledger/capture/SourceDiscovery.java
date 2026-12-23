package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.config.AppConfig;

/**
 * 一次性的“通知来源”发现窗口。普通应用无法枚举别家 App 的通知渠道，
 * 所以只能在用户主动开始的短时间内观察实际到达的通知；不申请任何新权限。
 */
public final class SourceDiscovery {
    private static final Object LOCK = new Object();
    private static final Map<String, MutableCandidate> CANDIDATES = new LinkedHashMap<>();
    private static boolean active;
    private static long expiresAt;

    private SourceDiscovery() {}

    public static void start(long now) {
        synchronized (LOCK) {
            CANDIDATES.clear();
            active = true;
            expiresAt = now + AppConfig.SOURCE_DISCOVERY_WINDOW_MS;
        }
    }

    public static void stop() {
        synchronized (LOCK) {
            active = false;
            expiresAt = 0L;
        }
    }

    public static boolean isActive(long now) {
        synchronized (LOCK) {
            if (active && now >= expiresAt) active = false;
            return active;
        }
    }

    public static void observe(String packageName, String appLabel, String channelId,
                               String channelName, long now) {
        if (packageName == null || packageName.trim().isEmpty()) return;
        synchronized (LOCK) {
            if (!active) return;
            if (now >= expiresAt) {
                active = false;
                return;
            }
            String pkg = packageName.trim();
            MutableCandidate candidate = CANDIDATES.get(pkg);
            if (candidate == null) {
                candidate = new MutableCandidate();
                candidate.packageName = pkg;
                candidate.appLabel = appLabel == null || appLabel.trim().isEmpty()
                        ? pkg : appLabel.trim();
                CANDIDATES.put(pkg, candidate);
            }
            if (appLabel != null && !appLabel.trim().isEmpty()
                    && (candidate.appLabel.equals(pkg) || candidate.appLabel.isEmpty())) {
                candidate.appLabel = appLabel.trim();
            }
            candidate.count++;
            String id = channelId == null ? "" : channelId;
            String name = channelName == null || channelName.trim().isEmpty()
                    ? "未命名通知渠道" : channelName.trim();
            MutableChannel channel = candidate.channels.get(id);
            if (channel == null) {
                channel = new MutableChannel();
                channel.id = id;
                channel.name = name;
                candidate.channels.put(id, channel);
            } else if (!name.equals("未命名通知渠道")) {
                channel.name = name;
            }
            candidate.lastSeenAt = now;
        }
    }

    /** 返回线程安全的只读快照，供设置页轮询。窗口过期后仍保留最近一次结果。 */
    public static List<Candidate> snapshot() {
        synchronized (LOCK) {
            if (active && System.currentTimeMillis() >= expiresAt) active = false;
            List<Candidate> result = new ArrayList<>();
            for (MutableCandidate source : CANDIDATES.values()) {
                Candidate candidate = new Candidate();
                candidate.packageName = source.packageName;
                candidate.appLabel = source.appLabel;
                candidate.count = source.count;
                candidate.lastSeenAt = source.lastSeenAt;
                for (MutableChannel channel : source.channels.values()) {
                    candidate.channels.add(new Channel(channel.id, channel.name));
                }
                result.add(candidate);
            }
            return result;
        }
    }

    public static final class Candidate {
        public String packageName = "";
        public String appLabel = "";
        public int count;
        public long lastSeenAt;
        public final List<Channel> channels = new ArrayList<>();
        public String displayName() {
            return appLabel == null || appLabel.isEmpty() || appLabel.equals(packageName)
                    ? packageName : appLabel + "（" + packageName + "）";
        }
    }

    public static final class Channel {
        public final String id;
        public final String name;
        public Channel(String id, String name) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
        }
    }

    private static final class MutableCandidate {
        String packageName = "";
        String appLabel = "";
        int count;
        long lastSeenAt;
        final Map<String, MutableChannel> channels = new LinkedHashMap<>();
    }

    private static final class MutableChannel {
        String id = "";
        String name = "";
    }
}
