package com.reandroid.wallpaper.forest;

import android.content.Context;
import android.os.BatteryManager;
import android.util.Log;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.WallpaperPluginHost;

public class ForestEngine extends BasePluginEngine {

    private static final String TAG = "ForestEngine";
    private static final long BATTERY_INTERVAL_MS = 5000L;

    private long mLastBatteryCheck;

    public ForestEngine(Context context, WallpaperPluginHost host) {
        super(context, host);
    }

    @Override
    protected GLESScene createScene(int width, int height, Context context) {
        return new ForestGL(width, height, context);
    }

    /** 电量光球每 5 秒读一次电量；电量变化本来就慢，不需要挂广播接收器。 */
    @Override
    public void drawFrame(long timeMs) {
        if (mScene instanceof ForestGL && timeMs - mLastBatteryCheck >= BATTERY_INTERVAL_MS) {
            mLastBatteryCheck = timeMs;
            try {
                BatteryManager bm =
                        (BatteryManager) mContext.getSystemService(Context.BATTERY_SERVICE);
                if (bm != null) {
                    ((ForestGL) mScene)
                            .setBatteryLevel(
                                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "battery read failed", e);
            }
        }
        super.drawFrame(timeMs);
    }
}
