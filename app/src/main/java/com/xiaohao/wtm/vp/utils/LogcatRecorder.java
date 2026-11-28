package com.xiaohao.wtm.vp.utils;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** 记录应用进程可读取的 Android Logcat，并在崩溃时强制同步落盘 */
public final class LogcatRecorder implements Application.ActivityLifecycleCallbacks {
    private static final String TAG = "LogcatRecorder";
    private static final long MAX_FILE_SIZE = 5L * 1024L * 1024L;
    private static final int BUFFER_LINES = 30;
    private static final long FLUSH_INTERVAL_MS = 5000L;

    private static final LogcatRecorder INSTANCE = new LogcatRecorder();

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object fileLock = new Object();
    private final StringBuilder lineBuffer = new StringBuilder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable periodicFlush = new Runnable() {
        @Override
        public void run() {
            flush();
            if (running.get()) {
                mainHandler.postDelayed(this, FLUSH_INTERVAL_MS);
            }
        }
    };

    private volatile Context context;
    private volatile boolean available;
    private volatile boolean crashing;
    private volatile java.lang.Process logcatProcess;
    private volatile Thread readerThread;
    private BufferedReader reader;
    private FileOutputStream outputStream;
    private BufferedWriter writer;
    private int bufferedLines;

    private LogcatRecorder() {
    }

    public static LogcatRecorder getInstance() {
        return INSTANCE;
    }

    /** 在应用进程初始化日志采集，权限不足时保留应用文件日志并继续运行 */
    public synchronized void init(Application application) {
        if (context != null) {
            return;
        }
        context = application.getApplicationContext();
        application.registerActivityLifecycleCallbacks(this);
        startRecording();
    }

    public boolean isAvailable() {
        return available;
    }

    /** 崩溃页面进程仍存活时再次打开页面，重新启动此前停止的 Logcat 采集 */
    public synchronized void resumeRecording() {
        if (context != null) {
            startRecording();
        }
    }

    public File getLogFile() {
        return new File(getLogDirectory(), "logcat.log");
    }

    public File getLogDirectory() {
        Context appContext = context;
        if (appContext == null) {
            throw new IllegalStateException("LogcatRecorder 尚未初始化");
        }
        File base = appContext.getExternalFilesDir(null);
        if (base == null) {
            base = appContext.getFilesDir();
        }
        File directory = new File(base, "logs");
        if (!directory.exists() && !directory.mkdirs()) {
            directory = new File(appContext.getFilesDir(), "logs");
            if (!directory.exists()) {
                directory.mkdirs();
            }
        }
        return directory;
    }

    private synchronized void startRecording() {
        Thread previousThread = readerThread;
        if (context == null || (previousThread != null && previousThread.isAlive())
                || !running.compareAndSet(false, true)) {
            return;
        }
        crashing = false;
        Thread thread = new Thread(this::readLogcat, "WTM_VP-LogcatRecorder");
        thread.setDaemon(true);
        readerThread = thread;
        thread.start();
        mainHandler.removeCallbacks(periodicFlush);
        mainHandler.postDelayed(periodicFlush, FLUSH_INTERVAL_MS);
    }

    private void readLogcat() {
        try {
            File logFile = prepareLogFile();
            synchronized (fileLock) {
                outputStream = new FileOutputStream(logFile, true);
                writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
                writeLineLocked("\n========== Logcat 记录启动 " + now() + "，PID="
                        + Process.myPid() + " ==========\n");
                flushLocked(false);
            }

            // 新版 Android 按应用 UID 过滤，可同时采集主进程、监控进程和崩溃进程
            String processFilter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? "--uid=" + Process.myUid()
                    : "--pid=" + Process.myPid();
            String[] command = new String[]{
                    "logcat", "-b", "main", "-b", "system", "-b", "crash",
                    "-v", "threadtime", processFilter
            };
            logcatProcess = new ProcessBuilder(command).redirectErrorStream(true).start();
            reader = new BufferedReader(new InputStreamReader(
                    logcatProcess.getInputStream(), StandardCharsets.UTF_8), 8192);
            available = true;
            Log.i(TAG, "Logcat 采集进程已启动，当前 PID=" + Process.myPid());

            String line;
            while (running.get() && !crashing && (line = reader.readLine()) != null) {
                appendLine(line);
            }
            if (running.get() && !crashing) {
                throw new IllegalStateException("logcat 进程意外结束，退出码=" + logcatProcess.exitValue());
            }
        } catch (Throwable error) {
            available = false;
            // 清理日志或主动停止采集时会关闭读取流，此时的读取中断属于预期行为
            if (running.get() && !crashing) {
                Log.e(TAG, "Logcat 采集失败，应用文件日志仍可使用", error);
            }
        } finally {
            running.set(false);
            available = false;
            mainHandler.removeCallbacks(periodicFlush);
            closeResources(false);
        }
    }

    private File prepareLogFile() {
        File file = getLogFile();
        if (file.exists() && file.length() > MAX_FILE_SIZE) {
            File oldFile = new File(file.getParentFile(), "logcat_old.log");
            if (oldFile.exists() && !oldFile.delete()) {
                Log.w(TAG, "无法删除旧 Logcat 日志文件");
            }
            if (!file.renameTo(oldFile)) {
                Log.w(TAG, "Logcat 日志轮转失败，将继续追加当前文件");
            }
        }
        return file;
    }

    private void appendLine(String line) {
        synchronized (fileLock) {
            if (writer == null) {
                return;
            }
            lineBuffer.append(line).append('\n');
            bufferedLines++;
            if (bufferedLines >= BUFFER_LINES || line.contains("FATAL EXCEPTION")
                    || line.contains("Fatal signal") || line.contains("AndroidRuntime")) {
                flushLocked(false);
            }
        }
    }

