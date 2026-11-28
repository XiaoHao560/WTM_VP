package com.xiaohao.wtm.vp.utils;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;

import com.xiaohao.wtm.vp.ui.CrashActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 捕获应用未处理异常，保存完整报告并在独立进程中展示崩溃信息 */
public final class CrashHandler implements Thread.UncaughtExceptionHandler,
        Application.ActivityLifecycleCallbacks {
    private static final String TAG = "CrashHandler";
    private static final String DIAGNOSTIC_PREFS = "wtm_vp_crash_diagnostics";
    private static final String KEY_LAST_HANDLED_PID = "last_handled_pid";
    private static final String KEY_LAST_HANDLED_AT = "last_handled_at";
    private static final String KEY_LAST_EXIT_TIMESTAMP = "last_exit_timestamp";
    private static final CrashHandler INSTANCE = new CrashHandler();

    private final AtomicBoolean handlingCrash = new AtomicBoolean(false);
    private volatile Context context;
    private volatile String currentActivity = "Unknown";
    private final StringBuilder activityHistory = new StringBuilder();

    private CrashHandler() {
    }

    public static CrashHandler getInstance() {
        return INSTANCE;
    }

    public synchronized void init(Application application) {
        if (context != null) {
            return;
        }
        context = application.getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler(this);
        application.registerActivityLifecycleCallbacks(this);
        Log.i(TAG, "崩溃捕获已初始化");
    }

    /** 在应用主进程重新启动时读取系统保留的上次退出信息，补足 Java 异常处理器无法捕获的进程终止 */
    public void capturePreviousProcessExit(Application application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.i(TAG, "当前 Android 版本不支持读取历史进程退出信息");
            return;
        }
        Thread thread = new Thread(() -> capturePreviousProcessExitInternal(application),
                "WTM-VP-ExitDiagnostics");
        thread.setDaemon(true);
        thread.start();
    }

    private void capturePreviousProcessExitInternal(Application application) {
        try {
            ActivityManager activityManager = application.getSystemService(ActivityManager.class);
            if (activityManager == null) {
                Log.w(TAG, "无法读取系统历史进程退出信息：ActivityManager 不可用");
                return;
            }
            List<ApplicationExitInfo> exitInfos = activityManager.getHistoricalProcessExitReasons(
                    application.getPackageName(), 0, 10);
            ApplicationExitInfo latest = null;
            if (exitInfos != null) {
                for (ApplicationExitInfo info : exitInfos) {
                    String processName = info == null ? null : info.getProcessName();
                    boolean appProcess = application.getPackageName().equals(processName)
                            || (application.getPackageName() + ":monitor").equals(processName);
                    if (info != null && appProcess
                            && (latest == null || info.getTimestamp() > latest.getTimestamp())) {
                        latest = info;
                    }
                }
            }
            if (latest == null) {
                Log.d(TAG, "系统没有提供主进程的历史退出记录");
                return;
            }

            android.content.SharedPreferences preferences = application.getSharedPreferences(
                    DIAGNOSTIC_PREFS, Context.MODE_PRIVATE);
            long previousTimestamp = preferences.getLong(KEY_LAST_EXIT_TIMESTAMP, 0L);
            if (latest.getTimestamp() <= previousTimestamp) {
                return;
            }
            preferences.edit().putLong(KEY_LAST_EXIT_TIMESTAMP, latest.getTimestamp()).commit();

            String reason = getExitReasonName(latest.getReason());
            Log.i(TAG, "检测到上次应用进程退出记录：原因=" + reason
                    + "，PID=" + latest.getPid() + "，退出时间=" + formatTime(new Date(latest.getTimestamp()))
                    + "，状态码=" + latest.getStatus());
            if (!isAbnormalExit(latest.getReason())) {
                return;
            }

            int handledPid = preferences.getInt(KEY_LAST_HANDLED_PID, -1);
            long handledAt = preferences.getLong(KEY_LAST_HANDLED_AT, 0L);
            long reportTimeDifference = latest.getTimestamp() - handledAt;
            if (handledPid == latest.getPid() && reportTimeDifference >= 0L
                    && reportTimeDifference <= 60_000L) {
                Log.i(TAG, "该进程退出已由 Java 崩溃处理器生成报告，不重复写入");
                return;
            }

            String report = buildProcessExitReport(latest, reason);
            File directory = getLogDirectory(application);
            writeFile(new File(directory, "Crash.log"), report, true);
            writeFile(new File(directory, "crash_report_current.txt"), report, false);
            Log.e(TAG, "系统检测到上次应用进程异常退出，诊断信息已保存：" + reason);
        } catch (Throwable error) {
            Log.e(TAG, "读取系统历史进程退出信息失败", error);
        }
    }

    private boolean isAbnormalExit(int reason) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        return reason == ApplicationExitInfo.REASON_CRASH
                || reason == ApplicationExitInfo.REASON_CRASH_NATIVE
                || reason == ApplicationExitInfo.REASON_ANR
                || reason == ApplicationExitInfo.REASON_LOW_MEMORY
                || reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE
                || reason == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                || reason == ApplicationExitInfo.REASON_SIGNALED
                || reason == ApplicationExitInfo.REASON_DEPENDENCY_DIED;
    }

    private String getExitReasonName(int reason) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "Unknown";
        }
        switch (reason) {
            case ApplicationExitInfo.REASON_EXIT_SELF:
                return "应用主动退出";
            case ApplicationExitInfo.REASON_SIGNALED:
                return "进程收到系统信号终止";
            case ApplicationExitInfo.REASON_LOW_MEMORY:
                return "系统内存不足";
            case ApplicationExitInfo.REASON_CRASH:
                return "Java 崩溃";
            case ApplicationExitInfo.REASON_CRASH_NATIVE:
                return "Native 崩溃";
            case ApplicationExitInfo.REASON_ANR:
                return "应用无响应（ANR）";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                return "应用初始化失败";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE:
                return "权限变更导致进程退出";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:
                return "资源使用超限";
            case ApplicationExitInfo.REASON_USER_REQUESTED:
                return "用户请求退出";
            case ApplicationExitInfo.REASON_USER_STOPPED:
                return "用户停止应用";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED:
                return "依赖进程退出";
            case ApplicationExitInfo.REASON_FREEZER:
                return "进程冻结异常";
            case ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE:
                return "应用状态变更";
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED:
                return "应用更新";
            default:
                return "其他原因（" + reason + "）";
        }
    }

    private String buildProcessExitReport(ApplicationExitInfo info, String reason) {
        StringBuilder report = new StringBuilder();
        report.append("【系统检测到的上次应用进程异常退出】\n")
                .append("设备型号：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
                .append("Android 版本：").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("应用版本：").append(getVersionName()).append('\n')
                .append("退出时间：").append(formatTime(new Date(info.getTimestamp()))).append('\n')
                .append("进程名称：").append(info.getProcessName()).append('\n')
                .append("进程 ID：").append(info.getPid()).append('\n')
                .append("退出原因：").append(reason).append("（").append(info.getReason()).append("）\n")
                .append("系统状态码：").append(info.getStatus()).append('\n')
                .append("进程重要性：").append(info.getImportance()).append('\n')
                .append("峰值 PSS：").append(info.getPss()).append(" KB\n")
                .append("峰值 RSS：").append(info.getRss()).append(" KB\n")
                .append("系统描述：").append(info.getDescription() == null ? "无" : info.getDescription())
                .append("\n\n【系统提供的退出堆栈】\n");
        try (InputStream input = info.getTraceInputStream()) {
            if (input == null) {
                report.append("系统未提供退出堆栈\n");
            } else {
                byte[] buffer = new byte[8192];
                int count;
                int total = 0;
                while ((count = input.read(buffer)) != -1 && total < 2 * 1024 * 1024) {
                    int length = Math.min(count, 2 * 1024 * 1024 - total);
                    report.append(new String(buffer, 0, length, StandardCharsets.UTF_8));
                    total += length;
                }
                if (total == 0) {
                    report.append("系统退出堆栈为空\n");
                }
            }
        } catch (Exception error) {
            report.append("读取系统退出堆栈失败：").append(error).append('\n');
        }
        report.append("\n报告结束：").append(formatTime(new Date())).append('\n');
        return report.toString();
    }

    @Override
    public void uncaughtException(Thread thread, Throwable error) {
        if (!handlingCrash.compareAndSet(false, true)) {
            terminateProcess();
            return;
        }

        String report = buildCrashReport(thread, error);
        saveCrashReport(report);
        Log.e(TAG, "应用发生未捕获异常，崩溃报告已保存", error);
        if (isMainApplicationProcess()) {
            try {
                LogcatRecorder.getInstance().crashFlush();
            } catch (Throwable flushError) {
                Log.e(TAG, "刷新 Logcat 日志失败", flushError);
            }
        }
        try {
            // Logcat 刷新过程可能产生新的应用日志，因此最后再等待应用日志队列写入完成
            LogManager.getInstance().flushSync();
        } catch (Throwable flushError) {
            Log.e(TAG, "等待应用日志写入完成失败", flushError);
        }

        Context appContext = context;
        if (appContext != null && isMainApplicationProcess() && !isCrashScreenFailure(error)) {
            try {
                Intent intent = new Intent(appContext, CrashActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                intent.putExtra(CrashActivity.EXTRA_CRASH_TYPE, error.getClass().getSimpleName());
                intent.putExtra(CrashActivity.EXTRA_CRASH_MESSAGE,
                        error.getMessage() == null ? "无" : error.getMessage());
                StackTraceElement[] stack = error.getStackTrace();
                if (stack != null && stack.length > 0) {
                    intent.putExtra(CrashActivity.EXTRA_CRASH_LOCATION,
                            stack[0].getFileName() + ":" + stack[0].getLineNumber());
                }
                appContext.startActivity(intent);
                // 崩溃界面运行在独立进程，短暂等待系统完成 Activity 启动后再结束当前进程
                Thread.sleep(400L);
            } catch (Throwable launchError) {
                Log.e(TAG, "启动崩溃信息界面失败", launchError);
            }
        }
        terminateProcess();
    }

    private String buildCrashReport(Thread thread, Throwable error) {
        StringBuilder report = new StringBuilder();
        report.append("【基本信息】\n")
                .append("崩溃时间：").append(formatTime(new Date())).append('\n')
                .append("设备厂商：").append(Build.MANUFACTURER).append('\n')
                .append("设备型号：").append(Build.MODEL).append('\n')
                .append("Android 版本：").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("应用版本：").append(getVersionName()).append('\n')
                .append("进程 ID：").append(Process.myPid()).append('\n')
                .append("线程：").append(thread == null ? "Unknown" : thread.getName()).append("\n\n")
                .append("【页面信息】\n")
                .append("当前页面：").append(currentActivity).append('\n')
                .append("页面路径：").append(getActivityHistory()).append("\n\n")
                .append("【异常信息】\n")
                .append("异常类型：").append(error == null ? "Unknown" : error.getClass().getName()).append('\n')
                .append("异常描述：").append(error == null || error.getMessage() == null
                        ? "无" : error.getMessage()).append("\n\n")
                .append("【出错位置】\n");

        StackTraceElement[] stackTrace = error == null ? null : error.getStackTrace();
        if (stackTrace == null || stackTrace.length == 0) {
            report.append("无法获取异常堆栈信息\n\n");
        } else {
            StackTraceElement first = stackTrace[0];
            report.append("文件：").append(first.getFileName()).append('\n')
                    .append("类：").append(first.getClassName()).append('\n')
                    .append("方法：").append(first.getMethodName()).append('\n')
                    .append("行号：").append(first.getLineNumber()).append("\n\n")
                    .append("【应用代码调用链】\n");

            String packageName = context == null ? "" : context.getPackageName();
            int appCodeCount = 0;
            for (int i = 0; i < stackTrace.length && appCodeCount < 12; i++) {
                StackTraceElement element = stackTrace[i];
                String className = element.getClassName();
                if (packageName.isEmpty() || !className.startsWith(packageName)) {
                    continue;
                }
                appCodeCount++;
                report.append("  #").append(appCodeCount);
                if (i == 0) {
                    report.append("（异常位置）");
                }
                report.append(' ').append(element.getFileName())
                        .append(':').append(element.getLineNumber())
                        .append("  ").append(element.getMethodName()).append("()\n")
                        .append("     类名：").append(className).append('\n');
            }
            if (appCodeCount == 0) {
                report.append("未找到应用代码调用帧，异常可能发生在系统或第三方库内部\n");
            }
            report.append('\n');
        }

        report.append("【完整堆栈】\n");
        if (error != null) {
            StringWriter stackWriter = new StringWriter();
            error.printStackTrace(new PrintWriter(stackWriter));
            report.append(stackWriter);
        } else {
            report.append("未提供异常堆栈\n");
        }
        report.append("\n报告结束：").append(formatTime(new Date())).append('\n');
        return report.toString();
    }

    private void saveCrashReport(String report) {
        Context appContext = context;
        if (appContext == null) {
            return;
        }
        File directory = getLogDirectory(appContext);
        writeFile(new File(directory, "Crash.log"), report, true);
        writeFile(new File(directory, "crash_report_current.txt"), report, false);
        appContext.getSharedPreferences(DIAGNOSTIC_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_LAST_HANDLED_PID, Process.myPid())
                .putLong(KEY_LAST_HANDLED_AT, System.currentTimeMillis())
                .commit();
    }

    private File getLogDirectory(Context appContext) {
        File base = appContext.getExternalFilesDir(null);
        if (base == null) {
            base = appContext.getFilesDir();
        }
        File directory = new File(base, "logs");
        if (!directory.exists() && !directory.mkdirs()) {
            directory = new File(appContext.getFilesDir(), "logs");
            directory.mkdirs();
        }
        return directory;
    }

    private void writeFile(File file, String content, boolean append) {
        try (FileOutputStream output = new FileOutputStream(file, append)) {
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.flush();
            output.getFD().sync();
        } catch (Exception writeError) {
            Log.e(TAG, "保存崩溃报告失败：" + file.getAbsolutePath(), writeError);
        }
    }

    private String getVersionName() {
        Context appContext = context;
        if (appContext == null) {
            return "Unknown";
        }
        try {
            PackageInfo info = appContext.getPackageManager().getPackageInfo(appContext.getPackageName(), 0);
            return info.versionName + "(" + (Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode) + ")";
        } catch (Exception ignored) {
            return "Unknown";
        }
    }


    /** 仅主界面进程在崩溃后打开报告页面，后台监控进程只保存报告并退出 */
    private boolean isMainApplicationProcess() {
        Context appContext = context;
        if (appContext == null) {
            return false;
        }
        String processName;
        if (Build.VERSION.SDK_INT >= 28) {
            processName = Application.getProcessName();
        } else {
            try (java.io.FileInputStream input = new java.io.FileInputStream("/proc/self/cmdline")) {
                byte[] buffer = new byte[256];
                int length = input.read(buffer);
                processName = length > 0
                        ? new String(buffer, 0, length, StandardCharsets.UTF_8).replace("\u0000", "")
                        : "";
            } catch (Exception ignored) {
                processName = "";
            }
        }
        return appContext.getPackageName().equals(processName);
    }

    private boolean isCrashScreenFailure(Throwable error) {
        if ("CrashActivity".equals(currentActivity)) {
            return true;
        }
        if (error == null || error.getStackTrace() == null) {
            return false;
        }
        for (StackTraceElement element : error.getStackTrace()) {
            if (element.getClassName().equals(CrashActivity.class.getName())) {
                return true;
            }
        }
        return false;
    }

    private String getActivityHistory() {
        synchronized (activityHistory) {
            return activityHistory.length() == 0 ? currentActivity : activityHistory.toString();
        }
    }

    private String formatTime(Date date) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(date);
    }

    private void terminateProcess() {
        Process.killProcess(Process.myPid());
        System.exit(10);
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        currentActivity = activity.getClass().getSimpleName();
        synchronized (activityHistory) {
            activityHistory.append(" → ").append(currentActivity);
            if (activityHistory.length() > 300) {
                activityHistory.delete(0, activityHistory.length() - 200);
            }
        }
    }

    @Override
    public void onActivityResumed(Activity activity) {
        currentActivity = activity.getClass().getSimpleName();
    }

    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityPaused(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
