package com.xiaohao.wtm.vp.service;

import android.os.RemoteException;
import android.os.SystemClock;

import com.xiaohao.wtm.vp.shizuku.IUserService;
import com.xiaohao.wtm.vp.utils.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** 在 Shizuku shell 权限进程中执行游戏目录检测、备份、覆盖和恢复 */
public class UserService extends IUserService.Stub {
    private static final String MANIFEST_NAME = "manifest.json";
    private static final String BACKUP_FILES_NAME = "files";

    public UserService() {
    }

    @Override
    public void initializeLog(String logFilePath) {
        Log.setRemoteLogFile(logFilePath);
        installRemoteCrashHandler();
        Log.i("WTM_VP_UserService", "已连接应用共享日志文件：" + logFilePath);
    }

    /** Shizuku UserService 运行在独立进程，单独记录该进程的未捕获异常 */
    private void installRemoteCrashHandler() {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            String threadName = thread == null ? "Unknown" : thread.getName();
            Log.e("WTM_VP_UserService", "Shizuku UserService 发生未捕获异常，线程="
                    + threadName, error);
            saveRemoteCrashReport(threadName, error);
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        });
    }

    /** 将 Shizuku 特权进程崩溃写入应用共用的崩溃日志目录 */
    private void saveRemoteCrashReport(String threadName, Throwable error) {
        File logFile = Log.getRemoteLogFile();
        if (logFile == null) {
            return;
        }
        File directory = logFile.getParentFile();
        if (directory == null) {
            return;
        }
        String report = "【Shizuku UserService 崩溃】\n"
                + "崩溃时间：" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                .format(new Date()) + "\n"
                + "进程 ID：" + android.os.Process.myPid() + "\n"
                + "线程：" + threadName + "\n"
                + "异常类型：" + error.getClass().getName() + "\n"
                + "异常描述：" + (error.getMessage() == null ? "无" : error.getMessage()) + "\n\n"
                + android.util.Log.getStackTraceString(error) + "\n";
        byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream output = new FileOutputStream(new File(directory, "Crash.log"), true)) {
            output.write(bytes);
            output.getFD().sync();
        } catch (Exception writeError) {
            Log.e("WTM_VP_UserService", "写入特权进程崩溃历史失败", writeError);
        }
        try (FileOutputStream output = new FileOutputStream(
                new File(directory, "crash_report_current.txt"), false)) {
            output.write(bytes);
            output.getFD().sync();
        } catch (Exception writeError) {
            Log.e("WTM_VP_UserService", "写入特权进程崩溃报告失败", writeError);
        }
    }

    @Override
    public int getGameState(String packageName) throws RemoteException {
        if (packageName == null || !packageName.matches("[A-Za-z0-9_.]+")) {
            return -1;
        }
        Process process = null;
        try {
            process = new ProcessBuilder("pidof", packageName).redirectErrorStream(true).start();
            String output = readProcessOutput(process, 3000L);
            if (process.exitValue() == 0 && !output.trim().isEmpty()) {
                return 1;
            }
            if (process.exitValue() == 1 && output.trim().isEmpty()) {
                return getGameStateFromProcessList(packageName);
            }
            Log.w("WTM_VP_UserService", "pidof 返回异常状态，输出=" + output);
            return getGameStateFromProcessList(packageName);
        } catch (Exception e) {
            Log.w("WTM_VP_UserService", "pidof 检测失败，尝试读取进程列表", e);
            return getGameStateFromProcessList(packageName);
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private String readProcessOutput(Process process, long timeoutMs) throws Exception {
        StringBuilder output = new StringBuilder();
        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (output) {
                        output.append(line).append('\n');
                    }
                }
            } catch (IOException e) {
                Log.w("WTM_VP_UserService", "读取进程检测输出失败", e);
            }
        }, "WTM_VP_ProcessReader");
        readerThread.setDaemon(true);
        readerThread.start();
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        boolean finished = false;
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                process.exitValue();
                finished = true;
                break;
            } catch (IllegalThreadStateException ignored) {
                Thread.sleep(20L);
            }
        }
        if (!finished) {
            process.destroy();
            readerThread.join(1000L);
            throw new IOException("进程检测命令执行超时");
        }
        readerThread.join(1000L);
        if (readerThread.isAlive()) {
            process.destroy();
            throw new IOException("进程检测输出读取超时");
        }
        synchronized (output) {
            return output.toString();
        }
    }

    private int getGameStateFromProcessList(String packageName) {
        Process process = null;
        try {
            process = new ProcessBuilder("ps", "-A").redirectErrorStream(true).start();
            String output = readProcessOutput(process, 3000L);
            if (process.exitValue() != 0) {
                Log.w("WTM_VP_UserService", "ps 命令执行失败，输出=" + output);
                return -1;
            }
            for (String line : output.split("\\r?\\n")) {
                String[] columns = line.trim().split("\\s+");
                if (columns.length == 0) {
                    continue;
                }
                String processName = columns[columns.length - 1];
                if (processName.equals(packageName) || processName.startsWith(packageName + ":")) {
                    return 1;
                }
            }
            return 0;
        } catch (Exception e) {
            Log.e("WTM_VP_UserService", "读取进程列表失败", e);
            return -1;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    @Override
    public synchronized String applyVoicePack(String sourceDirectory, String targetDirectory,
                                               String backupDirectory) throws RemoteException {
        try {
            File sourceRoot = new File(sourceDirectory).getCanonicalFile();
            File targetRoot = new File(targetDirectory).getCanonicalFile();
            File backupRoot = new File(backupDirectory).getCanonicalFile();
            if (!sourceRoot.isDirectory()) {
                return "ERROR:SOURCE_DIR_MISSING";
            }
            if (isInside(backupRoot, targetRoot) || isInside(targetRoot, backupRoot)) {
                return "ERROR:BACKUP_PATH_INVALID";
            }

            File manifestFile = new File(backupRoot, MANIFEST_NAME);
            if (manifestFile.exists()) {
                return "ERROR:BACKUP_ALREADY_EXISTS";
            }

            long operationStartedAt = SystemClock.elapsedRealtime();
            Log.i("WTM_VP_UserService", "开始准备语音包文件：" + sourceRoot.getAbsolutePath()
                    + "，目标目录=" + targetRoot.getAbsolutePath());
            List<File> sourceFiles = new ArrayList<>();
            collectBankFiles(sourceRoot, sourceRoot, sourceFiles);
            Log.i("WTM_VP_UserService", "语音包文件扫描完成，文件数=" + sourceFiles.size());
            if (sourceFiles.isEmpty()) {
                return "ERROR:NO_BANK_FILES";
            }
            if (!targetRoot.exists() && !targetRoot.mkdirs()) {
                return "ERROR:TARGET_DIR_CREATE_FAILED";
            }
            if (!backupRoot.exists() && !backupRoot.mkdirs()) {
                return "ERROR:BACKUP_DIR_CREATE_FAILED";
            }

            JSONArray entries = new JSONArray();
            File backupFiles = new File(backupRoot, BACKUP_FILES_NAME);
            if (!backupFiles.exists() && !backupFiles.mkdirs()) {
                return "ERROR:BACKUP_FILES_DIR_CREATE_FAILED";
            }

            // 先备份所有将被覆盖的原始文件，再落盘清单，确保正式覆盖前已有完整恢复依据
            for (File source : sourceFiles) {
                String relativePath = getRelativePath(sourceRoot, source);
                validateRelativePath(relativePath);
                File target = resolveInside(targetRoot, relativePath);
                File originalBackup = resolveInside(backupFiles, relativePath);
                boolean originalExists = target.exists();
                Log.d("WTM_VP_UserService", "开始备份目标文件：" + relativePath
                        + "，原文件存在=" + originalExists + "，新文件大小=" + source.length());
                if (originalExists) {
                    if (!target.isFile()) {
                        throw new IOException("目标路径已被目录占用：" + relativePath);
                    }
                    File parent = originalBackup.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("无法创建备份子目录：" + relativePath);
                    }
                    copyFile(target, originalBackup);
                }
                Log.d("WTM_VP_UserService", "目标文件备份检查完成：" + relativePath
                        + "，原文件大小=" + (originalExists ? target.length() : 0L));
                JSONObject item = new JSONObject();
                item.put("path", relativePath.replace(File.separatorChar, '/'));
                item.put("originalExists", originalExists);
                entries.put(item);
            }

            Log.i("WTM_VP_UserService", "原始游戏文件备份完成，准备写入恢复清单");
            JSONObject manifest = new JSONObject();
            manifest.put("version", 1);
            manifest.put("fileCount", entries.length());
            manifest.put("files", entries);
            writeAtomic(manifestFile, manifest.toString());

            Log.i("WTM_VP_UserService", "恢复清单已写入，开始覆盖游戏目录文件");
            int copiedCount = 0;
            for (File source : sourceFiles) {
                String relativePath = getRelativePath(sourceRoot, source);
                File target = resolveInside(targetRoot, relativePath);
                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("无法创建游戏目录：" + relativePath);
                }
                if (target.exists() && target.isDirectory()) {
                    throw new IOException("目标路径为目录：" + relativePath);
                }
                copyFile(source, target);
                copiedCount++;
                Log.d("WTM_VP_UserService", "已写入游戏文件：" + relativePath
                        + "，进度=" + copiedCount + "/" + sourceFiles.size());
            }
            Log.i("WTM_VP_UserService", "语音包应用完成，文件数=" + copiedCount
                    + "，耗时=" + (SystemClock.elapsedRealtime() - operationStartedAt) + "ms");
            return "OK:" + copiedCount;
        } catch (Exception e) {
            Log.e("WTM_VP_UserService", "应用语音包失败，保留备份以便恢复", e);
            return "ERROR:FILE_OPERATION_FAILED:" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    @Override
    public synchronized boolean restoreVoicePack(String targetDirectory, String backupDirectory)
            throws RemoteException {
        File targetRoot;
        File backupRoot;
        try {
            targetRoot = new File(targetDirectory).getCanonicalFile();
            backupRoot = new File(backupDirectory).getCanonicalFile();
            File manifestFile = new File(backupRoot, MANIFEST_NAME);
            if (!manifestFile.isFile()) {
                return false;
            }

            JSONObject manifest = new JSONObject(readText(manifestFile));
            JSONArray entries = manifest.getJSONArray("files");
            File backupFiles = new File(backupRoot, BACKUP_FILES_NAME);

            // 删除操作开始前先检查所有必需备份，避免缺少备份时进一步破坏现有资源
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.getJSONObject(i);
                String relativePath = item.getString("path");
                validateRelativePath(relativePath);
                if (item.getBoolean("originalExists")) {
                    File backup = resolveInside(backupFiles, relativePath);
                    if (!backup.isFile()) {
                        Log.e("WTM_VP_UserService", "缺少原始备份文件：" + relativePath);
                        return false;
                    }
                }
            }

            // 先删除当前语音包写入的所有文件，再将备份还原到原路径
            for (int i = 0; i < entries.length(); i++) {
                String relativePath = entries.getJSONObject(i).getString("path");
                File target = resolveInside(targetRoot, relativePath);
                File temporary = new File(target.getParentFile(), target.getName() + ".wtmvp_tmp");
                if (temporary.exists() && !temporary.delete()) {
                    Log.e("WTM_VP_UserService", "清理未完成的临时文件失败：" + relativePath);
                    return false;
                }
                if (target.exists()) {
                    if (target.isDirectory() || !target.delete()) {
                        Log.e("WTM_VP_UserService", "删除已应用文件失败：" + relativePath);
                        return false;
                    }
                }
            }

            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.getJSONObject(i);
                if (!item.getBoolean("originalExists")) {
                    continue;
                }
                String relativePath = item.getString("path");
                File backup = resolveInside(backupFiles, relativePath);
                File target = resolveInside(targetRoot, relativePath);
                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    Log.e("WTM_VP_UserService", "恢复时无法创建目录：" + relativePath);
                    return false;
                }
                copyFile(backup, target);
            }

            for (int i = 0; i < entries.length(); i++) {
                File restoredFile = resolveInside(targetRoot, entries.getJSONObject(i).getString("path"));
                pruneEmptyParents(restoredFile.getParentFile(), targetRoot);
            }
            if (manifestFile.exists() && !manifestFile.delete()) {
                Log.e("WTM_VP_UserService", "资源已恢复，但无法删除恢复清单，备份仍然保留");
                return false;
            }
            if (!deleteRecursively(backupRoot)) {
                Log.w("WTM_VP_UserService", "资源已恢复，剩余备份临时文件将在下次操作时清理");
            }
            Log.i("WTM_VP_UserService", "默认语音资源恢复完成，文件数=" + entries.length());
            return true;
        } catch (Exception e) {
            Log.e("WTM_VP_UserService", "恢复默认语音包失败，保留备份", e);
            return false;
        }
    }

    @Override
    public void destroy() {
        Log.i("WTM_VP_UserService", "Shizuku UserService 已停止");
        System.exit(0);
    }

    private String getRelativePath(File root, File file) throws IOException {
        String rootPath = root.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        if (!filePath.startsWith(rootPath + File.separator)) {
            throw new IOException("源文件不在语音包目录内");
        }
        return filePath.substring(rootPath.length() + 1);
    }

    private void collectBankFiles(File root, File current, List<File> result) throws IOException {
        File[] children = current.listFiles();
        if (children == null) {
            throw new IOException("无法读取语音包目录");
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectBankFiles(root, child, result);
            } else if (child.isFile() && child.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".bank")) {
                File canonical = child.getCanonicalFile();
                if (!isInside(canonical, root)) {
                    throw new IOException("语音包包含越界文件");
                }
                result.add(canonical);
            }
        }
    }

    private File resolveInside(File root, String relativePath) throws IOException {
        validateRelativePath(relativePath);
        File result = new File(root, relativePath).getCanonicalFile();
        if (!isInside(result, root)) {
            throw new IOException("文件路径超出指定目录");
        }
        return result;
    }

    private boolean isInside(File child, File root) throws IOException {
        String rootPath = root.getCanonicalPath();
        String childPath = child.getCanonicalPath();
        return childPath.equals(rootPath) || childPath.startsWith(rootPath + File.separator);
    }

    private void validateRelativePath(String path) throws IOException {
        if (path == null || path.isEmpty() || path.startsWith("/") || path.startsWith("\\")
                || path.matches("^[A-Za-z]:.*")) {
            throw new IOException("文件相对路径无效");
        }
        String normalized = path.replace('\\', '/');
        for (String segment : normalized.split("/")) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IOException("文件相对路径包含非法目录");
            }
        }
    }

    private void copyFile(File source, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("无法创建文件目录：" + destination.getPath());
        }
        File temporary = new File(destination.getParentFile(), destination.getName() + ".wtmvp_tmp");
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            output.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) {
            temporary.delete();
            throw new IOException("无法替换目标文件：" + destination.getPath());
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete();
            throw new IOException("无法写入目标文件：" + destination.getPath());
        }
    }

    private void writeAtomic(File destination, String content) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("无法创建清单目录");
        }
        File temporary = new File(parent, destination.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) {
            throw new IOException("无法更新备份清单");
        }
        if (!temporary.renameTo(destination)) {
            throw new IOException("无法保存备份清单");
        }
    }

    private String readText(File file) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                builder.append(new String(buffer, 0, read, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return builder.toString();
    }

    private void pruneEmptyParents(File directory, File root) throws IOException {
        File canonicalRoot = root.getCanonicalFile();
        File current = directory == null ? null : directory.getCanonicalFile();
        while (current != null && !current.equals(canonicalRoot) && isInside(current, canonicalRoot)) {
            File[] children = current.listFiles();
            if (children == null || children.length > 0 || !current.delete()) {
                break;
            }
            current = current.getParentFile();
        }
    }

    private boolean deleteRecursively(File file) {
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
