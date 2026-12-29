package com.reandroid.plugin;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.reandroid.utils.IoUtils;
import com.reandroid.wallpaper.BuildConfig;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dalvik.system.DexClassLoader;
import dalvik.system.InMemoryDexClassLoader;

/** Resolves wallpaper entry points in the host or in a DEX bundled with the wallpaper. */
public final class PluginClasses {
    private static final String TAG = "PluginClasses";
    private static final String CATALOG_NAME = "wallpaper-dex.json";
    private static final String DEX_NAME = "classes.dex";
    private static final ClassLoader HOST = PluginClasses.class.getClassLoader();
    private static final Map<String, ClassLoader> LOADERS = new HashMap<>();
    private static JSONObject catalog;

    private PluginClasses() {}

    public static Class<?> load(Context context, String pluginId, String className)
            throws ClassNotFoundException {
        if (!BuildConfig.USE_WALLPAPER_DEX) return Class.forName(className);

        try {
            ClassLoader loader = loaderFor(context, pluginId);
            Class<?> type = Class.forName(className, true, loader);
            ClassLoader definition = type.getClassLoader();
            if (definition == null || definition == HOST) {
                throw new ClassNotFoundException("Entry class is defined outside the wallpaper DEX");
            }
            Log.d(TAG, "Loaded " + className + " with " + definition.getClass().getSimpleName());
            return type;
        } catch (IOException | JSONException | ClassNotFoundException | LinkageError e) {
            throw new ClassNotFoundException("Cannot load " + className + " for " + pluginId, e);
        }
    }

    private static synchronized ClassLoader loaderFor(Context context, String pluginId)
            throws IOException, JSONException {
        ClassLoader loader = LOADERS.get(pluginId);
        if (loader != null) return loader;

        if (catalog == null) {
            try (InputStream data = context.getAssets().open(CATALOG_NAME)) {
                catalog = new JSONObject(new String(IoUtils.readAllBytes(data), StandardCharsets.UTF_8));
            }
        }
        String parentId = catalog.getString(pluginId);
        ClassLoader parent = HOST;
        if (!parentId.isEmpty()) {
            // Shared packs are rooted in the host. They cannot depend on wallpaper packs.
            if (!catalog.getString(parentId).isEmpty()) {
                throw new JSONException("Invalid shared DEX parent for " + pluginId + ": " + parentId);
            }
            parent = loaderFor(context, parentId);
        }
        loader = createLoader(context, pluginId, parent);
        LOADERS.put(pluginId, loader);
        return loader;
    }

    private static ClassLoader createLoader(Context context, String pluginId, ClassLoader parent)
            throws IOException {
        try (InputStream dex = context.getAssets().open(pluginId + "/" + DEX_NAME)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return Api26.load(dex, parent);
            }
            File cache = context.getCodeCacheDir();
            File archive = new File(cache, "wallpaper-" + pluginId + ".jar");
            if (!archive.isFile()) {
                cacheDex(dex, cache, archive);
            }
            return new DexClassLoader(archive.getPath(), cache.getPath(), null, parent);
        }
    }

    private static void cacheDex(InputStream dex, File cache, File archive) throws IOException {
        // Android clears the code cache when the app is updated.
        File staging = File.createTempFile("wallpaper-", ".tmp", cache);
        try {
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(staging))) {
                if (!staging.setReadOnly()) {
                    throw new IOException("Cannot mark plugin DEX archive read-only");
                }
                out.putNextEntry(new ZipEntry(DEX_NAME));
                out.write(IoUtils.readAllBytes(dex));
                out.closeEntry();
            }
            if (!staging.renameTo(archive) && !archive.isFile()) {
                throw new IOException("Cannot install plugin DEX archive");
            }
        } finally {
            staging.delete();
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private static final class Api26 {
        static ClassLoader load(InputStream dex, ClassLoader parent) throws IOException {
            return new InMemoryDexClassLoader(ByteBuffer.wrap(IoUtils.readAllBytes(dex)), parent);
        }
    }
}
