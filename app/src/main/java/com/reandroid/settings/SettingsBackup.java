package com.reandroid.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.AssetManager;
import android.net.Uri;
import android.util.Log;

import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 设置备份：导出/导入所有壁纸设置、全局设置和当前激活的壁纸 id。
 *
 * <p>文件是版本化的 JSON。值保留原来的类型，导入时按类型写回。只接受本类导出的
 * prefs 名称（default、proxy_wallpaper、plugin_*），避免导入文件写入任意偏好文件。
 *
 * <p>导出使用 SAF 选中的 Uri，不写应用私有目录——卸载时那里会一起被删掉。
 * 系统壁纸绑定不在备份范围内，导入后需要重新应用壁纸。
 */
public final class SettingsBackup {

    private static final String TAG = "SettingsBackup";

    private static final int FORMAT_VERSION = 1;
    private static final String KEY_FORMAT = "format";
    private static final String KEY_APP_VERSION_CODE = "appVersionCode";
    private static final String KEY_APP_VERSION_NAME = "appVersionName";
    private static final String KEY_EXPORTED_AT = "exportedAt";
    private static final String KEY_PREFS = "prefs";

    private static final String PREFS_DEFAULT = "default";
    private static final String PREFS_PROXY = "proxy_wallpaper";
    private static final String PREFIX_PLUGIN = "plugin_";

    private SettingsBackup() {
    }

    public static String suggestedFileName() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        return "reborn-settings-" + stamp + ".json";
    }

    public static void exportTo(Context context, Uri uri) throws Exception {
        JSONObject root = new JSONObject();
        root.put(KEY_FORMAT, FORMAT_VERSION);
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            root.put(KEY_APP_VERSION_CODE, info.versionCode);
            root.put(KEY_APP_VERSION_NAME, info.versionName);
        } catch (Exception ignored) {
            // 版本信息只是记录用途，取不到不影响备份
        }
        root.put(KEY_EXPORTED_AT, System.currentTimeMillis());

        JSONObject prefs = new JSONObject();
        prefs.put(PREFS_DEFAULT, dump(PreferenceManager.getDefaultSharedPreferences(context)));
        prefs.put(PREFS_PROXY, dump(
                context.getSharedPreferences(PREFS_PROXY, Context.MODE_PRIVATE)));
        for (String id : pluginIds(context)) {
            String name = PREFIX_PLUGIN + id;
            prefs.put(name, dump(context.getSharedPreferences(name, Context.MODE_PRIVATE)));
        }
        root.put(KEY_PREFS, prefs);

        byte[] data = root.toString(2).getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("Cannot open settings backup for writing");
            }
            out.write(data);
            out.flush();
        }
        Log.i(TAG, "Exported " + data.length + " bytes");
    }

    public static void importFrom(Context context, Uri uri) throws Exception {
        String text;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("Cannot open settings backup for reading");
            }
            text = readAll(in);
        }

        JSONObject root = new JSONObject(text);
        if (root.optInt(KEY_FORMAT, 0) != FORMAT_VERSION) {
            throw new IOException("Unsupported settings backup format");
        }
        JSONObject allPrefs = root.optJSONObject(KEY_PREFS);
        if (allPrefs == null) {
            throw new IOException("Settings backup has no prefs");
        }

        int restored = 0;
        for (Iterator<String> names = allPrefs.keys(); names.hasNext(); ) {
            String name = names.next();
            SharedPreferences prefs = resolvePrefs(context, name);
            JSONObject values = allPrefs.optJSONObject(name);
            if (prefs == null || values == null) {
                continue;
            }
            SharedPreferences.Editor editor = prefs.edit();
            for (Iterator<String> keys = values.keys(); keys.hasNext(); ) {
                String key = keys.next();
                JSONObject item = values.optJSONObject(key);
                if (item != null && applyValue(editor, key, item)) {
                    restored++;
                }
            }
            editor.apply();
        }
        Log.i(TAG, "Imported " + restored + " settings");
    }

    private static SharedPreferences resolvePrefs(Context context, String name) {
        if (PREFS_DEFAULT.equals(name)) {
            return PreferenceManager.getDefaultSharedPreferences(context);
        }
        if (PREFS_PROXY.equals(name) || name.startsWith(PREFIX_PLUGIN)) {
            return context.getSharedPreferences(name, Context.MODE_PRIVATE);
        }
        return null;
    }

    private static boolean applyValue(
            SharedPreferences.Editor editor, String key, JSONObject item) {
        String type = item.optString("type", "");
        switch (type) {
            case "boolean":
                editor.putBoolean(key, item.optBoolean("value", false));
                return true;
            case "int":
                editor.putInt(key, item.optInt("value", 0));
                return true;
            case "long":
                editor.putLong(key, item.optLong("value", 0L));
                return true;
            case "float":
                editor.putFloat(key, (float) item.optDouble("value", 0.0));
                return true;
            case "string":
                editor.putString(key, item.optString("value", ""));
                return true;
            case "string_set":
                JSONArray array = item.optJSONArray("value");
                Set<String> set = new HashSet<>();
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        set.add(array.optString(i, ""));
                    }
                }
                editor.putStringSet(key, set);
                return true;
            default:
                return false;
        }
    }

    private static JSONObject dump(SharedPreferences prefs) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            Object value = entry.getValue();
            JSONObject item = new JSONObject();
            if (value instanceof Boolean) {
                item.put("type", "boolean");
                item.put("value", value);
            } else if (value instanceof Integer) {
                item.put("type", "int");
                item.put("value", value);
            } else if (value instanceof Long) {
                item.put("type", "long");
                item.put("value", value);
            } else if (value instanceof Float) {
                item.put("type", "float");
                item.put("value", ((Float) value).doubleValue());
            } else if (value instanceof String) {
                item.put("type", "string");
                item.put("value", value);
            } else if (value instanceof Set) {
                JSONArray array = new JSONArray();
                for (Object element : (Set<?>) value) {
                    if (element != null) {
                        array.put(String.valueOf(element));
                    }
                }
                item.put("type", "string_set");
                item.put("value", array);
            } else {
                continue;
            }
            out.put(entry.getKey(), item);
        }
        return out;
    }

    /** 从 assets 里列出所有带 info.json 的壁纸目录（含隐藏壁纸）。 */
    private static List<String> pluginIds(Context context) {
        List<String> ids = new ArrayList<>();
        AssetManager assets = context.getAssets();
        String[] entries;
        try {
            entries = assets.list("");
        } catch (IOException e) {
            Log.w(TAG, "Cannot list assets", e);
            return ids;
        }
        if (entries == null) {
            return ids;
        }
        for (String entry : entries) {
            try (InputStream stream = assets.open(entry + "/info.json")) {
                ids.add(entry);
            } catch (IOException e) {
                // 没有 info.json 的目录不是壁纸
            }
        }
        ids.sort(String::compareTo);
        return ids;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
