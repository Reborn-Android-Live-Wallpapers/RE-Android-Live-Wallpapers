package com.reandroid.wallpaper.fluorescence;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

/** Fluorescence wallpaper as a plugin. */
public class FluorescencePlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "fluorescence";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new FluorescenceEngine(context, host);
    }

    @Override
    public void release() {}
}
