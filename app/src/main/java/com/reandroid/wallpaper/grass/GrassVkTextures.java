package com.reandroid.wallpaper.grass;

import android.content.Context;
import android.graphics.Bitmap;

import com.reandroid.plugin.VkPassScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.SkyField;

final class GrassVkTextures {
    static final int SPRITE_COUNT = 24;

    private GrassVkTextures() {}

    static String sprite(int slot) {
        return "sprite" + slot;
    }

    static void uploadSkyTextures(Context context, VkPassScene scene) {
        // 天空渐变与 GL 版同源：每段一个 CSV 程序数据生成（无静态星星），
        // 日食背景保留 jpg 贴图（GL 版同样使用该文件）。
        uploadSkyField(context, scene, 0, "grass/data/grass_sky_night.csv");
        uploadSkyField(context, scene, 1, "grass/data/grass_sky_sunrise.csv");
        uploadSkyField(context, scene, 2, "grass/data/grass_sky_sunset.csv");
        uploadSkyField(context, scene, 3, "grass/data/grass_sky_day.csv");
        uploadSkyTexture(context, scene, 4, "grass/drawable/solar_eclipse.jpg");
    }

    static void uploadSpriteTextures(Context context, VkPassScene scene) {
        uploadSpriteTexture(context, scene, 0, "grass/drawable/sun.png");
        uploadSpriteTexture(context, scene, 1, "grass/drawable/dandelion.png");
        uploadSpriteTexture(context, scene, 2, "grass/drawable/firefly1.png");
        uploadSpriteTexture(context, scene, 3, "grass/drawable/grass_moon.png");
        uploadSpriteTexture(context, scene, 4, "grass/drawable/firefly2.png");
        // 动态星星：4 种纯色 1x1 纹理（slot 5-8），颜色与 GL 版 GrassStarRenderer 一致
        uploadSolidTexture(scene, 5, (byte) 255, (byte) 255, (byte) 255, (byte) 255); // white
        uploadSolidTexture(scene, 6, (byte) 255, (byte) 168, (byte) 152, (byte) 255); // warm
        uploadSolidTexture(scene, 7, (byte) 158, (byte) 202, (byte) 255, (byte) 255); // cool
        uploadSolidTexture(scene, 8, (byte) 255, (byte) 238, (byte) 170, (byte) 255); // yellow

        // 天气图层（槽位 9..22）与 GLES 的 GrassWeatherRenderer 同一批资源
        uploadSpriteTexture(context, scene, 9, "grass/drawable/grass_rain_streak.png");
        uploadSpriteTexture(context, scene, 10, "grass/drawable/grass_weather_snow_01.png");
        uploadSpriteTexture(context, scene, 11, "grass/drawable/grass_weather_snow_02.png");
        uploadSpriteTexture(context, scene, 12, "grass/drawable/grass_weather_snow_03.png");
        uploadSpriteTexture(context, scene, 13, "grass/drawable/grass_weather_snow_04.png");
        uploadSpriteTexture(context, scene, 14, "grass/drawable/grass_weather_fog_01.png");
        uploadSpriteTexture(context, scene, 15, "grass/drawable/grass_weather_fog_02.png");
        uploadSpriteTexture(context, scene, 16, "grass/drawable/grass_weather_cloud_01.png");
        uploadSpriteTexture(context, scene, 17, "grass/drawable/grass_weather_cloud_02.png");
        uploadSpriteTexture(context, scene, 18, "grass/drawable/grass_weather_cloud_03.png");
        uploadSpriteTexture(context, scene, 19, "grass/drawable/grass_weather_cloud_04.png");
        uploadSpriteTexture(context, scene, 20, "grass/drawable/grass_weather_lightning_01.png");
        uploadSpriteTexture(context, scene, 21, "grass/drawable/grass_weather_lightning_02.png");
        uploadSpriteTexture(context, scene, 22, "grass/drawable/grass_weather_lightning_03.png");
        // 23：1x64 的天气色调渐变（与 GLES 的 createWeatherToneTexture 同一份像素）
        scene.setTexture(sprite(23), GrassWeatherRenderer.weatherToneArgb(), 1, 64);
    }

