package com.reandroid.wallpaper.mushroom;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class MushroomPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "mushroom";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new MushroomEngine(context, host);
    }

    @Override
    public void release() {}
}
