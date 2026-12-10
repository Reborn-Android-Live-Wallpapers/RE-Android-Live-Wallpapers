package com.reandroid.wallpaper.chroma;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class ChromaPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "chroma";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new ChromaEngine(context, host);
    }

    @Override
    public void release() {}
}
