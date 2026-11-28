package com.xiaohao.wtm.vp.manager;

import android.content.Context;
import android.os.RemoteException;

import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.shizuku.IUserService;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.LogManager;

import java.io.File;
import java.io.IOException;
import java.io.FileOutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;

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
        try (OperationFileLock ignored = acquireOperationFileLock(context)) {
            applyLocked(context, pack);
        }
    }

    private static void applyLocked(Context context, VoicePackManager.VoicePack pack) throws Exception {
        if (pack == null) {
            throw new IOException("请先选择语音包");
        }
        Log.i("VoicePackController", "准备应用语音包：" + pack.name + "，ID=" + pack.id);
        LogManager.getInstance(context).flushSync();
        ShizukuManager shizuku = ShizukuManager.getInstance(context);
        shizuku.refresh();
        Log.d("VoicePackController", "刷新 Shizuku 状态完成，状态=" + shizuku.getStatus());
        IUserService service = shizuku.getUserService();
        Log.i("VoicePackController", "已取得 Shizuku UserService Binder");
        AppStateStore state = new AppStateStore(context);
        if (!pack.id.equals(state.getSelectedPackId())) {
            throw new IOException(context.getString(R.string.voice_pack_selection_changed));
        }
        VoicePackManager packs = new VoicePackManager(context);
        File sourceDirectory = packs.getPackDirectory(pack.id);
        File backupDirectory = packs.getBackupDirectory();
        File manifest = new File(backupDirectory, "manifest.json");

        Log.d("VoicePackController", "检查上次未完成的文件操作，当前状态=" + state.getOperationState());
        recoverOperationWithoutManifest(state, backupDirectory, manifest, service);

        if (!sourceDirectory.isDirectory()) {
            throw new IOException("所选语音包文件不存在，请重新导入");
        }
        Log.d("VoicePackController", "源语音包目录=" + sourceDirectory.getAbsolutePath()
                + "，目录存在=" + sourceDirectory.isDirectory());
        if (!isGameRunning(context)) {
            throw new IOException("GAME_NOT_RUNNING");
        }
        Log.i("VoicePackController", "已确认游戏进程正在运行");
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
            Log.i("VoicePackController", "检测到已有语音包或备份，开始先恢复原始游戏文件");
            state.beginRestore();
            boolean restored = service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
            if (!restored) {
                state.setOperationState(AppStateStore.OP_RESTORE_FAILED);
                throw new IOException("上一个语音包恢复失败，原始备份仍已保留，请先重试恢复");
            }
            state.markRestored();
            Log.i("VoicePackController", "上一个语音包已恢复，开始准备应用新语音包");
        }

        if (!isGameRunning(context)) {
            throw new IOException("GAME_NOT_RUNNING");
        }
        state.beginApply(pack.id);
        Log.i("VoicePackController", "已持久化 APPLYING 状态，准备调用远程文件操作");
        LogManager.getInstance(context).flushSync();
        // 文件覆盖期间保持监控前台服务运行，降低应用进程被系统清理的概率
        MonitorServiceManager.sync(context);
        String result;
        try {
            result = service.applyVoicePack(sourceDirectory.getAbsolutePath(),
                    GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
        } catch (Exception remoteError) {
            Log.e("VoicePackController", "调用 Shizuku UserService 应用语音包时发生异常", remoteError);
            throw remoteError;
        }
        Log.i("VoicePackController", "Shizuku UserService 返回应用结果：" + result);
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
        Log.i("VoicePackController", "语音包应用状态已持久化为 APPLIED：" + pack.name + "，" + result);
    }

    public static synchronized void restore(Context context) throws Exception {
        try (OperationFileLock ignored = acquireOperationFileLock(context)) {
            restoreLocked(context);
        }
    }

    public static synchronized boolean restoreIfGameStopped(Context context) throws Exception {
        try (OperationFileLock ignored = acquireOperationFileLock(context)) {
            if (isGameRunning(context)) {
                Log.i("VoicePackController", "取得文件操作锁后发现游戏仍在运行，取消自动恢复");
                return false;
            }
            restoreLocked(context);
            return true;
        }
    }

    private static void restoreLocked(Context context) throws Exception {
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

    /** 主进程与监控进程使用同一个文件锁，避免同时覆盖或恢复游戏资源 */
    private static OperationFileLock acquireOperationFileLock(Context context) throws IOException {
        File lockFile = new File(context.getFilesDir(), "voice_pack_operation.lock");
        FileOutputStream output;
        try {
            output = new FileOutputStream(lockFile, true);
        } catch (IOException error) {
            throw new IOException(context.getString(R.string.voice_pack_operation_lock_failed), error);
        }
        try {
            FileChannel channel = output.getChannel();
            Log.i("VoicePackController", "等待跨进程语音包文件操作锁");
            FileLock lock = channel.lock();
            Log.i("VoicePackController", "已取得跨进程语音包文件操作锁");
            return new OperationFileLock(output, lock);
        } catch (Exception error) {
            try {
                output.close();
            } catch (IOException closeError) {
                error.addSuppressed(closeError);
            }
            if (error instanceof IOException) {
                throw (IOException) error;
            }
            throw new IOException(context.getString(R.string.voice_pack_operation_lock_failed), error);
        }
    }

    /** 持有锁文件描述符直到文件操作完成，防止锁提前释放 */
    private static final class OperationFileLock implements AutoCloseable {
        private final FileOutputStream output;
        private final FileLock lock;

        OperationFileLock(FileOutputStream output, FileLock lock) {
            this.output = output;
            this.lock = lock;
        }

        @Override
        public void close() throws IOException {
            try {
                lock.release();
            } finally {
                output.close();
            }
        }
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
            Log.w("VoicePackController", "发现未完成操作且恢复清单缺失，尝试确认远程文件操作是否仍在执行");
            boolean restored = service.restoreVoicePack(GAME_SOUND_DIRECTORY, backupDirectory.getAbsolutePath());
            Log.i("VoicePackController", "中断操作恢复检查结果=" + restored
                    + "，清单是否存在=" + manifest.isFile());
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
        LogManager.getInstance().flushSync();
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
