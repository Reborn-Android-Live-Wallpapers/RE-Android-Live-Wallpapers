package com.reandroid.wallpaper.rotation;

import android.content.Context;

import com.reandroid.gles.GLESScene;
import com.reandroid.plugin.BasePluginEngine;
import com.reandroid.plugin.RotationPlaylist;
import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;

/**
 * 「轮播」特殊壁纸的插件入口。
 *
 * <p>正常运行时 ProxyWallpaperService 会按播放列表解析出真正的子壁纸并直接加载它的插件；
 * 这个类只在列表为空时作为占位画面引擎被加载。
 */
public class RotationPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return RotationPlaylist.PLUGIN_ID;
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new BasePluginEngine(context, host) {
            @Override
            protected GLESScene createScene(int width, int height, Context c) {
                return new RotationFallbackScene(width, height, c);
            }
        };
    }

    @Override
    public void release() {}
}
