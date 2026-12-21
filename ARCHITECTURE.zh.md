# 架构文档

>  **语言**：[English](ARCHITECTURE.md)

> 本文是 [README](README.zh.md) 开发文档的展开。用户向的安装、配置与常见问题见 README；
> 贡献代码要遵守的约定见 [CONTRIBUTING.zh.md](CONTRIBUTING.zh.md)。

## 核心架构

### 插件三层接口

每个壁纸实现三个接口，由 ProxyWallpaperService 驱动生命周期：

```
WallpaperPlugin          → 插件工厂：getId() / createEngine() / release()
WallpaperEngine          → 渲染引擎：onCreate() / drawFrame() / onSurfaceChanged() / onTouchEvent() ...
WallpaperPluginHost      → 宿主机服务：getSharedPreferences() / getSharedPreferences(pluginId) / getContext()
```

- **WallpaperPlugin** — 无参构造函数，由 ProxyWallpaperService 通过 `Class.forName()` 反射实例化
- **WallpaperEngine** — 管理自己的 EGL/Vulkan 上下文，接收所有 Surface 生命周期回调
- **WallpaperPluginHost** — 提供 `plugin_{id}` 隔离 SharedPreferences 和 ApplicationContext

### ProxyWallpaperService 调度逻辑

```
用户选择壁纸 → setActivePlugin(ctx, pluginId) → 写入 proxy_wallpaper prefs
系统创建壁纸 → ProxyWallpaperService.onCreateEngine()
  → 读取 pluginId
  → 打开 assets/{pluginId}/info.json → 读取 plugin 类名
  → 检查 plugin_{pluginId} prefs 中 use_vulkan 开关
  → use_vulkan 已开启、声明了 pluginVk 且设备支持 Vulkan 时使用 VK 类名
  → Class.forName() 实例化 WallpaperPlugin
  → plugin.createEngine(context, host) 创建 WallpaperEngine
  → ProxyEngine 转发回调，按引擎类型管理渲染线程
```

### 语言资源解析链

设置页面的控件标签翻译来源是 `assets/{pluginId}/language/{locale}.json`，解析优先级：

1. 全 locale tag（如 `zh-rCN`）→ `PluginResources.loadLanguage(ctx, pluginId, "zh-rCN")`
2. 仅语言代码（如 `zh`）→ `loadLanguage(ctx, pluginId, "zh")`
3. 默认英文 → `loadLanguage(ctx, pluginId, "default")`

`layout.json` 中的 `title` / `summary` 字段存储的是 **language JSON 的 lookup key**（如 `"pref_grass_enabled"`），不是显示文本，也不是 `@string/` 引用。`DynamicPreferenceFactory` 先调 `resolveLang()` 查 language JSON，再调 `resolveStringRef()` 兜底处理残留的 `@string/` 引用。

### info.json Schema

每个 `assets/{pluginId}/info.json`：

```json
{
  "plugin": "com.reandroid.wallpaper.xxx.XxxPlugin",
  "pluginVk": "com.reandroid.wallpaper.xxx.XxxVKPlugin",
  "previewClass": "com.reandroid.wallpaper.xxx.XxxGL",
  "permissions": ["ACCESS_FINE_LOCATION", "CAMERA"],
  "useLegacySettings": false
}
```

| 字段 | 必需 | 说明 |
| --- | --- | --- |
| `label` | | 可选名称，优先级依次是字面名称、本地化 `title`、`@string/` 资源、插件 ID。 |
| `plugin` | ✔ | GLES 插件类全限定名 |
| `pluginVk` | | Vulkan 插件类全限定名（有此字段时设置页显示 VK 开关） |
| `previewClass` | | 设置页实时预览的 GL 类，也可以是 Scene 类（vis2/vis3 就是直接指向 Scene） |
| `permissions` | | 运行时权限列表，API 常量名 |
| `hidden` | | `true` 时不在设置列表显示，正式全量包省略该壁纸的资产和同 ID Java 包 |
| `fragment` | | 旧版设置页的 Fragment 类（不配 `plugin` 时使用） |
| `useLegacySettings` | | `true` 时不走插件设置路径，改用 `fragment`。**当前没有壁纸使用**（PolarClock 早年用过，已迁到插件路径） |

### layout.json Schema

