package com.xiaohao.wtm.vp.manager;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.xiaohao.wtm.vp.service.GameMonitorService;
import com.xiaohao.wtm.vp.utils.Log;

/** 根据自动化和语音包状态同步独立进程中的后台监控前台服务 */
public final class MonitorServiceManager {
    private MonitorServiceManager() {
    }

    public static void sync(Context context) {
        Context appContext = context.getApplicationContext();
        try {
            AppStateStore state = new AppStateStore(appContext);
            Intent intent = new Intent(appContext, GameMonitorService.class);
            boolean shouldRun = state.needsMonitorService();
            Log.i("MonitorServiceManager", "同步后台监控服务，是否需要运行=" + shouldRun);

            if (!shouldRun) {
                boolean stopped = appContext.stopService(intent);
                Log.i("MonitorServiceManager", "后台监控服务无需运行，停止请求结果=" + stopped);
                return;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(appContext, intent);
            } else {
                appContext.startService(intent);
            }
            Log.i("MonitorServiceManager", "已提交后台监控前台服务启动请求");
        } catch (Exception e) {
            Log.e("MonitorServiceManager", "同步游戏监控服务失败", e);
        }
    }
}
