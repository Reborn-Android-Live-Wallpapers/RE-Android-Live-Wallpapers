package com.reandroid.utils;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Opens wallpaper resources by their logical asset paths.
 */
public final class AssetLoader {
    private static final Map<AssetManager, Set<String>> BUNDLED_ROOTS = new WeakHashMap<>();

    private AssetLoader() {}

    /** Keeps package-local copies of shared resources scoped to the active wallpaper. */
    public static Context forWallpaper(Context context, String pluginId) {
        if (context instanceof WallpaperContext) {
            WallpaperContext scoped = (WallpaperContext) context;
            if (scoped.pluginId.equals(pluginId)) return context;
            context = scoped.getBaseContext();
        }
        return ExternalWallpaperPack.hasSharedAssets(context, pluginId)
                ? new WallpaperContext(context, pluginId)
                : context;
    }

    public static InputStream open(Context context, String assetPath) throws IOException {
        File external = locateExternalAsset(context, assetPath);
        if (external != null) return new FileInputStream(external);
        return context.getAssets().open(assetPath);
    }

    public static String[] list(Context context, String assetPath) throws IOException {
        File external = locateExternalAsset(context, assetPath);
        if (external != null) {
            String[] entries = external.list();
            return entries == null ? new String[0] : entries;
        }
        String[] entries = listBundled(context, assetPath);
        if (!assetPath.isEmpty()) return entries;
        String[] installed = ExternalWallpaperPack.installedIds(context);
        if (installed.length == 0) return entries;
        String[] merged = Arrays.copyOf(entries, entries.length + installed.length);
        System.arraycopy(installed, 0, merged, entries.length, installed.length);
        Arrays.sort(merged);
        return merged;
    }

    static String[] listBundled(Context context, String assetPath) throws IOException {
        String[] entries = context.getAssets().list(assetPath);
        if (entries == null) return new String[0];
        return entries;
    }

    static boolean hasBundledRoot(Context context, String id) throws IOException {
        AssetManager manager = context.getAssets();
        synchronized (BUNDLED_ROOTS) {
            Set<String> roots = BUNDLED_ROOTS.get(manager);
            if (roots == null) {
                roots = new HashSet<>(Arrays.asList(listBundled(context, "")));
                BUNDLED_ROOTS.put(manager, roots);
            }
            return roots.contains(id);
        }
    }

    private static File locateExternalAsset(Context context, String path) throws IOException {
        if (!path.isEmpty() && context instanceof WallpaperContext) {
            String shared = ((WallpaperContext) context).pluginId + "/shared/";
            int slash = path.indexOf('/');
            String root = slash < 0 ? path : path.substring(0, slash);
            File scopedRoot = ExternalWallpaperPack.assetFile(context, shared + root);
            if (scopedRoot != null && scopedRoot.isDirectory()) {
                return ExternalWallpaperPack.assetFile(context, shared + path);
            }
        }
        return ExternalWallpaperPack.assetFile(context, path);
    }

    private static final class WallpaperContext extends ContextWrapper {
        private final String pluginId;

        WallpaperContext(Context base, String pluginId) {
            super(base);
            this.pluginId = pluginId;
        }

        @Override
        public Context getApplicationContext() {
            Context app = getBaseContext().getApplicationContext();
            return app == null || app == getBaseContext()
                    ? this
                    : new WallpaperContext(app, pluginId);
        }
    }

    public static String readText(Context context, String assetPath) {
        return new String(readBytes(context, assetPath), StandardCharsets.UTF_8);
    }

    public static float[] readFloatArray(Context context, String assetPath) {
        String text = readText(context, assetPath).trim();
        if (text.isEmpty()) return new float[0];
        String[] parts = text.split("[,\\s]+");
        float[] values = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = Float.parseFloat(parts[i]);
        }
        return values;
    }

    public static Bitmap decodeBitmap(Context context, String assetPath) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPremultiplied = false;
        return decodeBitmapWithOptions(context, assetPath, opts);
    }

    public static Bitmap decodeBitmapWithOptions(
            Context context, String assetPath, BitmapFactory.Options opts) {
        try (InputStream input = open(context, assetPath)) {
            return BitmapFactory.decodeStream(input, null, opts);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to decode asset bitmap: " + assetPath, e);
        }
    }

    /** 一张单通道遮罩：白底黑图取红通道后的逐像素字节。 */
    public static final class Mask {
        public final byte[] pixels;
        public final int width;
        public final int height;

        Mask(byte[] pixels, int width, int height) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
        }
    }

    /**
     * 把一张白底黑图的遮罩解码成逐像素的单通道字节（取红通道）。
     *
     * <p>逐条带取像素而不是整张 {@code getPixels}：4096² 的 ARGB 数组是 64 MB，
     * 分条带的话峰值只有一份带子。解码用 RGB_565 把位图本身也砍一半 ——
     * 遮罩是灰阶的，5 位红通道（步长 8）足够表达 16 级以上的灰阶。
     *
     * @return 解码失败返回 null
     */
    public static Mask decodeMask(Context context, String assetPath) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = decodeBitmapWithOptions(context, assetPath, opts);
        if (bitmap == null) {
            return null;
        }

        final int width = bitmap.getWidth();
        final int height = bitmap.getHeight();
        if (width <= 0 || height <= 0) {
            bitmap.recycle();
            return null;
        }

        final int strip = Math.max(1, Math.min(height, 256));
        final int[] row = new int[width * strip];
        final byte[] mask = new byte[width * height];
        for (int y = 0; y < height; y += strip) {
            final int rows = Math.min(strip, height - y);
            bitmap.getPixels(row, 0, width, 0, y, width, rows);
            final int base = y * width;
            for (int i = 0; i < width * rows; i++) {
                mask[base + i] = (byte) ((row[i] >> 16) & 0xFF);
            }
        }
        bitmap.recycle();
        return new Mask(mask, width, height);
    }

    public static byte[] readBytes(Context context, String assetPath) {
        try (InputStream input = open(context, assetPath)) {
            return IoUtils.readAllBytes(input);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read asset bytes: " + assetPath, e);
        }
    }
}
