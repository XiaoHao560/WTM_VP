package com.xiaohao.wtm.vp.manager;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import com.xiaohao.wtm.vp.BuildConfig;
import com.xiaohao.wtm.vp.service.UserService;
import com.xiaohao.wtm.vp.shizuku.IUserService;
import com.xiaohao.wtm.vp.shizuku.IUserServiceLogCallback;
import com.xiaohao.wtm.vp.utils.Log;
import com.xiaohao.wtm.vp.utils.LogManager;

import java.util.concurrent.CopyOnWriteArrayList;

import rikka.shizuku.Shizuku;

/** 管理 Shizuku Binder、授权状态和特权 UserService 连接 */
public final class ShizukuManager {
    public static final int REQUEST_CODE = 2001;
    public static final int STATUS_NOT_INSTALLED = 0;
    public static final int STATUS_NOT_RUNNING = 1;
    public static final int STATUS_NOT_GRANTED = 2;
    public static final int STATUS_CONNECTING = 3;
    public static final int STATUS_CONNECTED = 4;

    private static volatile ShizukuManager instance;
    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile IUserService userService;
    private final IUserServiceLogCallback userServiceLogCallback = new IUserServiceLogCallback.Stub() {
        @Override
        public void onLog(String level, String tag, String message, String stackTrace) {
            try {
                LogManager.getInstance().appendRemote(level, tag, message, stackTrace);
            } catch (RuntimeException e) {
                // 回调自身异常时只写入 Logcat，避免再次调用同一个日志回调
                android.util.Log.e("WTM_VP", "接收 Shizuku UserService 日志失败", e);
            }
        }

        @Override
        public void onCrashReport(String report) {
            try {
                LogManager.getInstance().writeRemoteCrashReport(report);
            } catch (RuntimeException e) {
                // 回调自身异常时只写入 Logcat，避免再次调用同一个日志回调
                android.util.Log.e("WTM_VP", "接收 Shizuku UserService 崩溃报告失败", e);
            }
        }
    };
    private volatile int status = STATUS_NOT_RUNNING;
    private volatile boolean binding;
    private boolean initialized;
    private Shizuku.UserServiceArgs userServiceArgs;
    private final Runnable bindingTimeout = () -> {
        if (binding) {
            binding = false;
            userService = null;
            setStatus(STATUS_NOT_RUNNING);
            Log.w("ShizukuManager", "Shizuku UserService 连接超时，可稍后重试");
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = this::onBinderReceived;
    private final Shizuku.OnBinderDeadListener binderDeadListener = this::onBinderDead;
    private final Shizuku.OnRequestPermissionResultListener permissionResultListener = (requestCode, grantResult) -> {
        if (requestCode == REQUEST_CODE) {
            Log.i("ShizukuManager", grantResult == PackageManager.PERMISSION_GRANTED
                    ? "Shizuku 授权成功" : "Shizuku 授权被拒绝");
            refresh();
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            mainHandler.removeCallbacks(bindingTimeout);
            userService = IUserService.Stub.asInterface(service);
            binding = false;
            try {
                userService.initializeLog(userServiceLogCallback);
            } catch (Throwable e) {
                Log.w("ShizukuManager", "配置 Shizuku UserService 日志回调失败", e);
            }
            setStatus(STATUS_CONNECTED);
            Log.i("ShizukuManager", "Shizuku UserService 连接成功，UID=" + safeGetUid());
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mainHandler.removeCallbacks(bindingTimeout);
            userService = null;
            binding = false;
            Log.w("ShizukuManager", "Shizuku UserService 连接断开");
            mainHandler.postDelayed(ShizukuManager.this::refresh, 1000L);
        }

        @Override
        public void onBindingDied(ComponentName name) {
            mainHandler.removeCallbacks(bindingTimeout);
            userService = null;
            binding = false;
            setStatus(STATUS_NOT_RUNNING);
            Log.w("ShizukuManager", "Shizuku UserService 绑定已失效");
        }

        @Override
        public void onNullBinding(ComponentName name) {
            mainHandler.removeCallbacks(bindingTimeout);
            userService = null;
            binding = false;
            setStatus(STATUS_NOT_RUNNING);
            Log.w("ShizukuManager", "Shizuku UserService 返回空连接");
        }
    };

    private ShizukuManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public static ShizukuManager getInstance(Context context) {
        if (instance == null) {
            synchronized (ShizukuManager.class) {
                if (instance == null) {
                    instance = new ShizukuManager(context);
                }
            }
        }
        instance.initialize();
        return instance;
    }

    private synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
            Shizuku.addRequestPermissionResultListener(permissionResultListener);
            refresh();
        } catch (Throwable e) {
            Log.e("ShizukuManager", "初始化 Shizuku API 失败", e);
            setStatus(isShizukuInstalled() ? STATUS_NOT_RUNNING : STATUS_NOT_INSTALLED);
        }
    }