    private void writeLineLocked(String line) {
        if (writer != null) {
            try {
                writer.write(line);
            } catch (Exception error) {
                Log.e(TAG, "写入 Logcat 标记失败", error);
            }
        }
    }

    private void flushLocked(boolean sync) {
        try {
            if (writer != null) {
                if (bufferedLines > 0) {
                    writer.write(lineBuffer.toString());
                    lineBuffer.setLength(0);
                    bufferedLines = 0;
                }
                writer.flush();
            }
            if (sync && outputStream != null) {
                outputStream.getFD().sync();
            }
            if (outputStream != null && outputStream.getChannel().size() >= MAX_FILE_SIZE) {
                rotateActiveLogLocked();
            }
        } catch (Exception error) {
            Log.e(TAG, "刷新 Logcat 日志失败", error);
        }
    }

    /** 当前日志达到上限后轮转文件，避免应用长时间运行导致日志无限增长 */
    private void rotateActiveLogLocked() {
        File current = getLogFile();
        File previous = new File(current.getParentFile(), "logcat_old.log");
        try {
            if (writer != null) {
                writer.close();
            }
            writer = null;
            if (outputStream != null) {
                outputStream.close();
            }
            outputStream = null;

            if (previous.exists() && !previous.delete()) {
                throw new IOException("无法删除上一份 Logcat 日志");
            }
            if (!current.renameTo(previous)) {
                throw new IOException("无法轮转当前 Logcat 日志");
            }

            outputStream = new FileOutputStream(current, false);
            writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
            writeLineLocked("\n========== Logcat 日志轮转 " + now() + " ==========\n");
            writer.flush();
        } catch (Exception error) {
            Log.e(TAG, "Logcat 日志轮转失败，将继续尝试写入当前文件", error);
            try {
                if (writer == null) {
                    outputStream = new FileOutputStream(current, true);
                    writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
                }
            } catch (Exception reopenError) {
                Log.e(TAG, "重新打开 Logcat 日志文件失败", reopenError);
            }
        }
    }

    public void flush() {
        synchronized (fileLock) {
            flushLocked(false);
        }
    }

    /** 崩溃处理器调用此方法，停止采集并同步所有已缓存内容 */
    public void crashFlush() {
        crashing = true;
        running.set(false);
        mainHandler.removeCallbacks(periodicFlush);
        java.lang.Process process = logcatProcess;
        if (process != null) {
            process.destroy();
        }
        synchronized (fileLock) {
            flushLocked(false);
            writeLineLocked("\n========== 检测到应用崩溃，强制刷新 " + now() + " ==========\n");
            flushLocked(true);
            closeResourcesLocked();
        }
        available = false;
    }

    /** 清理日志时先完整停止采集线程，避免旧线程关闭新一轮采集的文件流 */
    public synchronized void clear() {
        boolean restart = context != null;
        if (!stopRecordingInternal()) {
            Log.w(TAG, "Logcat 采集线程尚未退出，已取消本次日志清理以避免文件竞争");
            return;
        }
        File current = getLogFile();
        File old = new File(current.getParentFile(), "logcat_old.log");
        deleteFile(current);
        deleteFile(old);
        if (restart) {
            startRecording();
        }
    }

    public synchronized void stopRecording() {
        stopRecordingInternal();
    }

    /** 先让 logcat 自行退出，必要时再关闭读取流，并等待读取线程完全结束 */
    private boolean stopRecordingInternal() {
        running.set(false);
        mainHandler.removeCallbacks(periodicFlush);
        java.lang.Process process = logcatProcess;
        if (process != null) {
            process.destroy();
        }

        Thread thread = readerThread;
        if (thread != null && thread != Thread.currentThread()) {
            joinThread(thread, 500L);
            if (thread.isAlive()) {
                BufferedReader activeReader = reader;
                if (activeReader != null) {
                    try {
                        activeReader.close();
                    } catch (IOException ignored) {
                    }
                }
                joinThread(thread, 2000L);
            }
            if (thread.isAlive()) {
                available = false;
                Log.w(TAG, "Logcat 采集线程未能及时退出，暂不启动新的采集线程");
                return false;
            }
        }

        synchronized (fileLock) {
            flushLocked(true);
            closeResourcesLocked();
        }
        readerThread = null;
        available = false;
        return true;
    }

    private void joinThread(Thread thread, long timeoutMs) {
        try {
            thread.join(timeoutMs);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void closeResources(boolean sync) {
        synchronized (fileLock) {
            flushLocked(sync);
            closeResourcesLocked();
        }
    }

    private void closeResourcesLocked() {
        try {
            if (reader != null) {
                reader.close();
            }
        } catch (Exception ignored) {
        }
        reader = null;
        try {
            if (writer != null) {
                writer.close();
            }
        } catch (Exception ignored) {
        }
        writer = null;
        try {
            if (outputStream != null) {
                outputStream.close();
            }
        } catch (Exception ignored) {
        }
        outputStream = null;
        java.lang.Process process = logcatProcess;
        if (process != null) {
            process.destroy();
        }
        logcatProcess = null;
        lineBuffer.setLength(0);
        bufferedLines = 0;
    }

    private void deleteFile(File file) {
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "删除日志文件失败：" + file.getAbsolutePath());
        }
    }

    private String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                .format(new Date());
    }

    @Override
    public void onActivityResumed(Activity activity) {
        flush();
    }

    @Override
    public void onActivityPaused(Activity activity) {
        flush();
    }

    @Override public void onActivityCreated(Activity activity, android.os.Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, android.os.Bundle state) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
