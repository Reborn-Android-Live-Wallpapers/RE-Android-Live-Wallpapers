# Architecture

>  **Language**: [简体中文](ARCHITECTURE.zh.md)

> This is the expanded developer documentation from the [README](README.md).
> For installation, configuration and FAQ see the README; for the rules to follow when
> contributing see [CONTRIBUTING.md](CONTRIBUTING.md).

## Core Architecture

### Three-Layer Plugin Interface

Each wallpaper implements three interfaces, with lifecycle driven by ProxyWallpaperService:

```
WallpaperPlugin          → Plugin factory: getId() / createEngine() / release()
WallpaperEngine          → Render engine: onCreate() / drawFrame() / onSurfaceChanged() / onTouchEvent() ...
WallpaperPluginHost      → Host service: getSharedPreferences() / getContext() / requestRender()
```

- **WallpaperPlugin** — No-arg constructor, instantiated by ProxyWallpaperService via `Class.forName()` reflection
- **WallpaperEngine** — Manages its own EGL/Vulkan context, receives all Surface lifecycle callbacks
- **WallpaperPluginHost** — Provides `plugin_{id}` isolated SharedPreferences and ApplicationContext

### ProxyWallpaperService Dispatch Logic

```
User selects wallpaper → setActivePlugin(ctx, pluginId) → writes to proxy_wallpaper prefs
System creates wallpaper → ProxyWallpaperService.onCreateEngine()
  → reads pluginId
  → opens assets/{pluginId}/info.json → reads plugin class name
  → checks plugin_{pluginId} prefs for use_vulkan toggle
  → uses pluginVk if enabled and the device supports Vulkan
  → Class.forName() instantiates WallpaperPlugin
  → plugin.createEngine(context, host) creates WallpaperEngine
  → ProxyEngine dispatches callbacks and manages the host render thread
```

### Language Resource Resolution Chain

Control label translations in settings pages come from `assets/{pluginId}/language/{locale}.json`, with resolution priority:

1. Full locale tag (e.g., `zh-rCN`) → `PluginResources.loadLanguage(ctx, pluginId, "zh-rCN")`
2. Language code only (e.g., `zh`) → `loadLanguage(ctx, pluginId, "zh")`
3. Default English → `loadLanguage(ctx, pluginId, "default")`

The `title`/`summary` fields in `layout.json` store **language JSON lookup keys** (e.g., `"pref_grass_enabled"`), not display text, and not `@string/` references. `DynamicPreferenceFactory` calls `resolveLang()` to check the language JSON first, then `resolveStringRef()` as a fallback for any remaining `@string/` references.

### info.json Schema

Located at `assets/{pluginId}/info.json`:

```json
{
  "plugin": "com.reandroid.wallpaper.xxx.XxxPlugin",
  "pluginVk": "com.reandroid.wallpaper.xxx.XxxVKPlugin",
  "previewClass": "com.reandroid.wallpaper.xxx.XxxGL",
  "permissions": ["ACCESS_FINE_LOCATION", "CAMERA"],
  "useLegacySettings": false
}
```

| Field | Required | Description |
| --- | --- | --- |
| `label` | | Optional name. Resolution order is a literal label, localized `title`, `@string/` resource, then plugin ID. |
| `plugin` | ✓ | GLES plugin fully-qualified class name |
| `pluginVk` | | Vulkan plugin fully-qualified class name (when present, VK toggle appears in settings) |
| `previewClass` | | Class for the real-time preview in settings — a GL class, or a Scene class (vis2/vis3 point straight at their Scene) |
| `permissions` | | Runtime permission list, API constant names |
| `hidden` | | `true` hides it from the settings list, and `assembleRelease` omits its assets and same-ID Java package |
| `fragment` | | Fragment class for the legacy settings screen (used when `plugin` is absent) |
| `useLegacySettings` | | `true` skips the plugin settings path and uses `fragment` instead. **No wallpaper sets this today** (PolarClock did once, and has since moved to the plugin path) |

### layout.json Schema

Located at `assets/{pluginId}/layout.json`:

