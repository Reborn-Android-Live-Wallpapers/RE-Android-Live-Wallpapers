package com.reandroid.wallpaper.layersoflight;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class LayersOfLightPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "layersoflight";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new LayersOfLightEngine(context, host);
    }

    @Override
    public void release() {}
}
