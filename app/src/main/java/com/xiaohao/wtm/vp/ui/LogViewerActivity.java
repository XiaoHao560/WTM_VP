package com.xiaohao.wtm.vp.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.databinding.ActivityLogViewerBinding;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.LogManager;
import com.xiaohao.wtm.vp.utils.ToastUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 查看、清理和导出应用运行日志 */
public class LogViewerActivity extends BaseActivity {
    private static final int REQUEST_EXPORT_LOG = 3101;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ActivityLogViewerBinding binding;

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
        binding = ActivityLogViewerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.logToolbar.setNavigationOnClickListener(v -> finish());
        binding.btnClearLogs.setOnClickListener(v -> confirmClear());
        binding.btnExportLogs.setOnClickListener(v -> exportLogs());
        loadLogs();
    }

    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }

    private void loadLogs() {
        executor.execute(() -> {
            File file = LogManager.getInstance().getLogFile();
            String content = readLastLines(file, 2500);
            runOnUiThread(() -> binding.logContent.setText(content.isEmpty()
                    ? getString(R.string.logs_empty) : content));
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
        } catch (Exception e) {
            Log.e("LogViewerActivity", "读取日志失败", e);
        }
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.logs_clear_confirm)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.common_confirm, (dialog, which) -> {
                    LogManager.getInstance().clear();
                    binding.logContent.setText(R.string.logs_empty);
                    ToastUtils.show(this, getString(R.string.common_ok));
                })
                .show();
    }

    private void exportLogs() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, getString(R.string.logs_export_filename));
        try {
            startActivityForResult(intent, REQUEST_EXPORT_LOG);
        } catch (Exception e) {
            Log.e("LogViewerActivity", "打开日志导出位置失败", e);
            ToastUtils.showLong(this, getString(R.string.logs_export_failed));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXPORT_LOG && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            executor.execute(() -> copyLogToUri(uri));
        }
    }

    private void copyLogToUri(Uri uri) {
        try (InputStream input = new FileInputStream(LogManager.getInstance().getLogFile());
             OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
            if (output == null) {
                throw new IllegalStateException("无法打开导出目标");
            }
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            output.flush();
            runOnUiThread(() -> ToastUtils.show(this, getString(R.string.logs_export_success)));
        } catch (Exception e) {
            Log.e("LogViewerActivity", "导出日志失败", e);
            runOnUiThread(() -> ToastUtils.showLong(this, getString(R.string.logs_export_failed)));
        }
    }
}
