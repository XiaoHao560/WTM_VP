package com.xiaohao.wtm.vp.ui;

import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.xiaohao.wtm.vp.manager.ThemeManager;
import com.xiaohao.wtm.vp.ui.insets.WindowInsetsHelper;

/** Activity 基类，统一处理动态取色、Edge-to-Edge 和系统栏 */
public abstract class BaseActivity extends AppCompatActivity {
    protected int getToolbarContainerId() {
        return View.NO_ID;
    }

    protected int getBottomInsetContainerId() {
        return View.NO_ID;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeManager.applyDynamicColor(this);
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        updateSystemBarIcons();
    }

    @Override
    public void setContentView(int layoutResID) {
        super.setContentView(layoutResID);
        applyWindowInsets();
    }

    @Override
    public void setContentView(View view) {
        super.setContentView(view);
        applyWindowInsets();
    }

    private void applyWindowInsets() {
        View content = findViewById(android.R.id.content);
        View root = content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0
                ? ((ViewGroup) content).getChildAt(0) : content;
        View toolbar = getToolbarContainerId() == View.NO_ID
                ? null : findViewById(getToolbarContainerId());
        View topTarget = resolveTopTarget(toolbar);
        View bottomTarget = getBottomInsetContainerId() == View.NO_ID
                ? null : findViewById(getBottomInsetContainerId());
        if (root != null) {
            WindowInsetsHelper.apply(root, topTarget, bottomTarget);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSystemBarIcons();
    }

    private View resolveTopTarget(View toolbar) {
        if (toolbar instanceof MaterialToolbar) {
            ViewParent parent = toolbar.getParent();
            if (parent instanceof AppBarLayout) {
                return (View) parent;
            }
        }
        return toolbar;
    }

    private void updateSystemBarIcons() {
        int nightMode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        boolean light = nightMode != android.content.res.Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
    }
}
