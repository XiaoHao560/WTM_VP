package com.xiaohao.wtm.vp.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.databinding.ActivitySettingsBinding;
import com.xiaohao.wtm.vp.manager.AppStateStore;
import com.xiaohao.wtm.vp.manager.MonitorServiceManager;
import com.xiaohao.wtm.vp.manager.RecentTaskManager;
import com.xiaohao.wtm.vp.manager.ThemeManager;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.DropdownMenuHelper;
import com.xiaohao.wtm.vp.utils.ToastUtils;

/** 设置页面，管理外观、后台运行选项和卸载前提示 */
public class SettingsActivity extends BaseActivity {
    private static final int REQUEST_OVERLAY_PERMISSION = 2101;

    private ActivitySettingsBinding binding;
    private AppStateStore state;
    private boolean waitingForOverlayPermission;
    private boolean updatingOverlaySwitch;
    private boolean updatingRecentTasksSwitch;

    @Override
    protected int getToolbarContainerId() {
        return R.id.settings_toolbar;
    }

    @Override
    protected int getBottomInsetContainerId() {
        return R.id.settings_scroll;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.settingsToolbar.setTitle(R.string.settings_title);
        state = new AppStateStore(this);
        binding.settingsToolbar.setNavigationOnClickListener(v -> finish());
        binding.btnSettingsLogs.setOnClickListener(v -> startActivity(new Intent(this, LogViewerActivity.class)));
        setupAppearance();
        setupLanguage();
        setupRecentTasks();
        setupOverlay();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshRecentTasksSwitch();
        RecentTaskManager.sync(this);
        refreshOverlaySwitch();
        MonitorServiceManager.sync(this);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (binding != null && state != null) {
            refreshThemeModeDropdown();
            refreshLanguageDropdown();
        }
    }

    private void setupAppearance() {
        // 外观开关的状态只由 SharedPreferences 管理，避免 Activity 重建时恢复旧的 View 状态
        binding.switchDynamicColor.setSaveEnabled(false);
        binding.switchDynamicColor.setSaveFromParentEnabled(false);
        binding.switchDynamicColor.setChecked(state.isDynamicColorEnabled());
        binding.switchDynamicColor.setOnCheckedChangeListener((button, checked) -> {
            state.setDynamicColorEnabled(checked);
            Log.i("SettingsActivity", "Material You 动态取色设置变更为：" + checked);
            recreateForAppearanceChange();
        });

        refreshThemeModeDropdown();
        binding.themeModeDropdown.setOnItemClickListener((parent, view, position, id) -> {
            state.setThemeMode(position);
            ThemeManager.applySavedTheme(this);
        });
    }

    /** 根据持久化设置重绑完整主题选项，避免 Activity 状态恢复后列表被当前文本过滤 */
    private void refreshThemeModeDropdown() {
        String[] options = new String[]{
                getString(R.string.theme_mode_system),
                getString(R.string.theme_mode_light),
                getString(R.string.theme_mode_dark)
        };
        int selectedIndex = Math.max(0, Math.min(options.length - 1, state.getThemeMode()));
        DropdownMenuHelper.setItems(this, binding.themeModeDropdown,
                options, options[selectedIndex]);
    }


    /** 配置应用语言，空语言标签表示跟随系统 */
    private void setupLanguage() {
        refreshLanguageDropdown();
        binding.languageDropdown.setOnItemClickListener((parent, view, position, id) -> {
            state.setAppLanguage(position);
            String[] languageTags = new String[]{"", "zh-CN", "en"};
            AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(languageTags[position]));
        });
    }

    /** 根据持久化语言设置刷新下拉选项 */
    private void refreshLanguageDropdown() {
        String[] options = new String[]{
                getString(R.string.language_system),
                getString(R.string.language_chinese),
                getString(R.string.language_english)
        };
        int selectedIndex = Math.max(0, Math.min(options.length - 1, state.getAppLanguage()));
        DropdownMenuHelper.setItems(this, binding.languageDropdown,
                options, options[selectedIndex]);
    }

    private void setupRecentTasks() {
        binding.switchHideFromRecents.setSaveEnabled(false);
        binding.switchHideFromRecents.setSaveFromParentEnabled(false);
        refreshRecentTasksSwitch();
        binding.switchHideFromRecents.setOnCheckedChangeListener((button, checked) -> {
            if (updatingRecentTasksSwitch) {
                return;
            }
            state.setHideFromRecentsEnabled(checked);
            RecentTaskManager.setExcluded(this, checked);
            Log.i("SettingsActivity", "从最近任务列表隐藏应用设置变更为：" + checked);
        });
    }

    private void refreshRecentTasksSwitch() {
        updatingRecentTasksSwitch = true;
        binding.switchHideFromRecents.setChecked(state.isHideFromRecentsEnabled());
        updatingRecentTasksSwitch = false;
    }

    private void setupOverlay() {
        // 禁止框架恢复旧的勾选状态，避免主题切换重建页面时误触发服务启动
        binding.switchKeepAliveOverlay.setSaveEnabled(false);
        binding.switchKeepAliveOverlay.setSaveFromParentEnabled(false);
        refreshOverlaySwitch();
    }

    private void attachOverlaySwitchListener() {
        binding.switchKeepAliveOverlay.setOnCheckedChangeListener((button, checked) -> {
            if (updatingOverlaySwitch) {
                return;
            }
            if (checked && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                requestOverlayPermission();
                return;
            }
            onOverlaySwitchChanged(checked);
        });
    }

    private void requestOverlayPermission() {
        waitingForOverlayPermission = true;
        updatingOverlaySwitch = true;
        binding.switchKeepAliveOverlay.setOnCheckedChangeListener(null);
        binding.switchKeepAliveOverlay.setChecked(false);
        updatingOverlaySwitch = false;
        attachOverlaySwitchListener();
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQUEST_OVERLAY_PERMISSION);
        } catch (Exception e) {
            waitingForOverlayPermission = false;
            ToastUtils.show(this, getString(R.string.keep_alive_overlay_permission_required));
            refreshOverlaySwitch();
        }
    }

    private void onOverlaySwitchChanged(boolean enabled) {
        state.setKeepAliveOverlayEnabled(enabled);
        MonitorServiceManager.sync(this);
        Log.i("SettingsActivity", "透明悬浮窗保活辅助设置变更为：" + enabled);
    }

    private void refreshOverlaySwitch() {
        boolean granted = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean enabled = state.isKeepAliveOverlayEnabled() && granted;
        if (!granted && state.isKeepAliveOverlayEnabled()) {
            state.setKeepAliveOverlayEnabled(false);
            MonitorServiceManager.sync(this);
        }
        updatingOverlaySwitch = true;
        binding.switchKeepAliveOverlay.setOnCheckedChangeListener(null);
        binding.switchKeepAliveOverlay.setChecked(enabled);
        updatingOverlaySwitch = false;
        attachOverlaySwitchListener();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY_PERMISSION && waitingForOverlayPermission) {
            waitingForOverlayPermission = false;
            boolean granted = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
            if (granted) {
                state.setKeepAliveOverlayEnabled(true);
                MonitorServiceManager.sync(this);
            } else {
                ToastUtils.show(this, getString(R.string.keep_alive_overlay_permission_required));
            }
            refreshOverlaySwitch();
        }
    }
}
