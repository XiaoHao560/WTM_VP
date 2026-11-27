package com.xiaohao.wtm.vp.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.databinding.ActivityLogViewerBinding;
import com.xiaohao.wtm.vp.utils.DropdownMenuHelper;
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
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 查看、清理和导出应用日志、Logcat 记录及崩溃报告 */
public class LogViewerActivity extends BaseActivity {
    private static final int REQUEST_EXPORT_LOGS = 3101;
    private static final int CATEGORY_APP = 0;
    private static final int CATEGORY_LOGCAT = 1;
    private static final int CATEGORY_CRASH = 2;
    private static final int CATEGORY_CRASH_REPORT = 3;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ActivityLogViewerBinding binding;
    private LogManager logManager;
    private int selectedCategory = CATEGORY_APP;

    private final LogManager.LogListener logListener = new LogManager.LogListener() {
        @Override
        public void onLogAdded(LogManager.LogEntry entry) {
            if (selectedCategory != CATEGORY_APP) {
                return;
            }
            runOnUiThread(() -> appendLiveLog(entry.getFormattedMessage()));
        }

        @Override
        public void onLogsCleared() {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    loadLogs();
                }
            });
        }
    };

    @Override
    protected int getToolbarContainerId() {
        return R.id.log_toolbar;
    }

    @Override
    protected int getBottomInsetContainerId() {
        return R.id.log_scroll;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            selectedCategory = savedInstanceState.getInt("selected_log_category", CATEGORY_APP);
            selectedCategory = Math.max(CATEGORY_APP, Math.min(CATEGORY_CRASH_REPORT, selectedCategory));
        }
        binding = ActivityLogViewerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        logManager = LogManager.getInstance(this);
        logManager.addListener(logListener);
        binding.logToolbar.setNavigationOnClickListener(v -> finish());
        binding.btnClearLogs.setOnClickListener(v -> confirmClear());
        binding.btnExportLogs.setOnClickListener(v -> exportLogs());
        setupLogCategory();
        loadLogs();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (binding != null) {
            refreshLogCategoryDropdown();
        }
    }

    @Override
    protected void onSaveInstanceState(@Nullable Bundle outState) {
        outState.putInt("selected_log_category", selectedCategory);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (logManager != null) {
            logManager.removeListener(logListener);
        }
        executor.shutdown();
        super.onDestroy();
    }

    private void setupLogCategory() {
        refreshLogCategoryDropdown();
        binding.logCategoryDropdown.setOnItemClickListener((parent, view, position, id) -> {
            selectedCategory = position;
            loadLogs();
        });
    }

    /** 页面恢复后保留当前分类，同时重新绑定全部日志分类选项 */
    private void refreshLogCategoryDropdown() {
        String[] categories = new String[]{
                getString(R.string.logs_category_app),
                getString(R.string.logs_category_logcat),
                getString(R.string.logs_category_crash),
                getString(R.string.logs_category_crash_report)
        };
        int selectedIndex = Math.max(CATEGORY_APP, Math.min(CATEGORY_CRASH_REPORT, selectedCategory));
        DropdownMenuHelper.setItems(this, binding.logCategoryDropdown,
                categories, categories[selectedIndex]);
    }

    private File getSelectedLogFile() {
        File directory = LogManager.getInstance(this).getLogDirectory();
        switch (selectedCategory) {
            case CATEGORY_LOGCAT:
                return new File(directory, "logcat.log");
            case CATEGORY_CRASH:
                return new File(directory, "Crash.log");
            case CATEGORY_CRASH_REPORT:
                return new File(directory, "crash_report_current.txt");
            case CATEGORY_APP:
            default:
                return new File(directory, "WTM_VP.log");
        }
    }

    private void loadLogs() {
        File file = getSelectedLogFile();
        executor.execute(() -> {
            logManager.flushSync();
            LogcatRecorder.getInstance().flush();
            String content = readLastLines(file, 3000);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    binding.logContent.setText(content.isEmpty()
                            ? getString(R.string.logs_empty) : content);
                }
            });
        });
    }

    private String readLastLines(File file, int maximumLines) {
        if (file == null || !file.isFile()) {
            return "";
        }
        Deque<String> lines = new ArrayDeque<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.addLast(line);
                while (lines.size() > maximumLines) {
                    lines.removeFirst();
                }
            }
        } catch (Exception error) {
            Log.e("LogViewerActivity", "读取日志失败", error);
        }
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    /** 应用日志产生新记录时增量更新当前页面，避免用户反复手动刷新 */
    private void appendLiveLog(String entry) {
        if (isFinishing() || isDestroyed() || selectedCategory != CATEGORY_APP) {
            return;
        }
        String current = binding.logContent.getText().toString();
        if (current.equals(getString(R.string.logs_empty))) {
            current = "";
        }
        StringBuilder builder = new StringBuilder(current);
        if (builder.length() > 0 && builder.charAt(builder.length() - 1) != '\n') {
            builder.append('\n');
        }
        builder.append(entry).append('\n');
        String[] lines = builder.toString().split("\\n");
        if (lines.length > 3000) {
            StringBuilder trimmed = new StringBuilder();
            for (int i = lines.length - 3000; i < lines.length; i++) {
                trimmed.append(lines[i]).append('\n');
            }
            binding.logContent.setText(trimmed);
        } else {
            binding.logContent.setText(builder);
        }
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.logs_clear_confirm)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.common_confirm, (dialog, which) -> clearLogs())
                .show();
    }

    private void clearLogs() {
        binding.btnClearLogs.setEnabled(false);
        executor.execute(() -> {
            try {
                LogManager manager = logManager;
                manager.clear();
                manager.flushSync();
                LogcatRecorder.getInstance().clear();
                File directory = manager.getLogDirectory();
                deleteFile(new File(directory, "Crash.log"));
                deleteFile(new File(directory, "crash_report_current.txt"));
                runOnUiThread(() -> {
                    binding.btnClearLogs.setEnabled(true);
                    loadLogs();
                    ToastUtils.show(this, getString(R.string.logs_cleared));
                });
            } catch (Exception error) {
                Log.e("LogViewerActivity", "清理日志失败", error);
                runOnUiThread(() -> {
                    binding.btnClearLogs.setEnabled(true);
                    ToastUtils.showLong(this, getString(R.string.logs_clear_failed));
                });
            }
        });
    }

    private void deleteFile(File file) {
        if (file.exists() && !file.delete()) {
            throw new IllegalStateException("无法删除日志文件：" + file.getName());
        }
    }

    private void exportLogs() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, getString(R.string.logs_export_filename));
        try {
            startActivityForResult(intent, REQUEST_EXPORT_LOGS);
        } catch (Exception error) {
            Log.e("LogViewerActivity", "打开日志导出位置失败", error);
            ToastUtils.showLong(this, getString(R.string.logs_export_failed));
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
            runOnUiThread(() -> ToastUtils.show(this, getString(R.string.logs_export_success)));
        } catch (Exception error) {
            Log.e("LogViewerActivity", "导出日志失败", error);
            runOnUiThread(() -> ToastUtils.showLong(this, getString(R.string.logs_export_failed)));
        }
    }
}
