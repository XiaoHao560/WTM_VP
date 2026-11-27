package com.xiaohao.wtm.vp.manager;

import android.content.Context;
import android.content.SharedPreferences;

/** 持久化语音包应用状态与自动化选项 */
public final class AppStateStore {
    public static final String OP_IDLE = "IDLE";
    public static final String OP_APPLYING = "APPLYING";
    public static final String OP_APPLIED = "APPLIED";
    public static final String OP_RESTORING = "RESTORING";
    public static final String OP_RESTORE_FAILED = "RESTORE_FAILED";

    private static final String PREFS = "wtm_vp_state";
    private static final String KEY_SELECTED_PACK = "selected_pack_id";
    private static final String KEY_APPLIED = "is_applied";
    private static final String KEY_ACTIVE_PACK = "active_pack_id";
    private static final String KEY_OPERATION = "operation_state";
    private static final String KEY_AUTO_RESTORE = "auto_restore";
    private static final String KEY_AUTO_APPLY = "auto_apply";
    private static final String KEY_APPLY_DELAY = "apply_delay_seconds";
    private static final String KEY_OVERLAY = "keep_alive_overlay";
    private static final String KEY_DYNAMIC_COLOR = "dynamic_color";
    private static final String KEY_THEME_MODE = "theme_mode";

    private final SharedPreferences preferences;

    public AppStateStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getSelectedPackId() {
        return preferences.getString(KEY_SELECTED_PACK, "");
    }

    public void setSelectedPackId(String id) {
        preferences.edit().putString(KEY_SELECTED_PACK, id == null ? "" : id).apply();
    }

    public boolean isApplied() {
        return preferences.getBoolean(KEY_APPLIED, false);
    }

    public String getActivePackId() {
        return preferences.getString(KEY_ACTIVE_PACK, "");
    }

    public String getOperationState() {
        return preferences.getString(KEY_OPERATION, OP_IDLE);
    }

    public void setOperationState(String state) {
        preferences.edit().putString(KEY_OPERATION, state).commit();
    }

    public void beginApply(String packId) {
        preferences.edit()
                .putBoolean(KEY_APPLIED, true)
                .putString(KEY_ACTIVE_PACK, packId == null ? "" : packId)
                .putString(KEY_OPERATION, OP_APPLYING)
                .commit();
    }

    public void markApplied(String packId) {
        preferences.edit()
                .putBoolean(KEY_APPLIED, true)
                .putString(KEY_ACTIVE_PACK, packId == null ? "" : packId)
                .putString(KEY_OPERATION, OP_APPLIED)
                .commit();
    }

    public void beginRestore() {
        preferences.edit().putString(KEY_OPERATION, OP_RESTORING).commit();
    }

    public void markRestored() {
        preferences.edit()
                .putBoolean(KEY_APPLIED, false)
                .putString(KEY_ACTIVE_PACK, "")
                .putString(KEY_OPERATION, OP_IDLE)
                .commit();
    }

    public void markInterruptedApply(String packId) {
        preferences.edit()
                .putBoolean(KEY_APPLIED, true)
                .putString(KEY_ACTIVE_PACK, packId == null ? "" : packId)
                .putString(KEY_OPERATION, OP_RESTORE_FAILED)
                .commit();
    }

    public boolean isAutoRestoreEnabled() {
        return preferences.getBoolean(KEY_AUTO_RESTORE, false);
    }

    public void setAutoRestoreEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_AUTO_RESTORE, enabled).apply();
    }

    public boolean isAutoApplyEnabled() {
        return preferences.getBoolean(KEY_AUTO_APPLY, false);
    }

    public void setAutoApplyEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_AUTO_APPLY, enabled).apply();
    }

    public int getApplyDelaySeconds() {
        return preferences.getInt(KEY_APPLY_DELAY, 70);
    }

    public void setApplyDelaySeconds(int seconds) {
        preferences.edit().putInt(KEY_APPLY_DELAY, Math.max(1, Math.min(3600, seconds))).apply();
    }

    public boolean isKeepAliveOverlayEnabled() {
        return preferences.getBoolean(KEY_OVERLAY, false);
    }

    public void setKeepAliveOverlayEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_OVERLAY, enabled).apply();
    }

    public boolean isDynamicColorEnabled() {
        return preferences.getBoolean(KEY_DYNAMIC_COLOR, true);
    }

    public void setDynamicColorEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply();
    }

    /** 0 跟随系统，1 浅色，2 深色 */
    public int getThemeMode() {
        return preferences.getInt(KEY_THEME_MODE, 0);
    }

    public void setThemeMode(int mode) {
        preferences.edit().putInt(KEY_THEME_MODE, Math.max(0, Math.min(2, mode))).apply();
    }

    public boolean needsMonitorService() {
        String operation = getOperationState();
        return isApplied() || OP_APPLYING.equals(operation) || OP_RESTORING.equals(operation)
                || isAutoRestoreEnabled() || isAutoApplyEnabled() || isKeepAliveOverlayEnabled();
    }
}
