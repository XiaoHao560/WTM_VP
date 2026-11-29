package com.xiaohao.wtm.vp.manager;

import android.content.Context;

/** 持久化应用状态、外观设置与自动化选项，并支持主进程和监控进程共享 */
public final class AppStateStore {
    public static final String OP_IDLE = "IDLE";
    public static final String OP_APPLYING = "APPLYING";
    public static final String OP_APPLIED = "APPLIED";
    public static final String OP_RESTORING = "RESTORING";
    public static final String OP_RESTORE_FAILED = "RESTORE_FAILED";

    private static final String KEY_PREFIX = "state.";
    private static final String KEY_SELECTED_PACK = KEY_PREFIX + "selected_pack_id";
    private static final String KEY_APPLIED = KEY_PREFIX + "is_applied";
    private static final String KEY_ACTIVE_PACK = KEY_PREFIX + "active_pack_id";
    private static final String KEY_OPERATION = KEY_PREFIX + "operation_state";
    private static final String KEY_AUTO_RESTORE = KEY_PREFIX + "auto_restore";
    private static final String KEY_AUTO_APPLY = KEY_PREFIX + "auto_apply";
    private static final String KEY_APPLY_DELAY = KEY_PREFIX + "apply_delay_seconds";
    private static final String KEY_OVERLAY = KEY_PREFIX + "keep_alive_overlay";
    private static final String KEY_HIDE_FROM_RECENTS = KEY_PREFIX + "hide_from_recents";
    private static final String KEY_DYNAMIC_COLOR = KEY_PREFIX + "dynamic_color";
    private static final String KEY_THEME_MODE = KEY_PREFIX + "theme_mode";
    private static final String KEY_APP_LANGUAGE = KEY_PREFIX + "app_language";

    private final AppDataStore storage;

    public AppStateStore(Context context) {
        storage = new AppDataStore(context);
    }

    public String getSelectedPackId() {
        return storage.getString(KEY_SELECTED_PACK, "");
    }

    public void setSelectedPackId(String id) {
        storage.putString(KEY_SELECTED_PACK, id == null ? "" : id);
    }

    public boolean isApplied() {
        return storage.getBoolean(KEY_APPLIED, false);
    }

    public String getActivePackId() {
        return storage.getString(KEY_ACTIVE_PACK, "");
    }

    public String getOperationState() {
        return storage.getString(KEY_OPERATION, OP_IDLE);
    }

    public void setOperationState(String state) {
        storage.putString(KEY_OPERATION, state);
    }

    public void beginApply(String packId) {
        storage.putValues(
                new String[]{KEY_APPLIED, KEY_ACTIVE_PACK, KEY_OPERATION},
                new String[]{"true", packId == null ? "" : packId, OP_APPLYING});
    }

    public void markApplied(String packId) {
        storage.putValues(
                new String[]{KEY_APPLIED, KEY_ACTIVE_PACK, KEY_OPERATION},
                new String[]{"true", packId == null ? "" : packId, OP_APPLIED});
    }

    public void beginRestore() {
        storage.putString(KEY_OPERATION, OP_RESTORING);
    }

    public void markRestored() {
        storage.putValues(
                new String[]{KEY_APPLIED, KEY_ACTIVE_PACK, KEY_OPERATION},
                new String[]{"false", "", OP_IDLE});
    }

    public void markInterruptedApply(String packId) {
        storage.putValues(
                new String[]{KEY_APPLIED, KEY_ACTIVE_PACK, KEY_OPERATION},
                new String[]{"true", packId == null ? "" : packId, OP_RESTORE_FAILED});
    }

    public boolean isAutoRestoreEnabled() {
        return storage.getBoolean(KEY_AUTO_RESTORE, false);
    }

    public void setAutoRestoreEnabled(boolean enabled) {
        storage.putBoolean(KEY_AUTO_RESTORE, enabled);
    }

    public boolean isAutoApplyEnabled() {
        return storage.getBoolean(KEY_AUTO_APPLY, false);
    }

    public void setAutoApplyEnabled(boolean enabled) {
        storage.putBoolean(KEY_AUTO_APPLY, enabled);
    }

    public int getApplyDelaySeconds() {
        return storage.getInt(KEY_APPLY_DELAY, 70);
    }

    public void setApplyDelaySeconds(int seconds) {
        storage.putInt(KEY_APPLY_DELAY, Math.max(1, Math.min(3600, seconds)));
    }

    public boolean isHideFromRecentsEnabled() {
        return storage.getBoolean(KEY_HIDE_FROM_RECENTS, false);
    }

    public void setHideFromRecentsEnabled(boolean enabled) {
        storage.putBoolean(KEY_HIDE_FROM_RECENTS, enabled);
    }

    public boolean isKeepAliveOverlayEnabled() {
        return storage.getBoolean(KEY_OVERLAY, false);
    }

    public void setKeepAliveOverlayEnabled(boolean enabled) {
        storage.putBoolean(KEY_OVERLAY, enabled);
    }

    public boolean isDynamicColorEnabled() {
        return storage.getBoolean(KEY_DYNAMIC_COLOR, true);
    }

    public void setDynamicColorEnabled(boolean enabled) {
        storage.putBoolean(KEY_DYNAMIC_COLOR, enabled);
    }

    /** 0 跟随系统，1 浅色，2 深色 */
    public int getThemeMode() {
        return storage.getInt(KEY_THEME_MODE, 0);
    }

    public void setThemeMode(int mode) {
        storage.putInt(KEY_THEME_MODE, Math.max(0, Math.min(2, mode)));
    }

    /** 0 跟随系统，1 简体中文，2 英语 */
    public int getAppLanguage() {
        return storage.getInt(KEY_APP_LANGUAGE, 0);
    }

    public void setAppLanguage(int language) {
        storage.putInt(KEY_APP_LANGUAGE, Math.max(0, Math.min(2, language)));
    }

    public boolean needsMonitorService() {
        String operation = getOperationState();
        return isApplied() || OP_APPLYING.equals(operation) || OP_RESTORING.equals(operation)
                || isAutoRestoreEnabled() || isAutoApplyEnabled() || isKeepAliveOverlayEnabled();
    }
}
