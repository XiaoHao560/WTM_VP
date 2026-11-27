package com.xiaohao.wtm.vp.shizuku;

interface IUserService {
    void initializeLog(String logFilePath) = 1;
    int getGameState(String packageName) = 2;
    String applyVoicePack(String sourceDirectory, String targetDirectory, String backupDirectory) = 3;
    boolean restoreVoicePack(String targetDirectory, String backupDirectory) = 4;
    void destroy() = 16777114;
}
