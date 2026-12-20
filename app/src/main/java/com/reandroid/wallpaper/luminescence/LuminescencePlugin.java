package com.reandroid.wallpaper.luminescence;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class LuminescencePlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "luminescence";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new LuminescenceEngine(context, host);
    }

    @Override
    public void release() {}
}