    /**
     * 程序化太阳的三张 LUT。与 GLES 那边是同一批 ASTC 资源，这里只拆掉 16 字节的
     * 文件头再把块数据原样交给 native —— 能不能用由设备对 ASTC 的支持决定，
     * 不支持时走贴图太阳。
     */
    static void uploadSunTextures(Context context, VkPassScene scene) {
        uploadAstc(context, scene, 0, "grass/drawable/sun_ramp.astc");
        uploadAstc(context, scene, 1, "grass/drawable/sun_annulus_ramp.astc");
        uploadAstc(context, scene, 2, "grass/drawable/sun_rays.astc");
    }

    private static void uploadAstc(Context context, VkPassScene scene, int slot, String assetPath) {
        if (context == null || scene == null) return;
        byte[] data = AssetLoader.readBytes(context, assetPath);
        if (data == null || data.length <= 16) return;
        int magic = (data[0] & 0xFF)
                | ((data[1] & 0xFF) << 8)
                | ((data[2] & 0xFF) << 16)
                | ((data[3] & 0xFF) << 24);
        if (magic != 0x5CA1AB13) return;
        int blockX = data[4] & 0xFF;
        int blockY = data[5] & 0xFF;
        if (blockX != 4 || blockY != 4) return;
        int width = (data[7] & 0xFF) | ((data[8] & 0xFF) << 8) | ((data[9] & 0xFF) << 16);
        int height = (data[10] & 0xFF) | ((data[11] & 0xFF) << 8) | ((data[12] & 0xFF) << 16);
        if (width <= 0 || height <= 0 || data.length <= 16) return;
        byte[] payload = new byte[data.length - 16];
        System.arraycopy(data, 16, payload, 0, payload.length);
        scene.setAstcTexture("sunLut" + slot, payload, width, height);
    }

    static void uploadAATexture(VkPassScene scene) {
        if (scene == null) {
            return;
        }
        int[] pixels = new int[] {0x00000000, 0xFFFFFFFF, 0xFFFFFFFF, 0x00000000};
        scene.setTexture("aa", pixels, 4, 1);
    }

    /** Upload a 24x64 sky texture from one CSV sky field. */
    private static void uploadSkyField(Context context, VkPassScene scene, int slot, String path) {
        if (context == null || scene == null) {
            return;
        }
        int[][] fieldColors = SkyField.parseCsv(AssetLoader.readText(context, path));
        if (fieldColors == null) {
            return;
        }
        int[] pixels = GrassTextureUtils.skyFieldToARGB(fieldColors);
        if (pixels == null) {
            return;
        }
        scene.setTexture("sky" + slot, pixels, 24, 64);
    }

    /** Upload a 1x1 solid color sprite texture (used for dynamic stars). */
    private static void uploadSolidTexture(VkPassScene scene, int slot, byte r, byte g, byte b, byte a) {
        if (scene == null) {
            return;
        }
        int argb = ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        scene.setTexture(sprite(slot), new int[] {argb}, 1, 1);
    }

    private static void uploadSkyTexture(Context context, VkPassScene scene, int slot, String assetPath) {
        if (context == null || scene == null) {
            return;
        }

        Bitmap bitmap = AssetLoader.decodeBitmap(context, assetPath);
        if (bitmap == null) {
            return;
        }

        Bitmap argbBitmap = bitmap.getConfig() == Bitmap.Config.ARGB_8888
                ? bitmap
                : bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (argbBitmap == null) {
            bitmap.recycle();
            return;
        }

        int width = argbBitmap.getWidth();
        int height = argbBitmap.getHeight();
        int[] pixels = new int[width * height];
        argbBitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        scene.setTexture("sky" + slot, pixels, width, height);

        if (argbBitmap != bitmap) {
            argbBitmap.recycle();
        }
        bitmap.recycle();
    }

    private static void uploadSpriteTexture(
            Context context, VkPassScene scene, int slot, String assetPath) {
        if (context == null || scene == null) {
            return;
        }

        Bitmap bitmap = AssetLoader.decodeBitmap(context, assetPath);
        if (bitmap == null) {
            return;
        }

        Bitmap argbBitmap = bitmap.getConfig() == Bitmap.Config.ARGB_8888
                ? bitmap
                : bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (argbBitmap == null) {
            bitmap.recycle();
            return;
        }

        int width = argbBitmap.getWidth();
        int height = argbBitmap.getHeight();
        int[] pixels = new int[width * height];
        argbBitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        scene.setTexture(sprite(slot), pixels, width, height);

        if (argbBitmap != bitmap) {
            argbBitmap.recycle();
        }
        bitmap.recycle();
    }
}
