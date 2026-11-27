package com.xiaohao.wtm.vp.utils;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 统一封装 Logcat、调用位置和应用文件日志 */
public final class Log {
    private static final String LOG_CLASS_NAME = Log.class.getName();
    private static final Object REMOTE_LOG_LOCK = new Object();
    private static volatile File remoteLogFile;

    private Log() {
        throw new UnsupportedOperationException("工具类不可实例化");
    }

    /** 设置 Shizuku UserService 进程使用的共享日志文件 */
    public static void setRemoteLogFile(String path) {
        remoteLogFile = path == null || path.trim().isEmpty() ? null : new File(path);
    }

    /** 获取 Shizuku UserService 正在使用的共享日志文件 */
    public static File getRemoteLogFile() {
        return remoteLogFile;
    }

    public static int v(String tag, String message) {
        return write(android.util.Log.VERBOSE, "VERBOSE", tag, message, null);
    }

    public static int v(String tag, String message, Throwable throwable) {
        return write(android.util.Log.VERBOSE, "VERBOSE", tag, message, throwable);
    }

    public static int d(String tag, String message) {
        return write(android.util.Log.DEBUG, "DEBUG", tag, message, null);
    }

    public static int d(String tag, String message, Throwable throwable) {
        return write(android.util.Log.DEBUG, "DEBUG", tag, message, throwable);
    }

    public static int i(String tag, String message) {
        return write(android.util.Log.INFO, "INFO", tag, message, null);
    }

    public static int i(String tag, String message, Throwable throwable) {
        return write(android.util.Log.INFO, "INFO", tag, message, throwable);
    }

    public static int w(String tag, String message) {
        return write(android.util.Log.WARN, "WARN", tag, message, null);
    }

    public static int w(String tag, String message, Throwable throwable) {
        return write(android.util.Log.WARN, "WARN", tag, message, throwable);
    }

    public static int e(String tag, String message) {
        return write(android.util.Log.ERROR, "ERROR", tag, message, null);
    }

    public static int e(String tag, String message, Throwable throwable) {
        return write(android.util.Log.ERROR, "ERROR", tag, message, throwable);
    }

    private static int write(int priority, String level, String tag, String message, Throwable throwable) {
        String safeTag = tag == null ? "WTM_VP" : tag;
        String safeMessage = appendCallerInfo(message == null ? "" : message);
        String logMessage = throwable == null
                ? safeMessage
                : safeMessage + "\n" + android.util.Log.getStackTraceString(throwable);
        int result = android.util.Log.println(priority, safeTag, logMessage);
        try {
            LogManager.getInstance().append(level, safeTag, safeMessage, throwable);
        } catch (IllegalStateException ignored) {
            appendRemoteLog(level, safeTag, safeMessage, throwable);
        }
        return result;
    }

    private static String appendCallerInfo(String message) {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (StackTraceElement element : stack) {
            String className = element.getClassName();
            if (LOG_CLASS_NAME.equals(className) || className.equals(Thread.class.getName())
                    || className.startsWith("dalvik.")) {
                continue;
            }
            String fileName = element.getFileName();
            if (fileName != null) {
                return message + " (" + fileName + ":" + element.getLineNumber() + ")";
            }
            return message + " (" + className + "." + element.getMethodName() + ")";
        }
        return message;
    }

    private static void appendRemoteLog(String level, String tag, String message, Throwable throwable) {
        File file = remoteLogFile;
        if (file == null) {
            return;
        }
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                .format(new Date());
        StringBuilder builder = new StringBuilder()
                .append('[').append(time).append("] ")
                .append('[').append(level).append("] ")
                .append('[').append(tag).append("] ")
                .append(message == null ? "" : message);
        if (throwable != null) {
            builder.append('\n').append(android.util.Log.getStackTraceString(throwable));
        }
        builder.append('\n');
        synchronized (REMOTE_LOG_LOCK) {
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    return;
                }
                try (FileOutputStream output = new FileOutputStream(file, true)) {
                    output.write(builder.toString().getBytes(StandardCharsets.UTF_8));
                    output.flush();
                }
            } catch (Exception e) {
                android.util.Log.e("WTM_VP", "写入远程日志文件失败", e);
            }
        }
    }
}
