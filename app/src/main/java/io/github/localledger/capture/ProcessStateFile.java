package io.github.localledger.capture;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 采集服务与主界面跨进程共享的小型状态文件。
 * 每个键值对都受文件锁保护，写入使用临时文件加原子替换；不承载交易正文。
 */
final class ProcessStateFile {
    private static final ConcurrentHashMap<String, Object> LOCKS = new ConcurrentHashMap<>();

    interface Update {
        void apply(Properties properties);
    }

    private final File file;
    private final File lockFile;
    private final Object processLock;
    private volatile Properties cache;
    private volatile long cacheModified;
    private volatile long cacheLength;

    ProcessStateFile(Context context, String name) {
        this(new File(context.getApplicationContext().getFilesDir(), "capture_state"), name);
    }

    ProcessStateFile(File directory, String name) {
        if (!directory.exists()) directory.mkdirs();
        file = new File(directory, name + ".properties");
        lockFile = new File(directory, name + ".lock");
        processLock = LOCKS.computeIfAbsent(file.getAbsolutePath(), key -> new Object());
    }

    void initialize(Properties seed) {
        locked(() -> {
            if (!file.exists()) {
                writeAtomic(seed);
            }
            return Boolean.TRUE;
        });
    }

    String getString(String key, String fallback) {
        String value = loadCached().getProperty(key);
        return value == null ? fallback : value;
    }

    long getLong(String key, long fallback) {
        String value = getString(key, null);
        if (value == null) return fallback;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    boolean getBoolean(String key, boolean fallback) {
        String value = getString(key, null);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    void update(Update update) {
        locked(() -> {
            Properties properties = readFresh();
            update.apply(properties);
            writeAtomic(properties);
            return Boolean.TRUE;
        });
    }

    private Properties loadCached() {
        long modified = file.lastModified();
        long length = file.length();
        Properties loaded = cache;
        if (loaded != null && modified == cacheModified && length == cacheLength) {
            return loaded;
        }
        synchronized (processLock) {
            modified = file.lastModified();
            length = file.length();
            loaded = cache;
            if (loaded != null && modified == cacheModified && length == cacheLength) {
                return loaded;
            }
            Properties fresh = readFresh();
            cache = fresh;
            cacheModified = modified;
            cacheLength = length;
            return fresh;
        }
    }

    private Properties readFresh() {
        Properties properties = new Properties();
        if (!file.exists()) return properties;
        try (InputStreamReader reader = new InputStreamReader(
                Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException ignored) {
            // 读取失败时以空状态继续，诊断不能影响采集主流程。
        }
        return properties;
    }

    private boolean writeAtomic(Properties properties) {
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try {
            FileOutputStream output = new FileOutputStream(temporary);
            OutputStreamWriter writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
            try {
                properties.store(writer, null);
                writer.flush();
                output.getFD().sync();
            } finally {
                writer.close();
            }
            try {
                Files.move(temporary.toPath(), file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            cache = properties;
            cacheModified = file.lastModified();
            cacheLength = file.length();
            return true;
        } catch (IOException | RuntimeException ignored) {
            if (temporary.exists()) temporary.delete();
            return false;
        }
    }

    private <T> T locked(LockedWork<T> work) {
        synchronized (processLock) {
            File parent = lockFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (RandomAccessFile access = new RandomAccessFile(lockFile, "rw");
                 FileChannel channel = access.getChannel();
                 FileLock ignored = channel.lock()) {
                return work.run();
            } catch (IOException | RuntimeException ignored) {
                return null;
            }
        }
    }

    private interface LockedWork<T> {
        T run();
    }
}
