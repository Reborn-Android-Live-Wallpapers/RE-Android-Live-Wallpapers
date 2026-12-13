package com.reandroid.wallpaper.mushroom;

import android.content.Context;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.WallpaperPluginHost;

public class MushroomEngine extends BasePluginEngine {

    public MushroomEngine(Context context, WallpaperPluginHost host) {
        super(context, host);
    }

    @Override
    protected GLESScene createScene(int width, int height, Context context) {
        return new MushroomGL(width, height, context);
    }
}
