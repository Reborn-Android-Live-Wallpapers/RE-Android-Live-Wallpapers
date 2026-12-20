package com.reandroid.wallpaper.layersoflight;

import android.content.Context;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.WallpaperPluginHost;

public class LayersOfLightEngine extends BasePluginEngine {

    public LayersOfLightEngine(Context context, WallpaperPluginHost host) {
        super(context, host);
    }

    @Override
    protected GLESScene createScene(int width, int height, Context context) {
        return new LayersOfLightGL(width, height, context);
    }
}
