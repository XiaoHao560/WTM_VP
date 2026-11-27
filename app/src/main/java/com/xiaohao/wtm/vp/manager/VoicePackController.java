package com.xiaohao.wtm.vp.manager;

import android.content.Context;
import android.os.RemoteException;

import com.xiaohao.wtm.vp.shizuku.IUserService;
import com.xiaohao.wtm.vp.utils.Log;

import java.io.File;
import java.io.IOException;

/** 协调语音包切换、备份恢复与应用状态持久化 */
public final class VoicePackController {
    public static final String GAME_PACKAGE = "com.gaijingames.wtm";
    public static final String GAME_SOUND_DIRECTORY = "/storage/emulated/0/Android/data/com.gaijingames.wtm/files/sound";

    private VoicePackController() {
    }

    public static boolean isGameRunning(Context context) throws RemoteException, IOException {
        ShizukuManager manager = ShizukuManager.getInstance(context);
        int result = manager.getUserService().getGameState(GAME_PACKAGE);
        if (result < 0) {
            throw new IOException("GAME_STATE_UNKNOWN");
        }
        return result == 1;
    }

    public static synchronized void apply(Context context, VoicePackManager.VoicePack pack) throws Exception {
        if (pack == null) {
            throw new IOException("请先选择语音包");
        }
        ShizukuManager shizuku = ShizukuManager.getInstance(context);
        shizuku.refresh();
        IUserService service = shizuku.getUserService();
        AppStateStore state = new AppStateStore(context);
        VoicePackManager packs = new VoicePackManager(context);
        File sourceDirectory = packs.getPackDirectory(pack.id);
        File backupDirectory = packs.getBackupDirectory();
        File manifest = new File(backupDirectory, "manifest.json");

        recoverOperationWithoutManifest(state, backupDirectory, manifest, service);

        if (!sourceDirectory.isDirectory()) {
            throw new IOException("所选语音包文件不存在，请重新导入");
        }
        if (!isGameRunning(context)) {
            throw new IOException("GAME_NOT_RUNNING");
        }
        if (state.isApplied() && !manifest.isFile()) {
            throw new IOException("应用状态显示语音包已应用，但原始备份清单缺失，请勿继续覆盖游戏文件");
        }
        if (state.isApplied() && pack.id.equals(state.getActivePackId())
                && AppStateStore.OP_APPLIED.equals(state.getOperationState())) {
            Log.i("VoicePackController", "当前语音包已经应用，无需重复操作");
            return;
        }

        // 切换语音包前必须先删除上一语音包写入的文件，再从备份恢复原始文件
        if (state.isApplied() || manifest.exists()) {
            state.beginRestore();
            boolean restored = service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
            if (!restored) {
                state.setOperationState(AppStateStore.OP_RESTORE_FAILED);
                throw new IOException("上一个语音包恢复失败，原始备份仍已保留，请先重试恢复");
            }
            state.markRestored();
        }

        if (!isGameRunning(context)) {
            throw new IOException("GAME_NOT_RUNNING");
        }
        state.beginApply(pack.id);
        // 文件覆盖期间保持监控前台服务运行，降低应用进程被系统清理的概率
        MonitorServiceManager.sync(context);
        String result = service.applyVoicePack(sourceDirectory.getAbsolutePath(),
                GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
        if (result == null || !result.startsWith("OK:")) {
            Log.e("VoicePackController", "语音包应用失败：" + result);
            // 文件覆盖中途失败时，使用已写入的清单尝试回滚
            if (manifest.isFile()) {
                state.beginRestore();
                boolean restored = service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
                if (restored) {
                    state.markRestored();
                } else {
                    state.markInterruptedApply(pack.id);
                }
            } else {
                state.markRestored();
            }
            throw new IOException(result == null ? "VOICE_PACK_APPLY_FAILED" : result);
        }

        state.markApplied(pack.id);
        Log.i("VoicePackController", "语音包应用成功：" + pack.name + "，" + result);
    }

    public static synchronized void restore(Context context) throws Exception {
        ShizukuManager shizuku = ShizukuManager.getInstance(context);
        shizuku.refresh();
        IUserService service = shizuku.getUserService();
        AppStateStore state = new AppStateStore(context);
        File backupDirectory = new VoicePackManager(context).getBackupDirectory();
        File manifest = new File(backupDirectory, "manifest.json");

        if (!manifest.isFile()) {
            if (recoverOperationWithoutManifest(state, backupDirectory, manifest, service)) {
                return;
            }
            throw new IOException("找不到恢复清单，无法安全恢复游戏资源，请勿删除应用数据");
        }

        state.beginRestore();
        boolean restored = service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
        if (!restored) {
            state.setOperationState(AppStateStore.OP_RESTORE_FAILED);
            throw new IOException("恢复失败，备份文件已保留，请检查 Shizuku 授权和游戏目录访问权限后重试");
        }
        state.markRestored();
        Log.i("VoicePackController", "已恢复默认语音包");
    }

    private static boolean recoverOperationWithoutManifest(AppStateStore state, File backupDirectory,
                                                              File manifest, IUserService service) throws Exception {
        if (manifest.isFile()) {
            return false;
        }
        String operation = state.getOperationState();
        boolean interruptedRemoteOperation = AppStateStore.OP_APPLYING.equals(operation)
                || AppStateStore.OP_RESTORING.equals(operation);
        if (interruptedRemoteOperation) {
            // UserService 的文件方法使用同步锁，这次恢复调用会等待上一次远程复制操作完全退出
            service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
            if (manifest.isFile()) {
                return false;
            }
        } else if (state.isApplied() || !AppStateStore.OP_IDLE.equals(operation)) {
            return false;
        }

        // APPLYING 阶段尚未写入清单时不会覆盖游戏文件；RESTORING 阶段清单消失表示远程恢复已完成
        if (!deleteRecursively(backupDirectory)) {
            throw new IOException("清理未完成的备份目录失败");
        }
        state.markRestored();
        Log.i("VoicePackController", "检测到上次操作已在清单生成前或恢复完成后中断，已校正应用状态");
        return true;
    }

    public static boolean hasBackup(Context context) {
        try {
            return new File(new VoicePackManager(context).getBackupDirectory(), "manifest.json").isFile();
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!deleteRecursively(child)) {
                    return false;
                }
            }
        }
        return file.delete();
    }
}
