package com.xiaohao.wtm.vp.utils;

import android.content.Context;
import android.os.Build;

import com.xiaohao.wtm.vp.BuildConfig;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 将应用日志与设备信息打包为可分享的 ZIP 文件 */
public final class LogArchiveUtils {
    private LogArchiveUtils() {
    }

    public static void writeArchive(Context context, OutputStream output) throws IOException {
        File directory = LogManager.getInstance(context).getLogDirectory();
        ZipOutputStream zip = new ZipOutputStream(output);
        addText(zip, "device_info.txt", buildDeviceInfo(context));

        File[] files = directory.listFiles();
        if (files != null) {
            Arrays.sort(files, (left, right) -> left.getName().compareToIgnoreCase(right.getName()));
            byte[] buffer = new byte[16 * 1024];
            for (File file : files) {
                if (!file.isFile() || file.isHidden() || file.length() == 0) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry(file.getName()));
                try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        zip.write(buffer, 0, count);
                    }
                }
                zip.closeEntry();
            }
        }
        zip.finish();
        zip.flush();
    }

    private static void addText(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String buildDeviceInfo(Context context) {
        StringBuilder builder = new StringBuilder();
        builder.append("=== Device ===\n")
                .append("Manufacturer: ").append(Build.MANUFACTURER).append('\n')
                .append("Model: ").append(Build.MODEL).append('\n')
                .append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("Build: ").append(Build.DISPLAY).append('\n')
                .append("ABI: ").append(Build.SUPPORTED_ABIS.length == 0
                        ? "Unknown" : Build.SUPPORTED_ABIS[0]).append("\n\n")
                .append("=== Application ===\n")
                .append("Package: ").append(context.getPackageName()).append('\n')
                .append("Version: ").append(BuildConfig.VERSION_NAME).append('\n')
                .append("Version code: ").append(BuildConfig.VERSION_CODE).append('\n')
                .append("Export time: ").append(new SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(new Date())).append('\n');
        return builder.toString();
    }
}
