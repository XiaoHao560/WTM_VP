package com.xiaohao.wtm.vp.manager;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.xiaohao.wtm.vp.service.GameMonitorService;
import com.xiaohao.wtm.vp.utils.Log;

/** 根据自动化和语音包状态启停后台监控前台服务 */
public final class MonitorServiceManager {
    private MonitorServiceManager() {
    }

    public static void sync(Context context) {
        Context appContext = context.getApplicationContext();
        Intent intent = new Intent(appContext, GameMonitorService.class);
        if (new AppStateStore(appContext).needsMonitorService()) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appContext, intent);
                } else {
                    appContext.startService(intent);
                }
            } catch (Exception e) {
                Log.e("MonitorServiceManager", "启动游戏监控服务失败", e);
            }
        } else {
            appContext.stopService(intent);
        }
    }
}
