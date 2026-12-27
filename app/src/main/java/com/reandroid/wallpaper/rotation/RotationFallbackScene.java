package com.reandroid.wallpaper.rotation;

import android.content.Context;
import android.opengl.GLES30;

import com.reandroid.gles.GLESScene;

/** 轮播列表为空或子壁纸预览加载失败时的占位画面。 */
public final class RotationFallbackScene extends GLESScene {

    public RotationFallbackScene(int width, int height, Context context) {
        super(width, height);
    }

    @Override
    protected void onCreate() {}

    @Override
    public void drawFrame(long timeMs) {
        GLES30.glClearColor(0.03f, 0.04f, 0.06f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
    }
}
