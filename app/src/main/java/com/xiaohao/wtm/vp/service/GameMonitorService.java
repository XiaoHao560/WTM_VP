package com.xiaohao.wtm.vp.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.xiaohao.wtm.vp.R;
import com.xiaohao.wtm.vp.manager.AppStateStore;
import com.xiaohao.wtm.vp.manager.ShizukuManager;
import com.xiaohao.wtm.vp.manager.VoicePackController;
import com.xiaohao.wtm.vp.manager.VoicePackManager;
import com.xiaohao.wtm.vp.ui.MainActivity;
import com.xiaohao.wtm.vp.utils.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** 常驻监控战争雷霆进程，并按用户设置执行自动应用或恢复 */
public class GameMonitorService extends Service {
    private static final String CHANNEL_ID = "wtm_vp_game_monitor";
    private static final int NOTIFICATION_ID = 7101;
    private static final long POLL_INTERVAL_MS = 3000L;
    private static final long EXIT_CONFIRM_MS = 10000L;

    /** 使用透明大图标，避免部分系统界面在通知右侧重复展示应用图标 */
    private static final Bitmap TRANSPARENT_LARGE_ICON =
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean checking = new AtomicBoolean(false);
    private final Runnable pollRunnable = this::pollGameState;
    private final Runnable autoApplyRunnable = this::runDelayedAutoApply;
    private KeepAliveOverlayWindow overlayWindow;
    private boolean foregroundStarted;
    private boolean notificationPermissionWarningLogged;

    private AppStateStore state;
    private ShizukuManager shizuku;
    private Boolean lastGameRunning;
    private long pendingExitSince;
    private volatile boolean operationRunning;

