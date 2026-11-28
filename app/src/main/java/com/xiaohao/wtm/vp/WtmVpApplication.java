package com.xiaohao.wtm.vp;

import android.app.Application;
import android.os.Build;

import com.xiaohao.wtm.vp.manager.ThemeManager;
import com.xiaohao.wtm.vp.utils.CrashHandler;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.LogManager;
import com.xiaohao.wtm.vp.utils.LogcatRecorder;

import java.io.FileInputStream;

/** 应用入口，初始化主题、应用日志、Logcat 采集与崩溃捕获 */
public class WtmVpApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        String processName = getCurrentProcessName();
        if (processName.equals(getPackageName() + ":crash")) {
            // 崩溃页面进程需要读取主进程日志并应用相同主题
            LogManager.getInstance(this);
            CrashHandler.getInstance().init(this);
            LogcatRecorder.getInstance().init(this);
            ThemeManager.applySavedTheme(this);
            ThemeManager.applyDynamicColorsToActivities(this);
            Log.i("WtmVpApplication", "崩溃信息进程初始化完成，独立崩溃捕获与 Logcat 采集已启动");
            return;
        }

        if (processName.equals(getPackageName() + ":monitor")) {
            // 监控进程独立初始化应用日志和崩溃捕获，不重复启动 Logcat 采集器
            LogManager.getInstance(this);
            CrashHandler.getInstance().init(this);
            Log.i("WtmVpApplication", "后台监控进程初始化完成");
            return;
        }

        if (!getPackageName().equals(processName)) {
            return;
        }

        LogManager.getInstance(this);
        CrashHandler.getInstance().init(this);
        LogcatRecorder.getInstance().init(this);
        CrashHandler.getInstance().capturePreviousProcessExit(this);
        ThemeManager.applySavedTheme(this);
        ThemeManager.applyDynamicColorsToActivities(this);
        Log.i("WtmVpApplication", "应用初始化完成，Logcat 采集与历史进程退出诊断已启动");
    }

    /** 获取当前进程名称，区分主界面、后台监控和崩溃信息进程 */
    private String getCurrentProcessName() {
        if (Build.VERSION.SDK_INT >= 28) {
            return Application.getProcessName();
        }
        try (FileInputStream input = new FileInputStream("/proc/self/cmdline")) {
            byte[] buffer = new byte[256];
            int length = input.read(buffer);
            if (length > 0) {
                return new String(buffer, 0, length, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("\u0000", "");
            }
        } catch (Exception ignored) {
        }
        return getPackageName();
    }
}
