package com.xiaohao.wtm.vp.ui;

import android.Manifest;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.databinding.ActivityMainBinding;
import com.xiaohao.wtm.vp.manager.AppStateStore;
import com.xiaohao.wtm.vp.manager.MonitorServiceManager;
import com.xiaohao.wtm.vp.manager.RecentTaskManager;
import com.xiaohao.wtm.vp.manager.ShizukuManager;
import com.xiaohao.wtm.vp.manager.VoicePackController;
import com.xiaohao.wtm.vp.manager.VoicePackManager;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.DropdownMenuHelper;
import com.xiaohao.wtm.vp.utils.ToastUtils;

import java.io.IOException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;

/** 首页，负责语音包导入、应用状态展示和常用自动化开关 */
public class MainActivity extends BaseActivity {
    private static final int REQUEST_PICK_ZIP = 1001;
    private static final int REQUEST_POST_NOTIFICATIONS = 1002;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean gameCheckRunning = new AtomicBoolean(false);
    private final Runnable gameRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshGameState();
            handler.postDelayed(this, 3000L);
        }
    };

    private ActivityMainBinding binding;
    private VoicePackManager voicePackManager;
    private AppStateStore state;
    private ShizukuManager shizukuManager;
    private List<VoicePackManager.VoicePack> voicePacks = new ArrayList<>();
    private VoicePackManager.VoicePack selectedPack;
    private boolean gameRunning;
    private boolean gameStateKnown;
    private boolean operationBusy;
    private boolean updatingSwitches;

    private final Runnable shizukuListener = () -> {
        refreshShizukuState();
        refreshGameState();
        updateControls();
    };

    @Override
    protected int getToolbarContainerId() {
        return R.id.main_toolbar;
    }

    @Override
    protected int getBottomInsetContainerId() {
        return R.id.main_scroll;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        voicePackManager = new VoicePackManager(this);
        state = new AppStateStore(this);
        shizukuManager = ShizukuManager.getInstance(this);

        setupToolbarAndActions();
        setupAutomationControls();
        setupPackSelector();
        refreshPackList(state.getSelectedPackId());
        refreshShizukuState();
        updateControls();
        requestNotificationPermissionIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RecentTaskManager.sync(this);
        shizukuManager.addListener(shizukuListener);
        // 优先提交前台服务启动请求，避免 Shizuku 状态刷新影响通知恢复时机
        MonitorServiceManager.sync(this);
        shizukuManager.refresh();
        refreshShizukuState();
        refreshGameState();
        handler.removeCallbacks(gameRefreshRunnable);
        handler.post(gameRefreshRunnable);
        updateControls();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        // 视图层级状态恢复结束后重新绑定完整候选列表，防止 AutoCompleteTextView 只保留已选文本
        if (binding != null && state != null) {
            refreshPackList(state.getSelectedPackId());
        }
    }

    @Override
    protected void onPause() {
        saveDelayInput();
        handler.removeCallbacks(gameRefreshRunnable);
        shizukuManager.removeListener(shizukuListener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        executor.shutdown();
        super.onDestroy();
    }

    private void setupToolbarAndActions() {
        // 在视图初始化后显式设置标题，确保首页 Toolbar 始终显示应用名称
        binding.mainToolbar.setTitle(R.string.home_title);
        binding.mainToolbar.setSubtitle(null);
        binding.btnImportPack.setOnClickListener(v -> openZipPicker());
        binding.btnDeletePack.setOnClickListener(v -> confirmDeleteSelectedPack());
        binding.btnApplyPack.setOnClickListener(v -> applySelectedPack());
        binding.btnRestorePack.setOnClickListener(v -> confirmRestore());
        binding.mainToolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_settings) {
                startActivity(new Intent(this, SettingsActivity.class));
                return true;
            }
            return false;
        });
        binding.btnLogs.setOnClickListener(v -> startActivity(new Intent(this, LogViewerActivity.class)));
        binding.btnShizukuAction.setOnClickListener(v -> handleShizukuAction());
    }

    private void setupAutomationControls() {
        // 自动化选项只以持久化配置为准，防止 Activity 重建时恢复陈旧的开关状态
        binding.switchAutoRestore.setSaveEnabled(false);
        binding.switchAutoRestore.setSaveFromParentEnabled(false);
        binding.switchAutoApply.setSaveEnabled(false);
        binding.switchAutoApply.setSaveFromParentEnabled(false);
        updatingSwitches = true;
        binding.switchAutoRestore.setChecked(state.isAutoRestoreEnabled());
        binding.switchAutoApply.setChecked(state.isAutoApplyEnabled());
        binding.applyDelayInput.setText(String.valueOf(state.getApplyDelaySeconds()));
        updatingSwitches = false;

        binding.switchAutoRestore.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSwitches) {
                return;
            }
            state.setAutoRestoreEnabled(checked);
            MonitorServiceManager.sync(this);
            Log.i("MainActivity", "退出游戏自动恢复设置变更为：" + checked);
        });
        binding.switchAutoApply.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSwitches) {
                return;
            }
            if (checked && !saveDelayInput()) {
                updatingSwitches = true;
                button.setChecked(false);
                updatingSwitches = false;
                return;
            }
            if (!checked) {
                saveDelayInput();
            }
            state.setAutoApplyEnabled(checked);
            MonitorServiceManager.sync(this);
            Log.i("MainActivity", "启动游戏自动应用设置变更为：" + checked);
        });
        binding.applyDelayInput.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) {
                saveDelayInput();
            }
        });
        binding.applyDelayInput.setOnEditorActionListener((textView, actionId, event) -> {
            saveDelayInput();
            binding.applyDelayInput.clearFocus();
            return false;
        });
    }

    private void setupPackSelector() {
        binding.packSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < voicePacks.size()) {
                selectedPack = voicePacks.get(position);
                state.setSelectedPackId(selectedPack.id);
                updatePackInformation();
                updateControls();
                Log.i("MainActivity", "当前选择语音包：" + selectedPack.name);
            }
        });
    }

    private boolean saveDelayInput() {
        String value = binding.applyDelayInput.getText() == null
                ? "" : binding.applyDelayInput.getText().toString().trim();
        try {
            int seconds = Integer.parseInt(value);
            if (seconds < 1 || seconds > 3600) {
                binding.applyDelayLayout.setError(getString(R.string.auto_apply_delay_invalid));
                return false;
            }
            binding.applyDelayLayout.setError(null);
            state.setApplyDelaySeconds(seconds);
            return true;
        } catch (NumberFormatException e) {
            binding.applyDelayLayout.setError(getString(R.string.auto_apply_delay_invalid));
            return false;
        }
    }

    private void openZipPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQUEST_PICK_ZIP);
        } catch (Exception e) {
            ToastUtils.show(this, getString(R.string.voice_pack_open_picker_failed));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_ZIP && resultCode == RESULT_OK && data != null) {
            List<Uri> selectedUris = new ArrayList<>();
            ClipData clipData = data.getClipData();
            if (clipData != null) {
                for (int i = 0; i < clipData.getItemCount(); i++) {
                    Uri uri = clipData.getItemAt(i).getUri();
                    if (uri != null && !selectedUris.contains(uri)) {
                        selectedUris.add(uri);
                    }
                }
            } else if (data.getData() != null) {
                selectedUris.add(data.getData());
            }
            if (selectedUris.size() == 1) {
                importVoicePack(selectedUris.get(0));
            } else if (!selectedUris.isEmpty()) {
                importVoicePacks(selectedUris);
            }
        }
    }

    private void importVoicePack(Uri uri) {
        setBusy(true, getString(R.string.common_loading));
        executor.execute(() -> {
            VoicePackManager.PreparedPack prepared = null;
            try {
                prepared = voicePackManager.prepareImport(uri);
                VoicePackManager.PreparedPack finalPrepared = prepared;
                runOnUiThread(() -> showPackNameDialog(finalPrepared));
            } catch (Exception e) {
                Log.e("MainActivity", "导入语音包失败", e);
                if (prepared != null) {
                    voicePackManager.discardPreparedPack(prepared);
                }
                runOnUiThread(() -> {
                    setBusy(false, null);
                    ToastUtils.showLong(this, getString(R.string.voice_pack_import_failed_generic));
                });
            }
        });
    }

    /** 按选择顺序批量导入语音包，使用 ZIP 文件名作为各语音包名称 */
    private void importVoicePacks(List<Uri> uris) {
        setBusy(true, getString(R.string.common_loading));
        executor.execute(() -> {
            int successCount = 0;
            int failedCount = 0;
            String lastImportedId = "";
            for (int i = 0; i < uris.size(); i++) {
                VoicePackManager.PreparedPack prepared = null;
                try {
                    prepared = voicePackManager.prepareImport(uris.get(i));
                    VoicePackManager.VoicePack pack = voicePackManager.finalizeImport(
                            prepared, prepared.suggestedName);
                    successCount++;
                    lastImportedId = pack.id;
                } catch (Exception e) {
                    failedCount++;
                    if (prepared != null) {
                        voicePackManager.discardPreparedPack(prepared);
                    }
                    Log.e("MainActivity", "批量导入第 " + (i + 1) + " 个语音包失败", e);
                }
            }
            int finalSuccessCount = successCount;
            int finalFailedCount = failedCount;
            String preferredId = lastImportedId;
            runOnUiThread(() -> {
                setBusy(false, null);
                if (finalSuccessCount > 0) {
                    refreshPackList(preferredId);
                }
                if (finalFailedCount == 0) {
                    ToastUtils.show(this, getString(R.string.voice_pack_import_batch_success,
                            finalSuccessCount));
                } else {
                    ToastUtils.showLong(this, getString(R.string.voice_pack_import_batch_result,
                            finalSuccessCount, finalFailedCount));
                }
            });
        });
    }

    private void showPackNameDialog(VoicePackManager.PreparedPack prepared) {
        setBusy(false, null);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(prepared.suggestedName);
        input.setSelection(input.getText().length());
        input.setHint(R.string.voice_pack_import_name_hint);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.voice_pack_import_name_title)
                .setView(input)
                .setNegativeButton(R.string.common_cancel, (dialog, which) -> voicePackManager.discardPreparedPack(prepared))
                .setPositiveButton(R.string.common_save, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    setBusy(true, getString(R.string.common_loading));
                    executor.execute(() -> {
                        try {
                            VoicePackManager.VoicePack pack = voicePackManager.finalizeImport(prepared, name);
                            runOnUiThread(() -> {
                                setBusy(false, null);
                                refreshPackList(pack.id);
                                ToastUtils.show(this, getString(R.string.voice_pack_import_success));
                            });
                        } catch (Exception e) {
                            voicePackManager.discardPreparedPack(prepared);
                            Log.e("MainActivity", "保存导入语音包失败", e);
                            runOnUiThread(() -> {
                                setBusy(false, null);
                                ToastUtils.showLong(this, getString(R.string.voice_pack_import_failed_generic));
                            });
                        }
                    });
                })
                .setOnCancelListener(dialog -> voicePackManager.discardPreparedPack(prepared))
                .show();
    }

    private void refreshPackList(String preferredId) {
        voicePacks = voicePackManager.getVoicePacks();
        List<String> names = new ArrayList<>();
        selectedPack = null;
        for (VoicePackManager.VoicePack pack : voicePacks) {
            names.add(pack.name);
            if (pack.id.equals(preferredId)) {
                selectedPack = pack;
            }
        }
        if (selectedPack == null && !voicePacks.isEmpty()) {
            selectedPack = voicePacks.get(0);
        }
        String selectedName = selectedPack == null ? "" : selectedPack.name;
        DropdownMenuHelper.setItems(this, binding.packSpinner, names, selectedName);
        if (selectedPack != null) {
            state.setSelectedPackId(selectedPack.id);
        } else {
            state.setSelectedPackId("");
        }
        updatePackInformation();
        updateControls();
    }

    private void updatePackInformation() {
        if (selectedPack == null) {
            binding.packInfoText.setText(R.string.voice_pack_empty);
            return;
        }
        binding.packInfoText.setText(getString(R.string.voice_pack_info,
                selectedPack.fileCount, formatSize(selectedPack.totalSize)));
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " " + getString(R.string.size_unit_bytes);
        }
        if (bytes < 1024 * 1024) {
            return new DecimalFormat("0.0").format(bytes / 1024.0) + " "
                    + getString(R.string.size_unit_kilobytes);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return new DecimalFormat("0.0").format(bytes / (1024.0 * 1024.0)) + " "
                    + getString(R.string.size_unit_megabytes);
        }
        return new DecimalFormat("0.0").format(bytes / (1024.0 * 1024.0 * 1024.0)) + " "
                + getString(R.string.size_unit_gigabytes);
    }

    private void confirmDeleteSelectedPack() {
        if (selectedPack == null) {
            return;
        }
        if (state.isApplied() && selectedPack.id.equals(state.getActivePackId())) {
            ToastUtils.show(this, getString(R.string.voice_pack_delete_applied_blocked));
            return;
        }
        VoicePackManager.VoicePack packToDelete = selectedPack;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.voice_pack_delete_title)
                .setMessage(getString(R.string.voice_pack_delete_message, packToDelete.name))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.common_confirm, (dialog, which) -> {
                    setBusy(true, getString(R.string.common_loading));
                    executor.execute(() -> {
                        try {
                            voicePackManager.deletePack(packToDelete.id);
                            runOnUiThread(() -> {
                                setBusy(false, null);
                                refreshPackList("");
                                ToastUtils.show(this, getString(R.string.voice_pack_delete_success));
                            });
                        } catch (IOException e) {
                            Log.e("MainActivity", "删除语音包失败", e);
                            runOnUiThread(() -> {
                                setBusy(false, null);
                                ToastUtils.showLong(this, getString(R.string.voice_pack_delete_failed));
                            });
                        }
                    });
                })
                .show();
    }

    private void applySelectedPack() {
        if (selectedPack == null) {
            ToastUtils.show(this, getString(R.string.voice_pack_no_selection));
            return;
        }
        if (!shizukuManager.isConnected()) {
            ToastUtils.show(this, getString(R.string.shizuku_status_connecting));
            shizukuManager.refresh();
            return;
        }
        VoicePackManager.VoicePack pack = selectedPack;
        Log.i("MainActivity", "收到语音包应用请求：" + pack.name + "，ID=" + pack.id);
        setBusy(true, getString(R.string.voice_pack_operation_applying));
        executor.execute(() -> {
            try {
                Log.i("MainActivity", "开始在后台线程执行语音包应用：" + pack.name);
                if (!VoicePackController.isGameRunning(this)) {
                    runOnUiThread(() -> {
                        setBusy(false, null);
                        ToastUtils.show(this, getString(R.string.voice_pack_game_not_running));
                    });
                    return;
                }
                VoicePackController.apply(this, pack);
                Log.i("MainActivity", "语音包控制器已返回成功：" + pack.name);
                runOnUiThread(() -> {
                    setBusy(false, null);
                    refreshShizukuState();
                    updateControls();
                    MonitorServiceManager.sync(this);
                    ToastUtils.show(this, getString(R.string.voice_pack_apply_success));
                });
            } catch (Exception e) {
                Log.e("MainActivity", "应用语音包发生异常", e);
                runOnUiThread(() -> {
                    setBusy(false, null);
                    updateControls();
                    String errorText = "GAME_NOT_RUNNING".equals(e.getMessage())
                            ? getString(R.string.voice_pack_game_not_running)
                            : getString(R.string.voice_pack_operation_failed_generic);
                    ToastUtils.showLong(this, errorText);
                });
            }
        });
    }

    private void confirmRestore() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.voice_pack_restore_confirm_title)
                .setMessage(R.string.voice_pack_restore_confirm_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.common_confirm, (dialog, which) -> restoreDefaultVoicePack())
                .show();
    }

    private void restoreDefaultVoicePack() {
        if (!shizukuManager.isConnected()) {
            shizukuManager.refresh();
            ToastUtils.show(this, getString(R.string.shizuku_status_connecting));
            return;
        }
        setBusy(true, getString(R.string.voice_pack_operation_restoring));
        executor.execute(() -> {
            try {
                VoicePackController.restore(this);
                runOnUiThread(() -> {
                    setBusy(false, null);
                    updateControls();
                    MonitorServiceManager.sync(this);
                    ToastUtils.show(this, getString(R.string.voice_pack_restore_success));
                });
            } catch (Exception e) {
                Log.e("MainActivity", "恢复默认语音包失败", e);
                runOnUiThread(() -> {
                    setBusy(false, null);
                    updateControls();
                    ToastUtils.showLong(this, getString(R.string.voice_pack_operation_failed_generic));
                });
            }
        });
    }

    private void refreshShizukuState() {
        int status = shizukuManager.getStatus();
        switch (status) {
            case ShizukuManager.STATUS_NOT_INSTALLED:
                binding.shizukuStatusText.setText(R.string.shizuku_status_not_installed);
                binding.shizukuDetailText.setText(R.string.shizuku_action_install);
                binding.btnShizukuAction.setText(R.string.shizuku_action_install);
                binding.btnShizukuAction.setVisibility(View.VISIBLE);
                break;
            case ShizukuManager.STATUS_NOT_RUNNING:
                binding.shizukuStatusText.setText(R.string.shizuku_status_not_running);
                binding.shizukuDetailText.setText(R.string.shizuku_action_open);
                binding.btnShizukuAction.setText(R.string.shizuku_action_open);
                binding.btnShizukuAction.setVisibility(View.VISIBLE);
                break;
            case ShizukuManager.STATUS_NOT_GRANTED:
                binding.shizukuStatusText.setText(R.string.shizuku_status_not_granted);
                binding.shizukuDetailText.setText("");
                binding.btnShizukuAction.setText(R.string.shizuku_action_request);
                binding.btnShizukuAction.setVisibility(View.VISIBLE);
                break;
            case ShizukuManager.STATUS_CONNECTING:
                binding.shizukuStatusText.setText(R.string.shizuku_status_connecting);
                binding.shizukuDetailText.setText("");
                binding.btnShizukuAction.setText(R.string.shizuku_action_connect);
                binding.btnShizukuAction.setVisibility(View.VISIBLE);
                break;
            case ShizukuManager.STATUS_CONNECTED:
                binding.shizukuStatusText.setText(R.string.shizuku_status_connected);
                int uid = -1;
                try {
                    uid = Shizuku.getUid();
                } catch (Throwable ignored) {
                }
                binding.shizukuDetailText.setText(getString(R.string.shizuku_detail_uid, uid));
                binding.btnShizukuAction.setVisibility(View.GONE);
                break;
            default:
                binding.btnShizukuAction.setVisibility(View.GONE);
                break;
        }
        updateControls();
    }

    private void handleShizukuAction() {
        switch (shizukuManager.getStatus()) {
            case ShizukuManager.STATUS_NOT_INSTALLED:
                openShizukuGuide();
                break;
            case ShizukuManager.STATUS_NOT_RUNNING:
                openShizukuApp();
                break;
            case ShizukuManager.STATUS_NOT_GRANTED:
                shizukuManager.requestPermission();
                break;
            default:
                shizukuManager.refresh();
                break;
        }
    }

    private void openShizukuApp() {
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launchIntent != null) {
                startActivity(launchIntent);
            } else {
                openShizukuGuide();
            }
        } catch (Exception e) {
            openShizukuGuide();
        }
    }

    private void openShizukuGuide() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse(getString(R.string.shizuku_install_url))));
        } catch (Exception e) {
            ToastUtils.show(this, getString(R.string.shizuku_status_not_installed));
        }
    }

    private void refreshGameState() {
        if (!shizukuManager.isConnected()) {
            gameStateKnown = false;
            updateGameStatusText();
            updateControls();
            return;
        }
        if (!gameCheckRunning.compareAndSet(false, true)) {
            return;
        }
        executor.execute(() -> {
            boolean running = false;
            boolean known = false;
            try {
                running = VoicePackController.isGameRunning(this);
                known = true;
            } catch (Exception e) {
                Log.w("MainActivity", "检测游戏运行状态失败", e);
            }
            boolean finalRunning = running;
            boolean finalKnown = known;
            runOnUiThread(() -> {
                gameRunning = finalRunning;
                gameStateKnown = finalKnown;
                gameCheckRunning.set(false);
                updateGameStatusText();
                updateControls();
            });
        });
    }

    private void updateGameStatusText() {
        if (!shizukuManager.isConnected() || !gameStateKnown) {
            binding.gameStatusText.setText(R.string.voice_pack_game_unknown);
        } else if (gameRunning) {
            binding.gameStatusText.setText(R.string.voice_pack_game_running);
            binding.applyHintText.setVisibility(View.VISIBLE);
        } else {
            binding.gameStatusText.setText(R.string.voice_pack_game_not_running);
            binding.applyHintText.setVisibility(View.GONE);
        }
        if (!shizukuManager.isConnected() || !gameStateKnown) {
            binding.applyHintText.setVisibility(View.GONE);
        }
    }

    private void updateControls() {
        if (binding == null) {
            return;
        }
        boolean connected = shizukuManager != null && shizukuManager.isConnected();
        binding.btnApplyPack.setEnabled(!operationBusy && connected && gameStateKnown
                && gameRunning && selectedPack != null);
        binding.btnImportPack.setEnabled(!operationBusy);
        binding.btnDeletePack.setEnabled(!operationBusy && selectedPack != null
                && !(state.isApplied() && selectedPack.id.equals(state.getActivePackId())));
        binding.btnDeletePack.setVisibility(selectedPack == null ? View.GONE : View.VISIBLE);
        boolean needsRestore = state.isApplied() || !AppStateStore.OP_IDLE.equals(state.getOperationState())
                || VoicePackController.hasBackup(this);
        binding.btnRestorePack.setVisibility(needsRestore ? View.VISIBLE : View.GONE);
        binding.btnRestorePack.setEnabled(!operationBusy && connected);
        binding.packSpinner.setEnabled(!operationBusy && !voicePacks.isEmpty());

        String operation = state.getOperationState();
        if (AppStateStore.OP_APPLYING.equals(operation)) {
            binding.operationStatusText.setText(R.string.voice_pack_operation_applying);
            binding.operationStatusText.setVisibility(View.VISIBLE);
        } else if (AppStateStore.OP_RESTORING.equals(operation)) {
            binding.operationStatusText.setText(R.string.voice_pack_operation_restoring);
            binding.operationStatusText.setVisibility(View.VISIBLE);
        } else if (AppStateStore.OP_RESTORE_FAILED.equals(operation)) {
            binding.operationStatusText.setText(R.string.voice_pack_operation_failed);
            binding.operationStatusText.setVisibility(View.VISIBLE);
        } else if (state.isApplied()) {
            binding.operationStatusText.setText(getString(R.string.voice_pack_applied,
                    getActivePackName(state.getActivePackId())));
            binding.operationStatusText.setVisibility(View.VISIBLE);
        } else {
            binding.operationStatusText.setVisibility(View.GONE);
        }
        updateGameStatusText();
    }

    private String getActivePackName(String packId) {
        for (VoicePackManager.VoicePack pack : voicePacks) {
            if (pack.id.equals(packId)) {
                return pack.name;
            }
        }
        return packId;
    }

    private void setBusy(boolean busy, String message) {
        operationBusy = busy;
        binding.operationProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (busy && message != null) {
            binding.operationStatusText.setText(message);
            binding.operationStatusText.setVisibility(View.VISIBLE);
        }
        updateControls();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS);
        }
    }
}
