package com.xiaohao.wtm.vp.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 负责将应用日志异步保存到应用专属目录 */
public final class LogManager {
    private static final int MAX_MEMORY_CACHE = 20000;
    private static volatile LogManager instance;

    /** 单条应用日志数据，供页面实时显示和复制使用 */
    public static final class LogEntry {
        public final long timestamp;
        public final String level;
        public final String tag;
        public final String message;
        public final String throwable;

        private LogEntry(String level, String tag, String message, Throwable throwable) {
            this(level, tag, message,
                    throwable == null ? null : android.util.Log.getStackTraceString(throwable));
        }

        private LogEntry(String level, String tag, String message, String stackTrace) {
            this.timestamp = System.currentTimeMillis();
            this.level = level;
            this.tag = tag == null ? "WTM_VP" : tag;
            this.message = message == null ? "" : message;
            this.throwable = stackTrace;
        }

        public String getFormattedMessage() {
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                    .format(new Date(timestamp));
            StringBuilder builder = new StringBuilder()
                    .append('[').append(time).append("] ")
                    .append('[').append(level).append("] ")
                    .append('[').append(tag).append("] ")
                    .append(message);
            if (throwable != null && !throwable.isEmpty()) {
                builder.append('\n').append(throwable);
            }
            return builder.toString();
        }
    }

    public interface LogListener {
        void onLogAdded(LogEntry entry);
        void onLogsCleared();
    }

    private final File logDirectory;
    private final File logFile;
    private final File logLockFile;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<LogEntry> memoryCache = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<LogListener> listeners = new CopyOnWriteArrayList<>();
    private final Object fileLock = new Object();

    private LogManager(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            base = context.getFilesDir();
        }
        File directory = new File(base, "logs");
        if (!directory.exists() && !directory.mkdirs()) {
            directory = new File(context.getFilesDir(), "logs");
            if (!directory.exists()) {
                directory.mkdirs();
            }
        }
        logDirectory = directory;
        logFile = new File(logDirectory, "WTM_VP.log");
        logLockFile = new File(logDirectory, "WTM_VP.log.lock");
    }

    public static LogManager getInstance(Context context) {
        if (instance == null) {
            synchronized (LogManager.class) {
                if (instance == null) {
                    instance = new LogManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public static LogManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("LogManager 尚未初始化");
        }
        return instance;
    }

    public void append(String level, String tag, String message, Throwable throwable) {
        appendEntry(new LogEntry(level, tag, message, throwable));
    }

    /** 接收 Shizuku UserService 通过 Binder 回传的日志，由当前应用进程统一保存 */
    public void appendRemote(String level, String tag, String message, String stackTrace) {
        appendEntry(new LogEntry(level, tag, message, stackTrace));
    }

    private void appendEntry(LogEntry entry) {
        memoryCache.add(entry);
        while (memoryCache.size() > MAX_MEMORY_CACHE) {
            memoryCache.remove(0);
        }

        final byte[] output = (entry.getFormattedMessage() + '\n').getBytes(StandardCharsets.UTF_8);
        executor.execute(() -> {
            synchronized (fileLock) {
                try (RandomAccessFile lockHandle = new RandomAccessFile(logLockFile, "rw");
                     FileChannel channel = lockHandle.getChannel();
                     FileLock ignored = channel.lock();
                     FileOutputStream stream = new FileOutputStream(logFile, true)) {
                    stream.write(output);
                    stream.flush();
                } catch (IOException e) {
                    android.util.Log.e("WTM_VP", "写入日志文件失败", e);
                }
            }
        });
        mainHandler.post(() -> {
            for (LogListener listener : listeners) {
                try {
                    listener.onLogAdded(entry);
                } catch (RuntimeException error) {
                    android.util.Log.e("WTM_VP", "日志监听器执行失败", error);
                }
            }
        });
    }

    /** 在应用进程中保存 Shizuku UserService 崩溃报告，不让特权进程直接创建应用日志目录 */
    public void writeRemoteCrashReport(String report) {
        if (report == null || report.isEmpty()) {
            return;
        }
        synchronized (fileLock) {
            writeCrashReportFile(new File(logDirectory, "Crash.log"), report, true);
            writeCrashReportFile(new File(logDirectory, "crash_report_current.txt"), report, false);
        }
    }

    private void writeCrashReportFile(File file, String report, boolean append) {
        try (FileOutputStream output = new FileOutputStream(file, append)) {
            output.write((report + '\n').getBytes(StandardCharsets.UTF_8));
            output.flush();
            output.getFD().sync();
        } catch (IOException e) {
            android.util.Log.e("WTM_VP", "写入 Shizuku UserService 崩溃报告失败", e);
        }
    }

    /** 注册实时日志监听器，页面退出时应移除监听 */
    public void addListener(LogListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(LogListener listener) {
        listeners.remove(listener);
    }

    public List<String> getAppLogsFromMemory() {
        List<String> result = new ArrayList<>(memoryCache.size());
        for (LogEntry entry : memoryCache) {
            result.add(entry.getFormattedMessage());
        }
        return result;
    }

    public int getAppLogCount() {
        return memoryCache.size();
    }

    public File getLogFile() {
        return logFile;
    }

    public File getLogDirectory() {
        return logDirectory;
    }

    /** 等待此前排队的应用日志写入完成，供导出前调用 */
    public void flushSync() {
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        try {
            executor.execute(latch::countDown);
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            android.util.Log.w("WTM_VP", "等待应用日志写入完成失败", e);
        }
    }

    public void clear() {
        memoryCache.clear();
        mainHandler.post(() -> {
            for (LogListener listener : listeners) {
                try {
                    listener.onLogsCleared();
                } catch (RuntimeException error) {
                    android.util.Log.e("WTM_VP", "日志清理监听器执行失败", error);
                }
            }
        });
        executor.execute(() -> {
            synchronized (fileLock) {
                try (RandomAccessFile lockHandle = new RandomAccessFile(logLockFile, "rw");
                     FileChannel channel = lockHandle.getChannel();
                     FileLock ignored = channel.lock()) {
                    if (logFile.exists() && !logFile.delete()) {
                        android.util.Log.w("WTM_VP", "清理日志文件失败");
                    }
                } catch (IOException e) {
                    android.util.Log.e("WTM_VP", "清理日志文件失败", e);
                }
            }
        });
    }
}
