package com.xiaohao.wtm.vp.service;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import com.xiaohao.wtm.vp.utils.Log;

/** 通过极小透明悬浮窗提供可选的后台保活辅助 */
final class KeepAliveOverlayWindow {
    private final Context context;
    private View overlayView;
    private WindowManager windowManager;

    KeepAliveOverlayWindow(Context context) {
        this.context = context.getApplicationContext();
    }

    void show() {
        if (overlayView != null || (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context))) {
            return;
        }
        try {
            windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            View view = new View(context);
            view.setAlpha(0.01f);
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    1,
                    1,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = 0;
            params.y = 0;
            windowManager.addView(view, params);
            overlayView = view;
            Log.i("KeepAliveOverlay", "透明悬浮窗已启用");
        } catch (Exception e) {
            Log.w("KeepAliveOverlay", "创建透明悬浮窗失败", e);
            hide();
        }
    }

    void hide() {
        if (overlayView == null || windowManager == null) {
            return;
        }
        try {
            windowManager.removeView(overlayView);
        } catch (Exception e) {
            Log.w("KeepAliveOverlay", "移除透明悬浮窗失败", e);
        }
        overlayView = null;
        windowManager = null;
    }
}
