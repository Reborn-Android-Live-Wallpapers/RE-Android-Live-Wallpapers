package com.reandroid.wallpaper.flow;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class FlowPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "flow";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new FlowEngine(context, host);
    }

    @Override
    public void release() {}
}
