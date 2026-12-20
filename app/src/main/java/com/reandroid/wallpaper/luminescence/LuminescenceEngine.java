package com.reandroid.wallpaper.luminescence;

import android.content.Context;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.WallpaperPluginHost;

public class LuminescenceEngine extends BasePluginEngine {

    public LuminescenceEngine(Context context, WallpaperPluginHost host) {
        super(context, host);
    }

    @Override
    protected GLESScene createScene(int width, int height, Context context) {
        return new LuminescenceGL(width, height, context);
    }
}
