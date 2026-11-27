package com.xiaohao.wtm.vp.ui.insets;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** 为传统 View 页面统一处理状态栏、导航栏、显示缺口与键盘安全区域 */
public final class WindowInsetsHelper {
    private WindowInsetsHelper() {
    }

    /** 为根布局及指定的顶部、底部区域应用系统 Insets */
    public static void apply(@NonNull View root, @Nullable View topTarget, @Nullable View bottomTarget) {
        final View top = topTarget == null ? root : topTarget;
        final View bottom = bottomTarget == null ? root : bottomTarget;
        final Padding rootPadding = new Padding(root);
        final Padding topPadding = top == root ? rootPadding : new Padding(top);
        final Padding bottomPadding = bottom == root
                ? rootPadding : top == bottom ? topPadding : new Padding(bottom);

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets safeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomInset = Math.max(safeInsets.bottom, imeInsets.bottom);

            // 横屏设备的挖孔和曲面屏安全区域由根布局统一避让
            root.setPadding(rootPadding.left + safeInsets.left,
                    rootPadding.top + (top == root ? safeInsets.top : 0),
                    rootPadding.right + safeInsets.right,
                    rootPadding.bottom + (bottom == root ? bottomInset : 0));

            if (top == bottom && top != root) {
                top.setPadding(topPadding.left, topPadding.top + safeInsets.top,
                        topPadding.right, topPadding.bottom + bottomInset);
            } else {
                if (top != root) {
                    top.setPadding(topPadding.left, topPadding.top + safeInsets.top,
                            topPadding.right, topPadding.bottom);
                }
                if (bottom != root) {
                    bottom.setPadding(bottomPadding.left, bottomPadding.top,
                            bottomPadding.right, bottomPadding.bottom + bottomInset);
                }
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    /** 保存布局声明的原始 Padding，避免 Insets 重复分发时不断累加 */
    private static final class Padding {
        final int left;
        final int top;
        final int right;
        final int bottom;

        Padding(@NonNull View view) {
            left = view.getPaddingLeft();
            top = view.getPaddingTop();
            right = view.getPaddingRight();
            bottom = view.getPaddingBottom();
        }
    }
}