    private final Runnable shizukuStatusListener = () -> {
        if (state != null && shizuku != null) {
            updateNotification();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        // 先立即提升为前台服务，避免初始化 Shizuku 或数据库时超过系统要求的启动时限
        foregroundStarted = startMonitorForeground(buildInitialNotification());
        if (!foregroundStarted) {
            stopSelf();
            return;
        }

        state = new AppStateStore(this);
        if (!state.needsMonitorService()) {
            Log.i("GameMonitorService", "服务恢复时检测到已不需要后台监控，停止空闲服务");
            stopSelf();
            return;
        }

        // 悬浮窗仅作为辅助能力，服务主体运行在独立进程中
        overlayWindow = new KeepAliveOverlayWindow(getApplicationContext());
        shizuku = ShizukuManager.getInstance(this);
        shizuku.addListener(shizukuStatusListener);
        updateNotification();
        Log.i("GameMonitorService", "独立进程中的游戏监控前台服务已启动");
        handler.post(pollRunnable);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!foregroundStarted) {
            Log.w("GameMonitorService", "前台服务通知尚未成功创建，停止本次服务启动");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (state != null && !state.needsMonitorService()) {
            Log.i("GameMonitorService", "收到启动请求，但当前设置不再需要后台监控");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        updateNotification();
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        Log.i("GameMonitorService", "应用任务已从最近任务列表移除，独立进程中的前台监控服务保持运行");
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (shizuku != null) {
            shizuku.removeListener(shizukuStatusListener);
        }
        if (overlayWindow != null) {
            overlayWindow.hide();
            overlayWindow = null;
        }
        executor.shutdownNow();
        Log.i("GameMonitorService", "游戏监控前台服务已停止");
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean startMonitorForeground(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            return true;
        } catch (RuntimeException e) {
            Log.e("GameMonitorService", "注册监控前台服务失败", e);
            return false;
        }
    }

    private Notification buildInitialNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setLargeIcon(TRANSPARENT_LARGE_ICON)
                .setContentTitle(getString(R.string.monitor_notification_title))
                .setContentText(getString(R.string.monitor_starting))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.monitor_notification_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.monitor_notification_channel_description));
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String content = getString(R.string.monitor_starting);
        if (shizuku != null) {
            switch (shizuku.getStatus()) {
                case ShizukuManager.STATUS_NOT_INSTALLED:
                    content = getString(R.string.monitor_shizuku_not_installed);
                    break;
                case ShizukuManager.STATUS_NOT_RUNNING:
                    content = getString(R.string.monitor_shizuku_not_running);
                    break;
                case ShizukuManager.STATUS_NOT_GRANTED:
                    content = getString(R.string.monitor_shizuku_not_granted);
                    break;
                case ShizukuManager.STATUS_CONNECTING:
                    content = getString(R.string.monitor_shizuku_connecting);
                    break;
                case ShizukuManager.STATUS_CONNECTED:
                    content = state.isApplied()
                            ? getString(R.string.monitor_applied, getActivePackName())
                            : getString(R.string.monitor_running);
                    break;
                default:
                    content = getString(R.string.monitor_waiting_shizuku);
                    break;
            }
        }
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setLargeIcon(TRANSPARENT_LARGE_ICON)
                .setContentTitle(getString(R.string.monitor_notification_title))
                .setContentText(content)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }

    private void updateNotification() {
        if (!foregroundStarted) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(this).areNotificationsEnabled()
                && !notificationPermissionWarningLogged) {
            notificationPermissionWarningLogged = true;
            Log.w("GameMonitorService", "通知权限未授予，前台服务仍会运行，但通知可能不会显示在通知抽屉");
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private void pollGameState() {
        if (!checking.compareAndSet(false, true)) {
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    if (!shizuku.isConnected()) {
                        shizuku.refresh();
                        pendingExitSince = 0;
                        return;
                    }
                    boolean running = VoicePackController.isGameRunning(this);
                    handleGameState(running);
                } catch (Exception e) {
                    Log.w("GameMonitorService", "检查战争雷霆进程失败", e);
                    pendingExitSince = 0;
                } finally {
                    checking.set(false);
                    handler.post(this::updateOverlay);
                    if (!state.needsMonitorService()) {
                        stopSelf();
                    } else {
                        updateNotification();
                        handler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            checking.set(false);
            Log.w("GameMonitorService", "监控线程已关闭，忽略本次轮询请求");
        }
    }

    private void handleGameState(boolean running) {
        long now = System.currentTimeMillis();
        if (lastGameRunning == null) {
            lastGameRunning = running;
            if (running) {
                scheduleAutoApply();
            } else if (state.isAutoRestoreEnabled() && state.isApplied()) {
                pendingExitSince = now;
            }
        } else if (running) {
            pendingExitSince = 0;
            if (!lastGameRunning) {
                Log.i("GameMonitorService", "检测到战争雷霆启动");
                scheduleAutoApply();
            }
            lastGameRunning = true;
        } else {
            if (lastGameRunning) {
                Log.i("GameMonitorService", "检测到战争雷霆退出，等待确认后恢复资源");
                pendingExitSince = now;
                handler.removeCallbacks(autoApplyRunnable);
            }
            lastGameRunning = false;
            if (!state.isAutoRestoreEnabled()) {
                pendingExitSince = 0;
            } else if (state.isApplied() && pendingExitSince > 0
                    && now - pendingExitSince >= EXIT_CONFIRM_MS) {
                scheduleAutoRestore();
            }
        }

        if (!running && state.isApplied() && state.isAutoRestoreEnabled() && pendingExitSince == 0) {
            pendingExitSince = now;
        }
    }

    private void scheduleAutoApply() {
        handler.removeCallbacks(autoApplyRunnable);
        if (!state.isAutoApplyEnabled()) {
            return;
        }
        long delay = state.getApplyDelaySeconds() * 1000L;
        Log.i("GameMonitorService", "检测到游戏运行，" + state.getApplyDelaySeconds() + " 秒后尝试自动应用语音包");
        handler.postDelayed(autoApplyRunnable, delay);
        updateNotification();
    }

    private void runDelayedAutoApply() {
        if (operationRunning || !state.isAutoApplyEnabled()) {
            return;
        }
        if (!shizuku.isConnected()) {
            Log.w("GameMonitorService", "自动应用时间已到，但 Shizuku 尚未连接，5 秒后重试");
            handler.postDelayed(autoApplyRunnable, 5000L);
            return;
        }
        executor.execute(() -> {
            if (operationRunning || !state.isAutoApplyEnabled()) {
                return;
            }
            if (!shizuku.isConnected()) {
                handler.postDelayed(autoApplyRunnable, 5000L);
                return;
            }
            operationRunning = true;
            try {
                if (!VoicePackController.isGameRunning(this)) {
                    Log.i("GameMonitorService", "自动应用时间到达，但游戏已退出，取消操作");
                    return;
                }
                String selectedId = state.getSelectedPackId();
                VoicePackManager packManager = new VoicePackManager(this);
                List<VoicePackManager.VoicePack> packs = packManager.getVoicePacks();
                boolean found = false;
                for (VoicePackManager.VoicePack pack : packs) {
                    if (pack.id.equals(selectedId)) {
                        found = true;
                        VoicePackController.apply(this, pack);
                        break;
                    }
                }
                if (!found) {
                    Log.w("GameMonitorService", "自动应用未执行：当前没有有效的已选语音包");
                }
            } catch (Exception e) {
                Log.e("GameMonitorService", "自动应用语音包失败", e);
            } finally {
                operationRunning = false;
                updateNotification();
            }
        });
    }

    private void scheduleAutoRestore() {
        if (operationRunning || !state.isApplied()) {
            return;
        }
        operationRunning = true;
        pendingExitSince = 0;
        executor.execute(() -> {
            try {
                if (!shizuku.isConnected() || VoicePackController.isGameRunning(this)) {
                    return;
                }
                Log.i("GameMonitorService", "游戏退出确认完成，准备在跨进程锁内复核游戏状态并恢复默认语音包");
                VoicePackController.restoreIfGameStopped(this);
            } catch (Exception e) {
                Log.e("GameMonitorService", "退出游戏后自动恢复失败，备份状态继续保留", e);
            } finally {
                operationRunning = false;
                updateNotification();
            }
        });
    }

    private String getActivePackName() {
        String activeId = state.getActivePackId();
        for (VoicePackManager.VoicePack pack : new VoicePackManager(this).getVoicePacks()) {
            if (pack.id.equals(activeId)) {
                return pack.name;
            }
        }
        return activeId;
    }

    private void updateOverlay() {
        if (state == null) {
            Log.w("GameMonitorService", "监控服务状态尚未初始化，跳过悬浮窗更新");
            return;
        }

        if (!state.isKeepAliveOverlayEnabled()) {
            // 隐藏悬浮窗时保留管理器实例，服务可能因其他自动化设置继续运行
            if (overlayWindow != null) {
                overlayWindow.hide();
            }
            return;
        }

        // 防止服务运行期间先关闭再开启悬浮窗时，管理器被意外置空
        if (overlayWindow == null) {
            overlayWindow = new KeepAliveOverlayWindow(getApplicationContext());
            Log.w("GameMonitorService", "悬浮窗管理器未初始化，已重新创建");
        }
        overlayWindow.show();
    }
}
