package com.xiaohao.wtm.vp.shizuku;

import com.xiaohao.wtm.vp.shizuku.IUserServiceLogCallback;

/** 定义 Shizuku 特权服务提供的操作接口 */
interface IUserService {
    void initializeLog(IUserServiceLogCallback callback) = 1;
    int getGameState(String packageName) = 2;
    String applyVoicePack(String sourceDirectory, String targetDirectory, String backupDirectory) = 3;
    boolean restoreVoicePack(String targetDirectory, String backupDirectory) = 4;
    void destroy() = 16777114;
}