每个 `assets/{pluginId}/layout.json`：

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

| 字段 | 适用类型 | 说明 |
| --- | --- | --- |
| `type` | 全部 | `switch` / `seekbar` / `list` / `color` / `button` / `group` |
| `key` | 全部 | SharedPreferences 键名 |
| `title` | 全部 | language JSON lookup key |
| `summary` | 全部 | language JSON lookup key（可选） |
| `default` | 全部 | 默认值（switch: bool；seekbar/list: 数字或字符串；color: `#RRGGBB` 十六进制串） |
| `min`, `max` | seekbar | 取值范围 |
| `values` | list | 存储值数组 |
| `labels` | list | 显示标签数组（可 `@string/` 引用，也支持 `{key}_label_{value}` 模式） |
| `dependency` | 全部 | 父开关开启或列表值匹配 `key=value` 时可用 |
| `disableOn` | 全部 | 父开关开启或列表值匹配 `key=value` 时禁用 |
| `action` | button | `pickBackground`（图片选择）或 `resetBackground`（恢复默认） |
| `prefs` | group | 分组内的控件。分组仅放在顶层。 |

### 包结构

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
├── weather/        WeatherManager（调度/缓存）+ WeatherSource 三路实现
│                   OpenWeatherSource / CmaWeatherSource / OpenMeteoSource
│                   WeatherHttp / WeatherCondition / WeatherState
├── astronomy/      SunCalculator / DayNightResolver / DeviceLocation
├── update/         UpdateHelper / UpdateChecker / UpdateDownloader / VersionInfo
└── wallpaper/      每壁纸一组 Plugin / Engine / GL，多数另有 Scene（按子包划分）
    ├── weatherwallpapers/  Ocean / Windmill
    ├── musicvis/           5 个音乐可视化插件，共享 Scene/GL/资产
    └── ......
```

### 渲染路径

`@mermaid
graph TD
    HOST[ProxyWallpaperService] -->|宿主渲染线程| GLES[BasePluginEngine]
    HOST -->|引擎自驱动| VK[VkRendererEngine]
    PREVIEW[设置页和全屏预览] --> GLVIEW[GLESPreviewView]
    PREVIEW --> VKVIEW[VKSurfaceView]
    GLES --> GL[GLESScene]
    GLVIEW --> GL
    VK --> DELEGATE[VkRendererDelegate]
    VKVIEW --> DELEGATE
    DELEGATE --> NATIVE[librebornvk.so]
`@

GLES 引擎的尺寸、可见性、偏移、触摸和指令会按顺序交给宿主渲染线程。排队后的触摸事件使用副本，派发后或引擎退出时回收。Vulkan 引擎接收宿主回调，自行驱动帧循环。Surface 销毁时宿主发出停止请求并限时等待，旧引擎退出后才创建替代引擎。

### Scene/GL 分离模式

多数壁纸将逻辑状态放在独立 Scene 中，由 GLES 和 Vulkan 渲染器读取。WalkAround 直接使用 Android 相机管线。

- **Scene 类**：`package-private final class`，负责物理模拟、动画状态、实体管理，零 Android/GL 导入
- **GL 类**：`public class extends GLESScene`，负责 shader 编译、纹理加载、绘制调用，不包含业务逻辑
- **Mat4**：纯 Java 矩阵运算（`orthoM`、`frustumM`、`translateM`、`rotateM`、`multiplyMM`），作用与 `android.opengl.Matrix` 相同但**不是 Android 类** —— 用它的 Scene 可以在 JVM 上直接编译运行、写单元测试。新 Scene 优先使用 Mat4

```mermaid
flowchart LR
    subgraph SCENE[Scene 纯逻辑层]
        PHYSICS[粒子物理 / 实体运动]
        STATE[动画状态更新]
        TOUCH[触摸事件处理]
    end
    subgraph GL[GL 纯渲染层]
        SHADER[Shader 编译链接]
        TEX[纹理加载绑定]
        VBO[Vertex buffer 管理]
        DRAW[glDrawArrays 调用]
    end
    SCENE -- getSceneData<br/>不可变数据快照 --> GL
