package com.xiaohao.wtm.vp.manager;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

/** 统一管理应用深色模式与 Material You 动态取色 */
public final class ThemeManager {
    private ThemeManager() {
    }

    public static void applySavedTheme(Context context) {
        AppStateStore store = new AppStateStore(context);
        switch (store.getThemeMode()) {
            case 1:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case 2:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }

    /** 在 Activity 创建前统一判断动态取色开关，保证应用内所有页面使用同一套颜色策略 */
    public static void applyDynamicColorsToActivities(Application application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        DynamicColorsOptions options = new DynamicColorsOptions.Builder()
                .setPrecondition((activity, theme) ->
                        new AppStateStore(activity).isDynamicColorEnabled())
                .build();
        DynamicColors.applyToActivitiesIfAvailable(application, options);
    }

    /** 生成外观状态标识，用于检测其他页面修改后的主题配置 */
    public static String getAppearanceStateKey(Context context) {
        AppStateStore store = new AppStateStore(context);
        int nightMode = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return store.getThemeMode() + ":" + store.isDynamicColorEnabled() + ":" + nightMode;
    }
}
