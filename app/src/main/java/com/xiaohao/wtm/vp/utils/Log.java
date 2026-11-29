package com.xiaohao.wtm.vp.utils;

import android.os.RemoteException;

import com.xiaohao.wtm.vp.shizuku.IUserServiceLogCallback;

import java.util.concurrent.CopyOnWriteArrayList;

/** 统一封装 Logcat、调用位置和应用文件日志 */
public final class Log {
    private static final String LOG_CLASS_NAME = Log.class.getName();
    private static final CopyOnWriteArrayList<IUserServiceLogCallback> remoteLogCallbacks =
            new CopyOnWriteArrayList<>();

    private Log() {
        throw new UnsupportedOperationException("工具类不可实例化");
    }

    /** 注册应用进程日志回调，允许主进程和后台监控进程共同接收特权日志 */
    public static void addRemoteLogCallback(IUserServiceLogCallback callback) {
        if (callback == null) {
            return;
        }
        for (IUserServiceLogCallback existing : remoteLogCallbacks) {
            if (existing.asBinder().equals(callback.asBinder())) {
                return;
            }
        }
        remoteLogCallbacks.add(callback);
    }

    /** 清理 Shizuku UserService 持有的应用进程日志回调 */
    public static void clearRemoteLogCallbacks() {
        remoteLogCallbacks.clear();
    }

    /** 将 Shizuku UserService 崩溃报告交给首个可用的应用进程保存 */
    public static void reportRemoteCrashReport(String report) {
        for (IUserServiceLogCallback callback : remoteLogCallbacks) {
            try {
                callback.onCrashReport(report);
                return;
            } catch (RemoteException e) {
                remoteLogCallbacks.remove(callback);
                android.util.Log.w("WTM_VP_UserService", "应用进程日志回调已断开，尝试其他进程", e);
            }
        }
        android.util.Log.e("WTM_VP_UserService", report == null ? "Shizuku UserService 崩溃" : report);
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
        String stackTrace = throwable == null ? null : android.util.Log.getStackTraceString(throwable);
        for (IUserServiceLogCallback callback : remoteLogCallbacks) {
            try {
                callback.onLog(level, tag, message, stackTrace);
                return;
            } catch (RemoteException e) {
                remoteLogCallbacks.remove(callback);
                android.util.Log.w("WTM_VP_UserService", "应用进程日志回调已断开，尝试其他进程", e);
            }
        }
    }
}