```

支持独立逻辑层的壁纸可以在 JVM 中测试状态更新。依赖 Android 框架的逻辑应按实际依赖选择测试方式。

### 预置注入

`PluginPrefsInjector` 向实现了 `setPluginPrefs(SharedPreferences)` 的场景注入 `plugin_{id}` 设置，并可通过 `setPluginPrefsProvider` 提供跨插件读取。R8 规则保留这些反射入口。

### GLES 渲染引擎

`BasePluginEngine` 在 Surface 可用后创建 EGL，首次绘制绑定上下文，再初始化场景、应用尺寸并启动。宿主线程按顺序应用后续尺寸和输入，绘制时才执行依赖当前上下文的 GL 操作。

`eglMakeCurrent` 或 `eglSwapBuffers` 报告 `EGL_CONTEXT_LOST` 后，渲染线程释放旧场景和 EGL，在仍有效的 Surface 上重建。新场景重新注入设置并恢复尺寸与桌面偏移。连续失败会间隔重试。

`GLESPreviewView` 单独管理预览上下文。Surface 重建时先完成旧线程的 EGL 清理，再启动替代线程。全屏预览返回前台时也可重启保留的 Surface。

### Vulkan 路径

`info.json` 声明 `pluginVk` 的壁纸可以在支持 Vulkan 的设备上切换后端。`VkRendererEngine` 和 `VKSurfaceView` 共用 `VkRendererDelegate` 接口，分别负责桌面引擎和预览的生命周期。

- 通用路径由 `VkPassRendererDelegate` 描述着色器、pass 和每帧数据，经 `VkPassNative` 调用 `vk_pass_renderer.cpp`。Native 负责 swapchain、同步、pipeline、描述符和纹理。Surface 尺寸变化结果经 JNI 回传，首次创建失败后可以在后续尺寸回调中恢复。
- Fall 和 Grass 仍使用专用 JNI 渲染实现。通用路径和专用路径一起编入每个 ABI 的 `librebornvk.so`。
- 帧循环处理交换链异常和持续超时，`FrameRateManager` 提供两类引擎共享的帧率控制。Vulkan 预览退役时等待旧渲染线程退出，再在后台释放相应的 Surface 或设备资源。

### MusicVis 架构

| 插件 | 场景 | 音频数据 |
| --- | --- | --- |
| vis1 | VisualizerScene | PCM |
| vis2 | WaveScene / MusicVisWaveGL | PCM |
| vis3 | WaveScene / MusicVisWaveGL | FFT |
| vis4 | VuScene | PCM |
| vis5 | ManyScene，组合两种 WaveScene 和 VuScene | PCM + FFT |
| vis6 | CircleScene | FFT |

`AudioVisBase` 管理音频捕获生命周期、配色和预设。`AudioCapture` 使用 Android Visualizer，捕获线程写入缓冲区，渲染线程读取已准备的 PCM 或 FFT 数据。Spectrum 的条高设置保存在 `plugin_vis3` 中，GLES 与 Vulkan 共用逻辑。

### 共享资产

- [assets/musicvis/](app/src/main/assets/musicvis/) 包含多款音乐壁纸共享的着色器、纹理和网格数据。
- [assets/weatherwallpapers/common/drawable/](app/src/main/assets/weatherwallpapers/common/drawable/) 包含 Ocean 和 Windmill 共用的天气纹理。

### 设置系统

`SettingsActivity` 展示轮播、系统壁纸选择器和两列壁纸网格，从 `assets/*/info.json` 发现壁纸。`PluginSettingsActivity` 承载实时预览和可拖动的设置面板，`PluginSettingsFragment` 读取 `layout.json` 生成偏好控件。长按壁纸标题可选择横屏或竖屏的全屏预览。

- 每款壁纸使用独立的 `plugin_{id}` 设置，支持依赖控制、恢复默认和设备支持时切换 Vulkan。
- 工具栏菜单提供全局帧率、设置导入和导出，以及恢复全部默认配置。`SettingsBackup` 通过系统文件选择器读写 JSON，包含全局设置、各插件设置和当前壁纸 ID。
- 天气入口管理数据源与调试信息，应用包含权限请求、MIUI 适配和更新检查。

### ProGuard 反射规则

分组和单壁纸变体启用 R8，并为保留的壁纸生成额外的反射类保留规则。Release 通过 Java 编译排除隐藏壁纸包。

```proguard
-keepclasseswithmembernames class * { native <methods>; }
-keep public class * extends android.service.wallpaper.WallpaperService
-keep public class * extends android.app.Activity
-keep public class * extends androidx.preference.PreferenceFragmentCompat
-keepclassmembers class * extends com.reandroid.gles.GLESScene {
    public void setPluginPrefs(android.content.SharedPreferences);
}
```

## 项目结构

```
app/src/main/
├── java/com/reandroid/
│   ├── gles/              GLES 框架基类
│   ├── plugin/            插件架构核心
│   ├── vulkan/            Vulkan 工具类
│   ├── utils/             工具类
│   ├── settings/          设置 UI
│   ├── weather/           天气数据层
│   ├── astronomy/         日出日落与昼夜判定（grass / ocean / windmill 共用）
│   ├── update/            更新系统
│   └── wallpaper/         所有壁纸（每壁纸 Plugin + Engine + GL，多数另有 Scene）
├── assets/
│   ├── {wallpaper}/        每个壁纸独立资产
│   │   ├── drawable/        纹理图片
│   │   ├── shaders/GLES/    GLSL 着色器
│   │   ├── data/            CSV 网格/顶点数据
│   │   ├── language/        每壁纸多语言 JSON（13 种语言）
│   │   ├── info.json        插件元数据
│   │   └── layout.json      动态偏好界面定义
│   ├── musicvis/            MusicVis 共用资产
│   └── weatherwallpapers/   Ocean + Windmill 共享天气纹理（85 张）
├── res/
│   ├── xml/               XML 配置
│   ├── values/            字符串（13 种语言）/ 主题 / config.xml
│   ├── values-night/      暗色主题
│   ├── layout/            设置页布局
│   ├── drawable/          天气图标 / 启动图标
│   └── menu/              菜单
├── jni/                   Vulkan NDK C++ 源码 + Android.mk
├── jniLibs/               ndk-build 产物（不进仓库，构建时生成）
└── shaders/               Vulkan GLSL 着色器源码（构建时编译为 SPIR-V）
```

## 构建配置

### 环境要求

- Android Studio（最新稳定版）
- JDK 21
- Android Gradle Plugin 8.7.3 / Gradle 8.10.2
- Android SDK Platform 35
- Android NDK 25.2.9519653（项目固定版本）
- compileSdk 35 / minSdk 24 / targetSdk 35
- Manifest 要求 OpenGL ES 3.0。Vulkan 是可选后端，取决于设备支持。

### 构建

| 变体 | 任务 | 包名 | 内容 |
| --- | --- | --- | --- |
| Release | `:app:assembleRelease` | `com.reandroid.wallpaper` | 正式全量包，省略隐藏资产和同 ID 的 Java 包 |
| Debug | `:app:assembleDebug` | `com.reandroid.wallpaper` | 开发全量包，保留隐藏壁纸资产和代码 |
| Nightly | `:app:assembleNightly` | `com.reandroid.wallpaper.nightly` | 可与正式版并存的开发全量包 |
| 分组 | `:app:assembleBasic` 等 | `com.reandroid.wallpaper.<group>` | Basic、MTK、MusicVis、Samsung 各组及其所需共享资产 |
| 单壁纸 | `:app:assembleGrass` 等 | `com.reandroid.wallpaper.<id>` | 可见壁纸单独打包，包含所需共享资产 |

Windows 用 `gradlew.bat`，macOS 和 Linux 用 `./gradlew`。全量 Release APK 位于 `app/build/outputs/apk/release/app-release.apk`。`assembleRelease` 成功后会递增本地 `gradle.properties` 中的版本名和版本号，产出的 APK 使用构建开始时读到的版本。

Debug、Release、分组及单壁纸的 APK 构建使用本地签名配置，可参照 [gradle.properties.example](gradle.properties.example)。Nightly 使用仓库里的调试签名。

`preBuild` 通过 [Android.mk](app/src/main/jni/Android.mk) 调用 ndk-build，为 `arm64-v8a`、`armeabi-v7a`、`x86` 和 `x86_64` 生成 `librebornvk.so`。`app/src/main/jniLibs/` 是 Git 忽略的构建输出目录。分组和单壁纸使用 R8 裁切 Java 代码，共用同一个原生库构建。
