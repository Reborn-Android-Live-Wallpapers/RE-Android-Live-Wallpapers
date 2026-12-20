package com.reandroid.wallpaper.connection;

import android.content.Context;

import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

public class ConnectionPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "connection";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new ConnectionEngine(context, host);
    }

    @Override
    public void release() {}
}
