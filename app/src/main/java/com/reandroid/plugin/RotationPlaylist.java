package com.reandroid.plugin;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import com.reandroid.utils.IoUtils;

import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 「轮播」特殊壁纸的播放列表与计时状态。
 *
 * <p>轮播本身不渲染画面：ProxyWallpaperService 按这里解析出的子插件 id 创建真正的壁纸引擎。
 * 用户设置保存在 {@code plugin_rotation}，当前项与下次切换时间保存在独立的
 * {@code rotation_state}，避免「重置设置」把计时状态一起清掉。
 */
public final class RotationPlaylist {

    public static final String PLUGIN_ID = "rotation";

    public static final String PREFS_NAME = "plugin_" + PLUGIN_ID;

    public static final String STATE_PREFS_NAME = "rotation_state";

    public static final String KEY_WALLPAPERS = "rotation_wallpapers";

    public static final String KEY_INTERVAL = "rotation_interval";

    static final String KEY_SHAKE = "rotation_shake_to_switch";

    public static final String DEFAULT_INTERVAL = "60";

    static final String STATE_CURRENT = "current";

    static final String STATE_NEXT_AT_MS = "next_at_ms";

    private RotationPlaylist() {}

    /** 可参与轮播的壁纸 id（按固定顺序，排除隐藏壁纸与轮播自身）。 */
    public static List<String> availableWallpapers(Context context) {
        List<String> result = new ArrayList<>();
        AssetManager am = context.getAssets();
        try {
            String[] dirs = am.list("");
            if (dirs == null) return result;
            for (String dir : dirs) {
                if (PLUGIN_ID.equals(dir) || !hasInfoJson(am, dir)) continue;
                try (InputStream is = am.open(dir + "/info.json")) {
                    JSONObject info = new JSONObject(new String(IoUtils.readAllBytes(is), "UTF-8"));
                    if (info.optBoolean("hidden", false)) continue;
                    if (info.optBoolean("useLegacySettings", false)) continue;
                    if (info.optString("plugin", "").isEmpty()) continue;
                    result.add(dir);
                } catch (Exception ignored) {
                    // 不是可解析的插件目录，跳过
                }
            }
        } catch (Exception ignored) {
        }
        Collections.sort(result);
        return result;
    }

    private static boolean hasInfoJson(AssetManager am, String dir) {
        try {
            for (String child : am.list(dir)) {
                if ("info.json".equals(child)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** 用户选中的壁纸 id，过滤无效项并按可用列表的固定顺序返回。 */
    public static List<String> selectedWallpapers(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return selectedWallpapers(context, prefs);
    }

    static List<String> selectedWallpapers(Context context, SharedPreferences prefs) {
        Set<String> selected;
        try {
            selected = prefs.getStringSet(KEY_WALLPAPERS, Collections.emptySet());
        } catch (ClassCastException e) {
            selected = Collections.emptySet();
        }
        List<String> available = availableWallpapers(context);
        if (selected == null || selected.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (String id : available) {
            if (selected.contains(id)) result.add(id);
        }
        return result;
    }

    public static int intervalMinutes(SharedPreferences prefs) {
        String raw;
        try {
            raw = prefs.getString(KEY_INTERVAL, DEFAULT_INTERVAL);
        } catch (ClassCastException e) {
            raw = String.valueOf(prefs.getAll().get(KEY_INTERVAL));
        }
        return parseIntervalMinutes(raw);
    }

    static boolean isShakeEnabled(SharedPreferences prefs) {
        return Boolean.TRUE.equals(prefs.getAll().get(KEY_SHAKE));
    }

    static int parseIntervalMinutes(String raw) {
        try {
            int value = Integer.parseInt(raw);
            return value > 0 ? value : 60;
        } catch (Exception e) {
            return 60;
        }
    }

    public static String nextInList(List<String> ids, String current) {
        if (ids == null || ids.isEmpty()) return null;
        int index = ids.indexOf(current);
        if (index < 0) return ids.get(0);
        return ids.get((index + 1) % ids.size());
    }

    /** 设置页预览/全屏预览用：当前轮播项；没有状态时退回选中列表第一项。 */
    public static String previewPluginId(Context context, SharedPreferences rotationPrefs) {
        List<String> selected = selectedWallpapers(context, rotationPrefs);
        if (selected.isEmpty()) return null;
        SharedPreferences state =
                context.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE);
        String current = state.getString(STATE_CURRENT, null);
        if (current != null && selected.contains(current)) return current;
        return selected.get(0);
    }

    /**
     * 根据当前时间推进轮播并返回应当显示的子插件 id（列表为空时返回 null）。
     *
     * <p>列表变化、间隔缩短、首次运行都会在这里修正下一次切换时间；到点则循环到下一项。
     */
    public static String syncNow(Context context, long nowMs) {
        List<String> selected = selectedWallpapers(context);
        if (selected.isEmpty()) return null;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long intervalMs = intervalMinutes(prefs) * 60_000L;
        SharedPreferences state =
                context.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE);
        String current = state.getString(STATE_CURRENT, null);
        long nextAt = state.getLong(STATE_NEXT_AT_MS, 0L);
        if (current == null || !selected.contains(current)) {
            current = selected.get(0);
            nextAt = nowMs + intervalMs;
            saveState(state, current, nextAt);
            return current;
        }
        if (nextAt <= 0L) {
            nextAt = nowMs + intervalMs;
            saveState(state, current, nextAt);
            return current;
        }
        if (nextAt - nowMs > intervalMs) {
            nextAt = nowMs + intervalMs;
            saveState(state, current, nextAt);
        }
        if (nowMs >= nextAt) {
            current = nextInList(selected, current);
            nextAt = nowMs + intervalMs;
            saveState(state, current, nextAt);
        }
        return current;
    }

    /** Advances the displayed item and gives its successor a full interval. */
    static String advanceOnShake(Context context, String displayedId, long nowMs) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!isShakeEnabled(prefs)) return null;
        List<String> selected = selectedWallpapers(context, prefs);
        SharedPreferences state =
                context.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE);
        if (selected.size() < 2
                || !selected.contains(displayedId)
                || !displayedId.equals(state.getString(STATE_CURRENT, null))) {
            return null;
        }
        String next = nextInList(selected, displayedId);
        saveState(state, next, nowMs + intervalMinutes(prefs) * 60_000L);
        return next;
    }

    private static void saveState(SharedPreferences state, String current, long nextAt) {
        state.edit()
                .putString(STATE_CURRENT, current)
                .putLong(STATE_NEXT_AT_MS, nextAt)
                .apply();
    }
}
