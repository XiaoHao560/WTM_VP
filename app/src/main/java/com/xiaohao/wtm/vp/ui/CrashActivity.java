package com.xiaohao.wtm.vp.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;

import androidx.annotation.Nullable;

import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.databinding.ActivityCrashBinding;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.LogArchiveUtils;
import com.xiaohao.wtm.vp.utils.LogManager;
import com.xiaohao.wtm.vp.utils.LogcatRecorder;
import com.xiaohao.wtm.vp.utils.ToastUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 在獨立進程顯示崩潰摘要，確保主應用進程退出後仍可查看和導出報告 */
public class CrashActivity extends BaseActivity {
    public static final String EXTRA_CRASH_TYPE = "crash_type";
    public static final String EXTRA_CRASH_MESSAGE = "crash_message";
    public static final String EXTRA_CRASH_LOCATION = "crash_location";

    private static final int REQUEST_EXPORT_LOGS = 4101;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ActivityCrashBinding binding;
    private LogManager logManager;

    @Override
    protected int getToolbarContainerId() {
        return R.id.crash_toolbar;
    }

    @Override
    protected int getBottomInsetContainerId() {
        return R.id.crash_scroll;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityCrashBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        // CrashActivity 位于 :crash 进程，不能依赖主进程中的单例实例
        logManager = LogManager.getInstance(this);
        LogcatRecorder.getInstance().resumeRecording();
        binding.crashToolbar.setNavigationOnClickListener(v -> finishCrashScreen());
        binding.crashTypeText.setText(getString(R.string.crash_type_label,
                valueOrFallback(getIntent().getStringExtra(EXTRA_CRASH_TYPE))));
        binding.crashMessageText.setText(getString(R.string.crash_message_label,
                valueOrFallback(getIntent().getStringExtra(EXTRA_CRASH_MESSAGE))));
        binding.crashLocationText.setText(getString(R.string.crash_location_label,
                valueOrFallback(getIntent().getStringExtra(EXTRA_CRASH_LOCATION))));
        binding.btnCrashRestart.setOnClickListener(v -> restartApplication());
        binding.btnCrashExport.setOnClickListener(v -> exportLogs());
        loadCrashReport();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            LogcatRecorder.getInstance().stopRecording();
            if (logManager != null) {
                logManager.flushSync();
            }
        }
        executor.shutdown();
        super.onDestroy();
    }

    private String valueOrFallback(String value) {
        return value == null || value.trim().isEmpty() ? getString(R.string.crash_unknown) : value;
    }

    private void loadCrashReport() {
        executor.execute(() -> {
            File reportFile = new File(logManager.getLogDirectory(), "crash_report_current.txt");
            String content = readFile(reportFile);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    binding.crashReportText.setText(content.isEmpty()
                            ? getString(R.string.crash_no_report) : content);
                }
            });
        });
    }

    private String readFile(File file) {
        if (!file.isFile()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append('\n');
            }
        } catch (Exception error) {
            Log.e("CrashActivity", "读取崩溃报告失败：" + file.getAbsolutePath(), error);
            return "";
        }
        return builder.toString();
    }

    private void exportLogs() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, getString(R.string.crash_export_filename));
        try {
            startActivityForResult(intent, REQUEST_EXPORT_LOGS);
        } catch (Exception error) {
            Log.e("CrashActivity", "打开崩溃日志导出位置失败", error);
            ToastUtils.showLong(this, getString(R.string.crash_export_failed));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXPORT_LOGS && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            executor.execute(() -> exportLogsToUri(uri));
        }
    }

    private void exportLogsToUri(Uri uri) {
        try {
            logManager.flushSync();
            LogcatRecorder.getInstance().flush();
            try (OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
                if (output == null) {
                    throw new IllegalStateException("无法打开导出目标");
                }
                LogArchiveUtils.writeArchive(this, output);
            }
            runOnUiThread(() -> ToastUtils.show(this, getString(R.string.crash_export_success)));
        } catch (Exception error) {
            Log.e("CrashActivity", "导出崩溃日志失败", error);
            runOnUiThread(() -> ToastUtils.showLong(this, getString(R.string.crash_export_failed)));
        }
    }

    private void finishCrashScreen() {
        LogcatRecorder.getInstance().stopRecording();
        logManager.flushSync();
        finishAffinity();
    }

    private void restartApplication() {
        LogcatRecorder.getInstance().stopRecording();
        logManager.flushSync();
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finishAffinity();
        Process.killProcess(Process.myPid());
        System.exit(0);
    }

    @Override
    public void onBackPressed() {
        finishCrashScreen();
    }
}
