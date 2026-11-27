package com.xiaohao.wtm.vp.manager;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.xiaohao.wtm.vp.utils.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 负责语音包 ZIP 导入、目录管理和语音包信息持久化 */
public class VoicePackManager {
    private static final String TAG = "VoicePackManager";
    private static final String PREFS = "wtm_vp_voicepacks";
    private static final String KEY_PACKS = "packs_json";
    private static final long MAX_ARCHIVE_SIZE = 1024L * 1024L * 1024L;
    private static final long MAX_ENTRY_SIZE = 512L * 1024L * 1024L;
    private static final long MAX_TOTAL_SIZE = 2L * 1024L * 1024L * 1024L;
    private static final int MAX_ENTRY_COUNT = 10000;

    private final Context context;

    public VoicePackManager(Context context) {
        this.context = context.getApplicationContext();
    }

    /** 语音包元信息 */
    public static class VoicePack {
        public final String id;
        public final String name;
        public final int fileCount;
        public final long totalSize;
        public final long importedAt;

        public VoicePack(String id, String name, int fileCount, long totalSize, long importedAt) {
            this.id = id;
            this.name = name;
            this.fileCount = fileCount;
            this.totalSize = totalSize;
            this.importedAt = importedAt;
        }
    }

    /** 暂存已解压的语音包，等待用户确认名称 */
    public static class PreparedPack {
        public final String id;
        public final String suggestedName;
        public final File directory;
        public final int fileCount;
        public final long totalSize;

        PreparedPack(String id, String suggestedName, File directory, int fileCount, long totalSize) {
            this.id = id;
            this.suggestedName = suggestedName;
            this.directory = directory;
            this.fileCount = fileCount;
            this.totalSize = totalSize;
        }
    }

