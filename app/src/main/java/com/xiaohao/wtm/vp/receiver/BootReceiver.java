package com.xiaohao.wtm.vp.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.xiaohao.wtm.vp.manager.MonitorServiceManager;
import com.xiaohao.wtm.vp.utils.Log;

/** 设备启动后根据已保存的自动化状态重新启动游戏监控 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i("BootReceiver", "收到设备启动广播，检查是否需要恢复监控服务");
            MonitorServiceManager.sync(context);
        }
    }
}
