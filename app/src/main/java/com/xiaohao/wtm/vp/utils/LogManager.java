package com.xiaohao.wtm.vp.utils;

import android.content.Context;

import java.io.File;
import java.io.OutputStreamWriter;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 负责将应用日志异步保存到应用专属目录 */
public final class LogManager {
    private static volatile LogManager instance;
    private final File logFile;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Object fileLock = new Object();

    private LogManager(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            base = context.getFilesDir();
        }
        File directory = new File(base, "logs");
        if (!directory.exists() && !directory.mkdirs()) {
            directory = context.getFilesDir();
        }
        logFile = new File(directory, "WTM_VP.log");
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
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                .format(new Date());
        StringBuilder line = new StringBuilder()
                .append('[').append(time).append("] ")
                .append('[').append(level).append("] ")
                .append('[').append(tag == null ? "WTM_VP" : tag).append("] ")
                .append(message == null ? "" : message);
        if (throwable != null) {
            line.append('\n').append(android.util.Log.getStackTraceString(throwable));
        }
        line.append('\n');
        final String output = line.toString();
        executor.execute(() -> {
            synchronized (fileLock) {
                try (OutputStreamWriter writer = new OutputStreamWriter(
                        new FileOutputStream(logFile, true), StandardCharsets.UTF_8)) {
                    writer.write(output);
                    writer.flush();
                } catch (IOException e) {
                    android.util.Log.e("WTM_VP", "写入日志文件失败", e);
                }
            }
        });
    }

    public File getLogFile() {
        return logFile;
    }

    public void clear() {
        executor.execute(() -> {
            synchronized (fileLock) {
                if (logFile.exists() && !logFile.delete()) {
                    android.util.Log.w("WTM_VP", "清理日志文件失败");
                }
            }
        });
    }
}