    public void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public int getStatus() {
        return status;
    }

    public boolean isPermissionGranted() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isConnected() {
        IUserService service = userService;
        return service != null && Shizuku.pingBinder() && service.asBinder().isBinderAlive();
    }

    public IUserService getUserService() {
        if (!isConnected()) {
            throw new IllegalStateException("Shizuku 特权服务尚未连接");
        }
        return userService;
    }

    public void refresh() {
        if (!Shizuku.pingBinder()) {
            userService = null;
            binding = false;
            setStatus(isShizukuInstalled() ? STATUS_NOT_RUNNING : STATUS_NOT_INSTALLED);
            return;
        }
        try {
            if (Shizuku.isPreV11()) {
                userService = null;
                setStatus(STATUS_NOT_RUNNING);
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                userService = null;
                binding = false;
                setStatus(STATUS_NOT_GRANTED);
                return;
            }
            if (userService != null && userService.asBinder().isBinderAlive()) {
                setStatus(STATUS_CONNECTED);
                return;
            }
            bindUserService();
        } catch (Throwable e) {
            Log.w("ShizukuManager", "刷新 Shizuku 状态失败", e);
            userService = null;
            setStatus(STATUS_NOT_RUNNING);
        }
    }

    public void requestPermission() {
        if (!Shizuku.pingBinder()) {
            refresh();
            return;
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refresh();
            } else {
                Shizuku.requestPermission(REQUEST_CODE);
            }
        } catch (Throwable e) {
            Log.e("ShizukuManager", "请求 Shizuku 授权失败", e);
            refresh();
        }
    }

    private void bindUserService() {
        if (binding || !Shizuku.pingBinder() || !isPermissionGranted()) {
            return;
        }
        binding = true;
        setStatus(STATUS_CONNECTING);
        userServiceArgs = new Shizuku.UserServiceArgs(
                new ComponentName(context, UserService.class))
                .daemon(false)
                .processNameSuffix("privileged")
                .debuggable(BuildConfig.DEBUG)
                .version(3);
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection);
            mainHandler.removeCallbacks(bindingTimeout);
            mainHandler.postDelayed(bindingTimeout, 10000L);
        } catch (Throwable e) {
            mainHandler.removeCallbacks(bindingTimeout);
            binding = false;
            userService = null;
            setStatus(STATUS_NOT_RUNNING);
            Log.e("ShizukuManager", "绑定 Shizuku UserService 失败", e);
        }
    }

    private void onBinderReceived() {
        mainHandler.removeCallbacks(bindingTimeout);
        Log.i("ShizukuManager", "检测到 Shizuku Binder 已连接");
        binding = false;
        userService = null;
        refresh();
    }

    private void onBinderDead() {
        mainHandler.removeCallbacks(bindingTimeout);
        userService = null;
        binding = false;
        setStatus(isShizukuInstalled() ? STATUS_NOT_RUNNING : STATUS_NOT_INSTALLED);
        Log.w("ShizukuManager", "Shizuku Binder 已断开");
    }

    private void setStatus(int newStatus) {
        if (status == newStatus) {
            return;
        }
        int oldStatus = status;
        status = newStatus;
        Log.i("ShizukuManager", "Shizuku 状态变更：" + getStatusName(oldStatus)
                + " → " + getStatusName(newStatus));
        notifyListeners();
    }

    private String getStatusName(int value) {
        switch (value) {
            case STATUS_NOT_INSTALLED:
                return "未安装";
            case STATUS_NOT_RUNNING:
                return "未运行";
            case STATUS_NOT_GRANTED:
                return "未授权";
            case STATUS_CONNECTING:
                return "连接中";
            case STATUS_CONNECTED:
                return "已连接";
            default:
                return "未知状态(" + value + ")";
        }
    }

    private void notifyListeners() {
        mainHandler.post(() -> {
            for (Runnable listener : listeners) {
                try {
                    listener.run();
                } catch (Throwable e) {
                    Log.w("ShizukuManager", "状态监听器执行失败", e);
                }
            }
        });
    }

    private boolean isShizukuInstalled() {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getPackageManager().getPackageInfo("moe.shizuku.privileged.api",
                        PackageManager.PackageInfoFlags.of(0));
            } else {
                context.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            }
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private int safeGetUid() {
        try {
            return Shizuku.getUid();
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
