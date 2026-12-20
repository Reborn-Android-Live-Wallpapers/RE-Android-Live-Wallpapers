package com.reandroid.wallpaper.flow;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import com.reandroid.plugin.VkPassNative;
import com.reandroid.plugin.VkRendererEngine;
import com.reandroid.plugin.WallpaperEngine;
import com.reandroid.plugin.WallpaperPlugin;
import com.reandroid.plugin.WallpaperPluginHost;
import com.reandroid.vulkan.VKSurfaceView;

/** Flow 的 Vulkan 插件入口：壁纸与设置页预览共用同一个 delegate。 */
public class FlowVKPlugin implements WallpaperPlugin {

    @Override
    public String getId() {
        return "flow_vk";
    }

    @Override
    public WallpaperEngine createEngine(Context context, WallpaperPluginHost host) {
        return new VkRendererEngine(
                context, host, new FlowVkDelegate(context, host.getSharedPreferences()));
    }

    @Override
    public View createVulkanPreview(Context context, SharedPreferences prefs) {
        if (!VkPassNative.nIsSupported()) return null;
        return new VKSurfaceView(context, new FlowVkDelegate(context, prefs));
    }

    @Override
    public void release() {}
}
