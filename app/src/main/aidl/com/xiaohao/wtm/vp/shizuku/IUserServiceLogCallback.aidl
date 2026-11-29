package com.xiaohao.wtm.vp.shizuku;

/** 将 Shizuku UserService 的日志和崩溃报告回传应用进程 */
interface IUserServiceLogCallback {
    void onLog(String level, String tag, String message, String stackTrace);
    void onCrashReport(String report);
}
