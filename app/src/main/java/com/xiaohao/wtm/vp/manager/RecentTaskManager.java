package com.xiaohao.wtm.vp.manager;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import com.xiaohao.wtm.vp.utils.Log;

import java.util.List;

/** 根据用户设置控制应用任务是否显示在系统最近任务列表中 */
public final class RecentTaskManager {
    private static final String TAG = "RecentTaskManager";

    private RecentTaskManager() {
        throw new UnsupportedOperationException("工具类不可实例化");
    }

    /** Activity 恢复前重新应用设置，确保重新启动后仍保持隐藏状态 */
    public static void sync(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return;
        }
        boolean excluded = new AppStateStore(activity).isHideFromRecentsEnabled();
        setExcluded(activity, excluded);
    }

    /** 立即更新当前应用的全部任务，避免不同 Activity 显示状态不一致 */
    public static void setExcluded(Activity activity, boolean excluded) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return;
        }

        ActivityManager activityManager =
                (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
        if (activityManager == null) {
            Log.w(TAG, "无法获取 ActivityManager，未更新最近任务显示状态");
            return;
        }

        try {
            List<ActivityManager.AppTask> tasks = activityManager.getAppTasks();
            for (ActivityManager.AppTask task : tasks) {
                try {
                    task.setExcludeFromRecents(excluded);
                } catch (RuntimeException e) {
                    Log.w(TAG, "更新应用任务的最近任务显示状态失败", e);
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "读取应用任务列表失败", e);
        }
    }
}