    public File getVoicePacksDirectory() throws IOException {
        File base = getAppFilesDirectory();
        File directory = new File(base, "voicepacks");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("无法创建语音包目录");
        }
        return directory;
    }

    public File getPackDirectory(String packId) throws IOException {
        if (packId == null || !packId.matches("[0-9a-fA-F-]{36}")) {
            throw new IOException("语音包标识无效");
        }
        return new File(getVoicePacksDirectory(), packId);
    }

    public File getBackupDirectory() throws IOException {
        File directory = new File(getAppFilesDirectory(), "backup");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("无法创建备份目录");
        }
        return directory;
    }

    public File getAppFilesDirectory() throws IOException {
        File directory = context.getExternalFilesDir(null);
        if (directory == null) {
            throw new IOException("外部存储不可用，无法创建 Shizuku 可访问的语音包目录");
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("无法访问应用数据目录");
        }
        return directory.getCanonicalFile();
    }

    /** 先安全解压 ZIP，仅保留 .bank 文件，并自动移除统一的 ZIP 最外层目录 */
    public PreparedPack prepareImport(Uri uri) throws IOException {
        String archiveName = queryDisplayName(uri);
        String suggestedName = removeZipExtension(archiveName);
        String id = UUID.randomUUID().toString();
        File tempRoot = new File(getAppFilesDirectory(), "tmp/import_" + id);
        File outputDirectory = new File(tempRoot, "payload");
        if (!outputDirectory.mkdirs()) {
            throw new IOException("无法创建临时解压目录");
        }
        File archive = new File(tempRoot, "source.zip");
        boolean success = false;
        long totalSize = 0;
        int fileCount = 0;

        try {
            copyUriToFile(uri, archive);
            try (ZipFile zipFile = new ZipFile(archive)) {
                List<ZipEntry> bankEntries = new ArrayList<>();
                Enumeration<? extends ZipEntry> enumeration = zipFile.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String safePath = normalizeZipPath(entry.getName());
                    if (safePath == null || !safePath.toLowerCase(Locale.ROOT).endsWith(".bank")) {
                        continue;
                    }
                    if (entry.getSize() > MAX_ENTRY_SIZE) {
                        throw new IOException("语音包中存在过大的 bank 文件");
                    }
                    bankEntries.add(entry);
                    if (bankEntries.size() > MAX_ENTRY_COUNT) {
                        throw new IOException("语音包中的 bank 文件数量超过限制");
                    }
                }

                if (bankEntries.isEmpty()) {
                    throw new IOException("ZIP 中没有找到 .bank 语音资源文件");
                }

                String wrapperDirectory = findCommonWrapperDirectory(bankEntries, suggestedName);
                java.util.HashSet<String> extractedPaths = new java.util.HashSet<>();
                for (ZipEntry entry : bankEntries) {
                    String originalPath = normalizeZipPath(entry.getName());
                    String relativePath = wrapperDirectory == null
                            ? originalPath
                            : originalPath.substring(wrapperDirectory.length() + 1);
                    if (relativePath.isEmpty()) {
                        continue;
                    }
                    if (!extractedPaths.add(relativePath)) {
                        throw new IOException("ZIP 中存在重复的 bank 文件路径");
                    }
                    File destination = resolveInside(outputDirectory, relativePath);
                    File parent = destination.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("无法创建语音包子目录");
                    }
                    long copied = copyEntry(zipFile, entry, destination);
                    totalSize += copied;
                    fileCount++;
                    if (totalSize > MAX_TOTAL_SIZE) {
                        throw new IOException("语音包解压后超过 2 GB，已取消导入");
                    }
                }
            }
            if (fileCount == 0) {
                throw new IOException("没有可导入的 .bank 文件");
            }
            success = true;
            Log.i(TAG, "ZIP 解压完成，文件数=" + fileCount + "，大小=" + totalSize
                    + "，外层目录=" + suggestedName);
            return new PreparedPack(id, suggestedName, outputDirectory, fileCount, totalSize);
        } finally {
            if (archive.exists() && !archive.delete()) {
                Log.w(TAG, "删除临时 ZIP 失败：" + archive.getAbsolutePath());
            }
            if (!success) {
                deleteRecursively(tempRoot);
            }
        }
    }

    /** 用户确认命名后，将暂存目录移动到正式语音包目录并写入列表 */
    public VoicePack finalizeImport(PreparedPack prepared, String name) throws IOException {
        String safeName = name == null ? "" : name.trim();
        if (safeName.isEmpty()) {
            safeName = prepared.suggestedName;
        }
        if (safeName.isEmpty()) {
            throw new IOException("语音包名称不能为空");
        }
        File packsDirectory = getVoicePacksDirectory();
        File destination = new File(packsDirectory, prepared.id);
        if (destination.exists()) {
            throw new IOException("语音包目录已存在");
        }
        try {
            if (!prepared.directory.renameTo(destination)) {
                copyDirectory(prepared.directory, destination);
                deleteRecursively(prepared.directory);
            }
            deleteRecursively(prepared.directory.getParentFile());
        } catch (IOException e) {
            deleteRecursively(destination);
            throw e;
        }

        VoicePack pack = new VoicePack(prepared.id, safeName, prepared.fileCount,
                prepared.totalSize, System.currentTimeMillis());
        List<VoicePack> packs = getVoicePacks();
        packs.add(pack);
        saveVoicePacks(packs);
        Log.i(TAG, "已导入语音包：" + safeName + "，ID=" + prepared.id);
        return pack;
    }

    public void discardPreparedPack(PreparedPack prepared) {
        if (prepared != null) {
            deleteRecursively(prepared.directory.getParentFile());
        }
    }

    public List<VoicePack> getVoicePacks() {
        List<VoicePack> result = new ArrayList<>();
        String json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PACKS, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                VoicePack pack = new VoicePack(item.getString("id"), item.getString("name"),
                        item.optInt("fileCount"), item.optLong("totalSize"), item.optLong("importedAt"));
                if (pack.id.matches("[0-9a-fA-F-]{36}")
                        && new File(getVoicePacksDirectory(), pack.id).isDirectory()) {
                    result.add(pack);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "读取语音包列表失败", e);
        }
        return result;
    }

    public void deletePack(String packId) throws IOException {
        File directory = getPackDirectory(packId);
        if (directory.exists() && !deleteRecursively(directory)) {
            throw new IOException("删除语音包文件失败");
        }
        List<VoicePack> packs = getVoicePacks();
        List<VoicePack> retained = new ArrayList<>();
        for (VoicePack pack : packs) {
            if (!pack.id.equals(packId)) {
                retained.add(pack);
            }
        }
        saveVoicePacks(retained);
    }

    private void saveVoicePacks(List<VoicePack> packs) {
        JSONArray array = new JSONArray();
        for (VoicePack pack : packs) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", pack.id);
                item.put("name", pack.name);
                item.put("fileCount", pack.fileCount);
                item.put("totalSize", pack.totalSize);
                item.put("importedAt", pack.importedAt);
            } catch (JSONException ignored) {
            }
            array.put(item);
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PACKS, array.toString()).apply();
    }

    private String queryDisplayName(Uri uri) {
        String name = null;
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    name = cursor.getString(index);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "读取 ZIP 文件名失败", e);
        }
        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment();
        }
        return name == null ? "VoicePack" : name;
    }

    private String removeZipExtension(String name) {
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            return name.substring(0, name.length() - 4);
        }
        return name;
    }

    private void copyUriToFile(Uri uri, File destination) throws IOException {
        long total = 0;
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(destination)) {
            if (input == null) {
                throw new IOException("无法读取所选 ZIP 文件");
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_ARCHIVE_SIZE) {
                    throw new IOException("ZIP 文件超过 1 GB，已取消导入");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
        }
    }

    private String normalizeZipPath(String original) {
        if (original == null) {
            return null;
        }
        String path = original.replace('\\', '/');
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        if (path.isEmpty() || path.length() > 4096 || path.startsWith("/") || path.indexOf('\0') >= 0
                || (path.length() > 1 && path.charAt(1) == ':')) {
            return null;
        }
        String[] segments = path.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return null;
            }
        }
        return path;
    }

    private String findCommonWrapperDirectory(List<ZipEntry> entries, String archiveName) {
        String root = null;
        for (ZipEntry entry : entries) {
            String path = normalizeZipPath(entry.getName());
            if (path == null) {
                return null;
            }
            int separator = path.indexOf('/');
            if (separator <= 0 || separator == path.length() - 1) {
                return null;
            }
            String first = path.substring(0, separator);
            if (root == null) {
                root = first;
            } else if (!root.equals(first)) {
                return null;
            }
        }
        if (root != null && (root.equals(archiveName) || "sound".equalsIgnoreCase(root))) {
            return root;
        }
        return null;
    }

    private long copyEntry(ZipFile zipFile, ZipEntry entry, File destination) throws IOException {
        long count = 0;
        try (InputStream input = zipFile.getInputStream(entry);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                count += read;
                if (count > MAX_ENTRY_SIZE) {
                    throw new IOException("单个 bank 文件超过 512 MB");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
        }
        return count;
    }

    private File resolveInside(File root, String relativePath) throws IOException {
        File result = new File(root, relativePath).getCanonicalFile();
        String rootPath = root.getCanonicalPath() + File.separator;
        if (!result.getPath().startsWith(rootPath)) {
            throw new IOException("检测到不安全的 ZIP 文件路径");
        }
        return result;
    }

    private void copyDirectory(File source, File destination) throws IOException {
        if (!destination.mkdirs() && !destination.isDirectory()) {
            throw new IOException("无法创建语音包目录");
        }
        File[] children = source.listFiles();
        if (children == null) {
            throw new IOException("读取临时语音包目录失败");
        }
        for (File child : children) {
            File target = new File(destination, child.getName());
            if (child.isDirectory()) {
                copyDirectory(child, target);
            } else {
                try (FileInputStream input = new FileInputStream(child);
                     FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        output.write(buffer, 0, read);
                    }
                }
            }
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
