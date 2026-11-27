package com.xiaohao.wtm.vp.utils;

import android.content.Context;
import android.widget.Toast;

/** 统一管理应用内提示信息 */
public final class ToastUtils {
    private ToastUtils() {
        throw new UnsupportedOperationException("工具类不可实例化");
    }

    public static void show(Context context, String message) {
        if (context == null || message == null || message.trim().isEmpty()) {
            return;
        }
        Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_SHORT).show();
    }

    public static void showLong(Context context, String message) {
        if (context == null || message == null || message.trim().isEmpty()) {
            return;
        }
        Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
    }
}
