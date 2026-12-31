package com.reandroid.wallpaper.rotation;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.opengl.GLES30;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.PluginClasses;
import com.reandroid.plugin.PluginPrefsInjector;
import com.reandroid.plugin.PluginPrefsProvider;
import com.reandroid.plugin.PluginResources;
import com.reandroid.plugin.RotationPlaylist;
import com.reandroid.utils.AssetLoader;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

/** 轮播设置页预览：委托给当前选中壁纸自己的 GLES 预览场景。 */
public final class RotationPreview extends GLESScene {

    private static final String TAG = "RotationPreview";

    private final Context mContext;
    private SharedPreferences mRotationPrefs;
    private PluginPrefsProvider mProvider;

    private GLESScene mChild;
    private String mChildId;
    private boolean mChildPrefsDirty;
    private boolean mDesiredDirty = true;
    private List<String> mSelected = Collections.emptyList();
    private long mPreviewIntervalMs = 60_000L;
    private long mNextSwitchAtMs;
    private boolean mStarted;
    private boolean mAttached;

    public RotationPreview(int width, int height, Context context) {
        super(width, height);
        mContext = context;
    }

    @Override
    protected void onCreate() {}

    @Override
    public void init(Surface surface, Resources res, boolean isPreview) {
        mSurface = surface;
        mResources = res;
        mPreview = isPreview;
        mAttached = true;
        mDesiredDirty = true;
        ensureChild();
    }

    @Override
    public void setResources(Resources res) {
        mResources = res;
        if (mChild != null) mChild.setResources(res);
    }

    public void setPluginPrefs(SharedPreferences prefs) {
        mRotationPrefs = prefs;
        mChildPrefsDirty = true;
        mDesiredDirty = true;
    }

    public void setPluginPrefsProvider(PluginPrefsProvider provider) {
        mProvider = provider;
        mChildPrefsDirty = true;
    }

    @Override
    public void start() {
        mStarted = true;
        if (mChild != null) mChild.start();
    }

    @Override
    public void stop() {
        mStarted = false;
        if (mChild != null) mChild.stop();
    }

    @Override
    public void release() {
        releaseChild();
        mStarted = false;
        mAttached = false;
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        if (mChild != null) mChild.resize(width, height);
    }

    @Override
    public void setOffset(float xOffset, float yOffset, int xPixels, int yPixels) {
        if (mChild != null) mChild.setOffset(xOffset, yOffset, xPixels, yPixels);
    }

    @Override
    public void setScrollStep(float xStep) {
        super.setScrollStep(xStep);
        if (mChild != null) mChild.setScrollStep(xStep);
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        if (mChild != null) mChild.onTouchEvent(event);
    }

    @Override
    public void onCommand(String action, int x, int y, int z) {
        if (mChild != null) mChild.onCommand(action, x, y, z);
    }

    @Override
    public void drawFrame(long timeMs) {
        ensureChild();
        if (mAttached && mSelected.size() > 1) {
            long now = System.currentTimeMillis();
            if (now >= mNextSwitchAtMs) {
                String next = RotationPlaylist.nextInList(mSelected, mChildId);
                if (next != null && !next.equals(mChildId)) selectChild(next);
                mNextSwitchAtMs = now + mPreviewIntervalMs;
            }
        }
        if (mChild != null) {
            mChild.drawFrame(timeMs);
        } else {
            GLES30.glClearColor(0.03f, 0.04f, 0.06f, 1f);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        }
    }

    private SharedPreferences rotationPrefs() {
        if (mRotationPrefs == null) {
            mRotationPrefs = mContext.getSharedPreferences(
                    RotationPlaylist.PREFS_NAME, Context.MODE_PRIVATE);
        }
        return mRotationPrefs;
    }

    private void ensureChild() {
        if (!mAttached) return;
        if (!mDesiredDirty) {
            if (mChild != null && mChildPrefsDirty) {
                injectChildPrefs(mChild, mChildId);
                mChildPrefsDirty = false;
            }
            return;
        }
        mDesiredDirty = false;
        mSelected = RotationPlaylist.selectedWallpapers(mContext);
        mPreviewIntervalMs = RotationPlaylist.intervalMinutes(rotationPrefs()) * 60_000L;
        String desired = RotationPlaylist.previewPluginId(mContext, rotationPrefs());
        if (mChild != null && desired != null && desired.equals(mChildId)) {
            if (mChildPrefsDirty) {
                injectChildPrefs(mChild, desired);
            }
        } else {
            selectChild(desired);
        }
        mChildPrefsDirty = false;
        mNextSwitchAtMs = System.currentTimeMillis() + mPreviewIntervalMs;
    }

    private void selectChild(String desired) {
        releaseChild();
        mChildId = desired;
        mChild = desired != null ? createChild(desired) : null;
        if (mChild != null) {
            injectChildPrefs(mChild, desired);
            mChild.init(mSurface, mResources, mPreview);
            if (mResources != null) mChild.setResources(mResources);
            mChild.resize(mWidth, mHeight);
            if (mStarted) mChild.start();
        }
    }

    private void releaseChild() {
        GLESScene child = mChild;
        mChild = null;
        if (child != null) {
            try {
                child.release();
            } catch (Exception e) {
                Log.w(TAG, "Child preview release failed", e);
            }
        }
    }

    private void injectChildPrefs(GLESScene child, String pluginId) {
        SharedPreferences prefs =
                mContext.getSharedPreferences("plugin_" + pluginId, Context.MODE_PRIVATE);
        PluginPrefsInjector.injectPrefs(child, prefs);
        if (mProvider != null) {
            PluginPrefsInjector.injectProvider(child, mProvider);
        } else {
            PluginPrefsInjector.injectProvider(
                    child,
                    id -> mContext.getSharedPreferences("plugin_" + id, Context.MODE_PRIVATE));
        }
    }

    private GLESScene createChild(String pluginId) {
        JSONObject info = PluginResources.loadInfo(mContext, pluginId);
        String className = info != null ? info.optString("previewClass", null) : null;
        if (className == null || className.isEmpty()) return null;
        try {
            Class<?> clz = PluginClasses.load(mContext, pluginId, className);
            Context context = AssetLoader.forWallpaper(mContext, pluginId);
            try {
                return (GLESScene) clz.getConstructor(int.class, int.class, Context.class)
                        .newInstance(mWidth, mHeight, context);
            } catch (NoSuchMethodException e1) {
                try {
                    return (GLESScene) clz.getConstructor(Context.class, int.class, int.class)
                            .newInstance(context, mWidth, mHeight);
                } catch (NoSuchMethodException e2) {
                    return (GLESScene)
                            clz.getConstructor(int.class, int.class).newInstance(mWidth, mHeight);
                }
            }
        } catch (Exception | LinkageError e) {
            Log.w(TAG, "Failed to create preview for " + pluginId, e);
            return null;
        }
    }
}