`@json
{
  "prefs": [
    {
      "type": "group",
      "key": "xxx_group",
      "title": "xxx_group",
      "prefs": [
        {"type": "switch", "key": "xxx_enabled", "title": "xxx_enabled", "default": true},
        {
          "type": "seekbar",
          "key": "xxx_strength",
          "title": "xxx_strength",
          "default": 50,
          "min": 0,
          "max": 100,
          "dependency": "xxx_enabled"
        }
      ]
    }
  ]
}
`@

| Field | Applies To | Description |
| --- | --- | --- |
| `type` | All | `switch` / `seekbar` / `list` / `color` / `button` / `group` |
| `key` | All | SharedPreferences key name |
| `title` | All | Language JSON lookup key |
| `summary` | All | Language JSON lookup key (optional) |
| `default` | All | Default value (switch: bool, seekbar/list: number or string) |
| `min`, `max` | seekbar | Value range |
| `values` | list | Stored value array |
| `prefs` | group | Child controls. A group can only appear at the top level. |
| `labels` | list | Display label array (can use `@string/` references; also supports `{key}_label_{value}` pattern) |
| `dependency` | All | Enabled when the parent switch is on or a list matches `key=value` |
| `disableOn` | All | Disabled when the parent switch is on or a list matches `key=value` |
| `action` | button | `pickBackground` (image picker) or `resetBackground` (restore default) |

### Package Structure

```
com.reandroid
├── gles/           GLESWallpaper / GLESScene / GLESPreviewView
├── plugin/         ProxyWallpaperService / BasePluginEngine / BaseVKPluginEngine
│                   WallpaperPlugin / WallpaperEngine / WallpaperPluginHost
│                   PluginSettingsFragment / PluginResources / DynamicPreferenceFactory
├── vulkan/         VKSurfaceView / FrameRateManager
├── utils/          AssetLoader / GLTextureUtils / MathUtils / RawResourceLoader
├── settings/       SettingsActivity / SettingsMainFragment / PluginSettingsActivity
│                   PreviewPreference / WallpaperSettings / MiuiPermissionHelper
├── weather/        WeatherManager (scheduling/cache) + two WeatherSource impls
│                   OpenWeatherSource / CmaWeatherSource / WeatherHttp
│                   WeatherCondition / WeatherState
├── astronomy/      SunCalculator / DayNightResolver / DeviceLocation
├── update/         UpdateHelper / UpdateChecker / UpdateDownloader / VersionInfo
└── wallpaper/      One Plugin / Engine / GL per wallpaper, most also a Scene (grouped by subpackage)
    ├── weatherwallpapers/  Ocean / Windmill
    ├── musicvis/           5 music visualization plugins, shared Scene/GL/assets
    └── ......
```

### Render Paths

`@mermaid
graph TD
    HOST[ProxyWallpaperService] -->|Host render thread| GLES[BasePluginEngine]
    HOST -->|Self-driven engine| VK[VkRendererEngine]
    PREVIEW[Settings and fullscreen previews] --> GLVIEW[GLESPreviewView]
    PREVIEW --> VKVIEW[VKSurfaceView]
    GLES --> GL[GLESScene]
    GLVIEW --> GL
    VK --> DELEGATE[VkRendererDelegate]
    VKVIEW --> DELEGATE
    DELEGATE --> NATIVE[librebornvk.so]
`@

The host render thread handles resize, visibility, offsets, touch and commands for GLES engines in order. Queued touch events are copied and recycled after delivery or when the engine exits. Vulkan engines receive host callbacks and drive their own render loops. During surface teardown, the host requests a stop and waits for a bounded period. A replacement engine starts after the old one has exited.

### Scene/GL Separation Pattern

Most wallpapers keep logic in a separate Scene that GLES or Vulkan renderers can read. WalkAround uses the Android camera pipeline directly.

- **Scene class**: `package-private final class`, handles physics, animation state, entity management — zero Android/GL imports
- **GL class**: `public class extends GLESScene`, handles shader compilation, texture loading, draw calls — no business logic
- **Mat4**: Pure Java matrix math (`orthoM`, `frustumM`, `translateM`, `rotateM`, `multiplyMM`) — the same operations as `android.opengl.Matrix` but **not an Android class**, so a Scene that uses it compiles and runs on the JVM for unit tests. Prefer Mat4 in new Scenes

