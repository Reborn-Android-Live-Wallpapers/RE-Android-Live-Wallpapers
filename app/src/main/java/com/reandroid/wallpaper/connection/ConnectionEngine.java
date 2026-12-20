package com.reandroid.wallpaper.connection;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.util.Log;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.WallpaperPluginHost;

/**
 * Connection 的引擎：创建 GL 场景，并每 10 秒读取一次 Wi-Fi 信号等级推给场景。
 *
 * 轮询放在渲染线程的 drawFrame 里：只在可见绘制时运行，也避免主线程与 GL 线程同时改写场景。
 * 权限缺失或系统 API 抛异常时回退到 none（0）。
 */
public class ConnectionEngine extends BasePluginEngine {

    private static final String TAG = "ConnectionEngine";
    private static final long WIFI_POLL_INTERVAL_MS = 10000L;

    private volatile boolean mWifiPollPending = true;
    private long mLastWifiPollMs;

    public ConnectionEngine(Context context, WallpaperPluginHost host) {
        super(context, host);
    }

    @Override
    protected GLESScene createScene(int width, int height, Context context) {
        return new ConnectionGL(width, height, context);
    }

    @Override
    public void onVisibilityChanged(boolean visible) {
        super.onVisibilityChanged(visible);
        if (visible) {
            mWifiPollPending = true;
        }
    }

    @Override
    public void drawFrame(long timeMs) {
        pollWifiIfDue();
        super.drawFrame(timeMs);
    }

    private void pollWifiIfDue() {
        if (!(mScene instanceof ConnectionGL)) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!mWifiPollPending && now - mLastWifiPollMs < WIFI_POLL_INTERVAL_MS) {
            return;
        }
        mWifiPollPending = false;
        mLastWifiPollMs = now;
        ((ConnectionGL) mScene).setWifiLevel(readWifiLevel());
    }

    @SuppressWarnings("deprecation")
    private int readWifiLevel() {
        try {
            Context context = mContext.getApplicationContext();
            if (context == null) {
                context = mContext;
            }
            WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wifi == null || !wifi.isWifiEnabled()) {
                return ConnectionScene.WIFI_NONE;
            }
            WifiInfo info = wifi.getConnectionInfo();
            if (info == null) {
                return ConnectionScene.WIFI_NONE;
            }
            int level = WifiManager.calculateSignalLevel(info.getRssi(), 3);
            if (level <= 0) {
                return ConnectionScene.WIFI_NONE;
            }
            if (level >= 2) {
                return ConnectionScene.WIFI_FREE;
            }
            return ConnectionScene.WIFI_SECURE;
        } catch (SecurityException e) {
            Log.w(TAG, "Wi-Fi state not accessible, falling back to none", e);
            return ConnectionScene.WIFI_NONE;
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to read Wi-Fi state, falling back to none", e);
            return ConnectionScene.WIFI_NONE;
        }
    }
}
