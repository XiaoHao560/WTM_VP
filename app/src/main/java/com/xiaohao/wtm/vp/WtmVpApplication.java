package com.xiaohao.wtm.vp;

import android.app.Application;

import com.xiaohao.wtm.vp.manager.ThemeManager;
import com.xiaohao.wtm.vp.utils.LogManager;

/** 应用入口，初始化日志和全局主题配置 */
public class WtmVpApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        LogManager.getInstance(this);
        ThemeManager.applySavedTheme(this);
    }
}