```mermaid
flowchart LR
    subgraph SCENE[Scene Pure Logic Layer]
        PHYSICS[Particle physics / Entity motion]
        STATE[Animation state updates]
        TOUCH[Touch event handling]
    end
    subgraph GL[GL Pure Render Layer]
        SHADER[Shader compile & link]
        TEX[Texture load & bind]
        VBO[Vertex buffer management]
        DRAW[glDrawArrays calls]
    end
    SCENE -- getSceneData<br/>immutable snapshot --> GL
```

Wallpapers with a standalone logic layer can test state updates on the JVM. Logic that depends on Android APIs may require platform tests.

### Preference Injection

`PluginPrefsInjector` supplies `plugin_{id}` preferences to scenes that implement `setPluginPrefs(SharedPreferences)`. Scenes can also expose `setPluginPrefsProvider` to read preferences from another plugin. R8 rules preserve these reflection entry points.

### GLES Render Engine

`BasePluginEngine` creates EGL once a Surface is available. The first frame binds the context, initializes and resizes the scene, then starts it. The host render thread applies subsequent resize and input callbacks in order and runs GL operations with the context current.

If `eglMakeCurrent` or `eglSwapBuffers` reports `EGL_CONTEXT_LOST`, the render thread releases the old scene and EGL resources, then rebuilds them on a valid Surface. The replacement scene receives the current settings, dimensions and launcher offsets. Consecutive failures are retried at intervals.

`GLESPreviewView` owns a separate preview context. It waits for old EGL teardown before starting a replacement thread. The fullscreen preview can also restart on a retained Surface when it returns to the foreground.

### Vulkan Path

Wallpapers whose `info.json` declares `pluginVk` can switch backends on supported Vulkan devices. `VkRendererEngine` and `VKSurfaceView` use the same `VkRendererDelegate` interface and manage wallpaper and preview lifecycles respectively.

- The shared path uses `VkPassRendererDelegate` to define shaders, passes and per-frame data. `VkPassNative` connects it to `vk_pass_renderer.cpp`, which manages the swapchain, synchronization, pipelines, descriptors and textures. JNI returns resize readiness so a later resize can recover from an initial surface creation failure.
- Fall and Grass still use dedicated JNI renderer implementations. Both paths are built into `librebornvk.so` per ABI.
- The frame loop handles swapchain errors and sustained timeouts. `FrameRateManager` supplies shared pacing controls. Vulkan preview retirement waits for the old render thread before releasing the relevant Surface or device resources in the background.

### MusicVis Architecture

| Plugin | Scene | Audio data |
| --- | --- | --- |
| vis1 | VisualizerScene | PCM |
| vis2 | WaveScene / MusicVisWaveGL | PCM |
| vis3 | WaveScene / MusicVisWaveGL | FFT |
| vis4 | VuScene | PCM |
| vis5 | ManyScene combines both WaveScene modes and VuScene | PCM + FFT |
| vis6 | CircleScene | FFT |

`AudioVisBase` manages audio capture, palettes and presets. `AudioCapture` uses Android Visualizer. The capture thread writes buffers and the render thread reads prepared PCM or FFT data. Spectrum bar height is stored in `plugin_vis3` and uses shared logic for GLES and Vulkan.

### Shared Assets

- [assets/musicvis/](app/src/main/assets/musicvis/) contains shaders, textures and meshes shared by music wallpapers.
- [assets/weatherwallpapers/common/drawable/](app/src/main/assets/weatherwallpapers/common/drawable/) holds shared weather textures for Ocean and Windmill.

### Settings System

`SettingsActivity` shows the carousel, system wallpaper picker and a two-column catalog populated from `assets/*/info.json`. `PluginSettingsActivity` hosts the live preview and draggable settings sheet, and `PluginSettingsFragment` builds controls from `layout.json`. Long-press the wallpaper title to open a portrait or landscape fullscreen preview.

- Each wallpaper uses independent `plugin_{id}` preferences with dependency rules, a reset action and a Vulkan toggle where supported.
- The toolbar menu includes global frame rate, settings export and import, and reset all. `SettingsBackup` reads and writes JSON through the system file picker, covering global preferences, per-plugin preferences and the current wallpaper ID.
- The weather entry manages data sources and diagnostic information. The app also handles permissions, MIUI compatibility and update checks.

