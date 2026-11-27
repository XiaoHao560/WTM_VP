package com.xiaohao.wtm.vp.manager;

import android.app.Activity;
import android.content.Context;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;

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

    public static void applyDynamicColor(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && new AppStateStore(activity).isDynamicColorEnabled()) {
            DynamicColors.applyToActivityIfAvailable(activity);
        }
    }
}