### ProGuard Reflection Rules

Group and single-wallpaper builds enable R8 and generate keep rules for the retained reflective classes. Release excludes hidden wallpaper packages at Java compilation.

```proguard
-keepclasseswithmembernames class * { native <methods>; }
-keep public class * extends android.service.wallpaper.WallpaperService
-keep public class * extends android.app.Activity
-keep public class * extends androidx.preference.PreferenceFragmentCompat
-keepclassmembers class * extends com.reandroid.gles.GLESScene {
    public void setPluginPrefs(android.content.SharedPreferences);
}
```

## Project Structure

```
app/src/main/
├── java/com/reandroid/
│   ├── gles/              GLES framework base classes
│   ├── plugin/            Plugin architecture core
│   ├── vulkan/            Vulkan utility classes
│   ├── utils/             Utilities
│   ├── settings/          Settings UI
│   ├── weather/           Weather data layer
│   ├── astronomy/         Sunrise/sunset and day-night resolution (shared by grass / ocean / windmill)
│   ├── update/            Update system
│   └── wallpaper/         All wallpapers (Plugin + Engine + GL each, most also a Scene)
├── assets/
│   ├── {wallpaper}/        Per-wallpaper assets
│   │   ├── drawable/        Texture images
│   │   ├── shaders/GLES/    GLSL shaders
│   │   ├── data/            CSV mesh/vertex data
│   │   ├── language/        Per-wallpaper i18n JSON (13 languages)
│   │   ├── info.json        Plugin metadata
│   │   └── layout.json      Dynamic preference UI definition
│   ├── musicvis/            Shared MusicVis assets
│   └── weatherwallpapers/   Shared weather textures (85 images) for Ocean + Windmill
├── res/
│   ├── xml/               XML configuration
│   ├── values/            Strings (13 languages) / themes / config.xml
│   ├── values-night/      Dark theme
│   ├── layout/            Settings page layouts
│   ├── drawable/          Weather icons / launcher icons
│   └── menu/              Menus
├── jni/                   Vulkan NDK C++ source + Android.mk
├── jniLibs/               Generated native libraries (ignored by Git)
└── shaders/               Vulkan GLSL shader sources (compiled to SPIR-V at build time)
```

## Build Configuration

### Requirements

- Android Studio (latest stable)
- JDK 21
- Android Gradle Plugin 8.7.3 / Gradle 8.10.2
- Android SDK Platform 35
- Android NDK 25.2.9519653 (project-fixed version)
- compileSdk 35 / minSdk 24 / targetSdk 35
- OpenGL ES 3.0 is required by the manifest. Vulkan is optional and depends on device support.

### Build

| Variant | Task | Application ID | Contents |
| --- | --- | --- | --- |
| Release | `:app:assembleRelease` | `com.reandroid.wallpaper` | Full production build, omitting hidden wallpaper assets and same-ID Java packages |
| Debug | `:app:assembleDebug` | `com.reandroid.wallpaper` | Full development build, including hidden wallpaper assets and code |
| Nightly | `:app:assembleNightly` | `com.reandroid.wallpaper.nightly` | Full development build that can coexist with Release |
| Group | `:app:assembleBasic` and peers | `com.reandroid.wallpaper.<group>` | Basic, MTK, MusicVis or Samsung wallpapers with their required shared assets |
| Single wallpaper | `:app:assembleGrass` and peers | `com.reandroid.wallpaper.<id>` | One visible wallpaper and its required shared assets |

Use `gradlew.bat` on Windows or `./gradlew` on macOS and Linux. The full Release APK is written to `app/build/outputs/apk/release/app-release.apk`. A successful `assembleRelease` increments the version name and code in local `gradle.properties` for the next build. The generated APK uses the values read when the build started.

Debug, Release, group and single-wallpaper APK builds use local signing configuration. See [gradle.properties.example](gradle.properties.example). Nightly uses the debug signing key included in the repository.

`preBuild` runs ndk-build with [Android.mk](app/src/main/jni/Android.mk) to generate `librebornvk.so` for `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. The output at `app/src/main/jniLibs/` is ignored by Git. Group and single-wallpaper builds trim Java code with R8 and use the same native library build.
