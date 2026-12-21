<p align="center">
  <img src="app/src/main/res/drawable/ic_launcher_wallpaper.png" width="120" alt="Reborn Android Live Wallpapers"/>
</p>

<h1 align="center">Reborn Android Live Wallpapers</h1>

<p align="center">
  <img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/dynnbw/RE-Android-Live-Wallpapers?style=flat-square&color=green"/>
  <img alt="License" src="https://img.shields.io/badge/License-Apache_2.0-green"/>
  <img alt="Android" src="https://img.shields.io/badge/安卓-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white&color=green"/>
  <img alt="Wallpapers" src="https://img.shields.io/badge/壁纸总数-46-3DDC84?style=flat-square&color=green"/>
 <img alt="Wallpapers" src="https://img.shields.io/github/downloads/dynnbw/RE-Android-Live-Wallpapers/total?logo=github&logoColor=white&label=资源下载数&color=green"/>

<font color=#98FB98>Android 动态壁纸合集，将 AOSP、手机厂商等的经典壁纸从旧渲染管线 移植到 OpenGL ES 3.0 和 Vulkan，在新时代 Android 上继续运行。</font>

>  **语言**：[English](README.md)

>  **快速导航**：[用户使用](#用户指南) · [天气配置](#天气配置) · [音乐可视化](#音乐可视化) · [权限说明](#权限说明) · [性能参考](#性能参考) · [常见问题](#常见问题)　|　[开发者文档](ARCHITECTURE.zh.md) · [贡献指南](CONTRIBUTING.zh.md)

---

# 用户指南

## 安装使用

**下载安装**
1. 从 [GitHub Releases](../../releases) 或 [APKPure](https://apkpure.com/p/com.reandroid.wallpaper) 下载 APK
2. 允许浏览器或文件管理器安装未知应用后安装
3. 支持 Android 7.0（API 24）及以上系统

**设置为壁纸**

方法一（推荐）：打开应用 → 选择壁纸 → 进入设置页 → 点击「设置壁纸」

方法二：打开应用 → 打开壁纸选择器 → 找到"REAndroid 动态壁纸"（部分定制系统可能不提供此入口）

方法三：系统桌面长按 → 背景 → 找到"REAndroid 动态壁纸"（部分定制系统可能不提供此入口）

> 方法一会跳过系统壁纸选择器，直接预览。MIUI 用户首次设置时会弹出权限引导。

点开壁纸卡片即可查看实时预览。向上拖动底部面板可打开该壁纸的设置，长按工具栏上的壁纸标题可选择横屏或竖屏全屏预览。

右上角菜单的「导出设置」和「导入设置」用于备份和恢复全局设置、各壁纸设置和当前壁纸 ID。导入后重新应用壁纸。

## 壁纸清单

正式全量包含 **46 款**壁纸，其中 **43 款**提供 Vulkan 后端。源码中另有 4 款隐藏壁纸，分组包和单壁纸包各自包含对应的壁纸。

| 壁纸 | 类型 | VK | 说明 |
| --- | --- | --- | --- |
| Galaxy | 星空 | ✓ | 旋转星场，色彩渐变 |
| Galaxy4 | 星空 | ✓ | 旋转星场，色彩渐变 |
| NightSky | 星空 | ✓ | 依巴谷星表 9000 真实恒星，陀螺仪追踪，长按加速星轨 |
| Microbes | 粒子 | ✓ | 微生物群体 AI，触摸投喂食物，繁殖/死亡循环 |
| Grass | 自然 | ✓ | 风吹草动，日食/月相，支持天气联动 |
| WildWorld | 自然 | ✓ | 远古世界，火山/恐龙/翼龙/火球 |
| WalkAround | 自然 | | 相机透视，所见即所得 |
| Cube | 3D | ✓ | 8 种线框形状，3D 旋转，触摸拖拽 |
| Forest | 自然 | ✓ | 森林视差滚动 |
| DeepSea | 自然 | ✓ | 深海水母群，陀螺仪追踪视角 |
| BlueSea | 自然 | ✓ | 水母漂浮，粒子上升，触摸点亮 |
| Fall | 自然 | ✓ | 秋叶飘落，水面涟漪 |
| Ocean | 天气 | ✓ | 海洋天气壁纸，波浪/云层/降水联动 |
| Windmill | 天气 | ✓ | 风车天气壁纸，根据天气改变风车转速和天空 |
| Nexus | 特效 | ✓ | 脉冲光晕 |
| PhaseBeam | 特效 | ✓ | 相位光束，HSL 调色 |
| NoiseField | 特效 | ✓ | Perlin 噪声粒子，触摸产生扰动 |
| HoloSpiral | 特效 | ✓ | 全息螺旋，3D 透视旋转 |
| MagicSmoke | 特效 | ✓ | 多层烟雾叠加，迷幻效果 |
| Aurora1 | 极光 | ✓ | 北极光，99 帧光晕动画 |
| Aurora2 | 极光 | ✓ | 北极光第二版，色彩更加绚烂 |
| Fireworks | 特效 | ✓ | 烟花粒子，触摸发射烟花 |
| LuminousDots | 特效 | ✓ | 发光粒子点阵 |
| 散景彩虹 | 特效 | ✓ | 彩虹散景光斑，点击生成，随屏滚动 |
| 蒲公英 | 自然 | ✓ | 蒲公英随风摇摆，点击吹散种子，花头随电量枯荣，可调 1–10 株 |
| 海浪 | 特效 | ✓ | 珊瑚海床上的焦散与反射，水面随桌面轻微起伏 |
| CosmicFlow | 特效 | ✓ | 灰底波纹 + GPU 噪声流场，8 种主题配色 |
| Silk | 特效 | ✓ | 流动的丝带，3 种主题配色 |
| Droid | 特效 | ✓ | 拆成部件的安卓机器人，受重力/加速度/触摸驱动（应用内名为「坠落的安卓机器人」） |
| PolarClock | 时钟 | ✓ | 极地时钟，三种调色板风格 |
| NixieTube | 时钟 | ✓ | 辉光管数码时钟，音频响应 |
| Chroma | 特效 | ✓ | 缓慢漂移的彩虹色带 |
| 连接（Connection） | 特效 | ✓ | 彩色圆环显示 Wi-Fi 网络及状态 |
| Flow | 特效 | ✓ | 流动的光影帷幔 |
| 荧光（Fluorescence） | 特效 | ✓ | 彩色发光点在暗色背景上漂浮、脉动 |
| 光之层（Layers of Light） | 特效 | ✓ | 层叠发光条纹 |
| 荧光（Luminescence） | 特效 | ✓ | 矩阵网格背后的流动光辉 |
| 3D 蘑菇 | 自然 | | 3D 蘑菇丛、蝴蝶和流动的水面 |
| 地震波（Seismo） | 传感器 | | 用波形显示设备加速度 |
| 火花（Sparks） | 特效 | ✓ | 移动光轨交会时产生火花 |
| vis1 | 音乐 | ✓ | 音频可视化 — 单线波形（AOSP Visualizer） |
| vis2 | 音乐 | ✓ | 声波，显示 PCM 波形 |
| vis3 | 音乐 | ✓ | 频谱，显示可调高度的 FFT 频谱条 |
| vis4 | 音乐 | ✓ | 音频可视化 — VU 表头风格 |
| vis5 | 音乐 | ✓ | 音频可视化 — 波形 + VU 组合 |
| vis6 | 音乐 | ✓ | 音频可视化 — 圆形频谱 |

## 功能亮点

与 AOSP/MediaTek 原版壁纸相比：
- **兼容新系统**：原版依赖 RenderScript（Android 12+ 已废弃），这里全部用 GLES/Vulkan 重写
- **独立设置**：每个壁纸有独立的设置页面，调整粒子数、颜色、动画速度等
- **天气联动**：Grass、Ocean、Windmill 可根据真实天气改变画面；内置三路数据源，其中 Open-Meteo 和中国气象局无需 API Key
- **音乐可视化**：6 种音频可视化壁纸，播放音乐时壁纸随节奏变化
- **Vulkan 后端**：43 款壁纸可选 Vulkan 渲染（见壁纸清单的 VK 列）

## 天气配置

Grass（动态草地）、Ocean（海洋天气）、Windmill（风车）三个壁纸支持根据真实天气改变画面效果：晴天阳光明媚、阴天云层加厚、下雨/下雪有粒子效果。

应用内置三路天气数据源，点工具栏天气图标 →「**天气数据源**」切换：

| 数据源 | 密钥 | 可用地区 |
|---|---|---|
| Open-Meteo | **不需要** | 全球 |
| 中国气象局（中国天气网） | **不需要** | 仅中国大陆 |
| OpenWeather | 需自行申请 | 全球 |

### Open-Meteo（默认）

**默认就是这一路**；点工具栏天气图标 →「天气数据源」可以切换。**不用注册任何账号**。一次请求同时拿到实时天气、当天最低/最高温与日出日落。

### 中国气象局（大陆用户）

点工具栏天气图标 →「天气数据源」→ 选「中国气象局」，**不用注册任何账号**。

> 这一路的观测数据只有大陆站点才有，判定看的**系统地区**：地区不是中国大陆（港澳台同理）时这一项为灰色不可选，取数也会自动回退到 OpenWeather。
> 带着大陆地区出国时会取不到数据，画面保持上一次的结果。
> 另外，国内网络访问 OpenWeather 经常超时，所以大陆用户用这一路通常更稳。

### OpenWeather

1. 打开 [OpenWeatherMap 注册页](https://home.openweathermap.org/users/sign_up)，注册免费账号
2. 登录后进入 [API Keys](https://home.openweathermap.org/api_keys)，复制默认 Key
3. 点工具栏天气图标 →「天气数据源」→ OpenWeather 那一行的「**配置API**」→ 粘贴 Key → 确定
4. 回到主页面，天气图标应显示当前天气状况

同一行还有「**教程**」，是注册与配置的完整图文步骤。免费额度为每天 1000 次调用。

三路都默认每 30 分钟更新一次（可在「更新间隔」中改为 15/30/60/180 分钟）。没有可用数据源时（既没填 Key、也没选中国气象局），天气壁纸仍可正常使用，只是不随真实天气变化。

**调试**：长按天气图标可手动覆盖天气状态（晴朗/多云/雨/雪等 10 种），方便测试壁纸在不同天气下的表现。

## 音乐可视化

vis1–vis6 是六款随音频变化的壁纸。选择一款并授予「录音」权限，即可查看播放音频时的效果。

| 插件 | 应用内名称 | 音频数据 |
| --- | --- | --- |
| vis1 | 可视化器 | PCM 波形 |
| vis2 | 声波 | PCM 波形 |
| vis3 | 频谱 | FFT 频谱 |
| vis4 | VU 计 | PCM 音量 |
| vis5 | 缤纷 | PCM 波形和音量，以及 FFT 频谱 |
| vis6 | 环形频谱 | FFT 频谱 |

「频谱」的「频谱条高度」可在 25 到 200 之间调节，100 为原始高度。「跟随系统音量」是独立的开关，用于让效果随媒体音量变化。

## 权限说明

| 权限 | 使用者 | 用途 |
| --- | --- | --- |
| 精确或粗略定位 | Grass、NightSky、Ocean、Windmill | 获取本地天气或计算当地天象 |
| 相机 | WalkAround | 将相机画面用作壁纸背景 |
| 录音 | vis1–vis6、NixieTube | 提供随音频变化的效果 |
| 网络和网络状态 | 天气、更新检查 | 获取天气和版本信息，判断网络状态 |
| Wi-Fi 状态 | Connection | 显示应用可读取的 Wi-Fi 信息 |

自定义背景通过系统文件选择器授权读取选中的图片。动态壁纸服务由 Android 系统使用 `BIND_WALLPAPER` 权限绑定。

## 性能参考

不同壁纸的硬件消耗差异较大，供参考：

| 级别 | 壁纸 | 说明 |
| --- | --- | --- |
| 低功耗 | PolarClock, HoloSpiral, Forest | 静态为主，仅少量动画更新 |
| 中等 | Ocean, Windmill, Aurora1/2, Cube, DeepSea, BlueSea, Nexus, PhaseBeam, NoiseField, MagicSmoke, WalkAround, WildWorld | 有持续动画或粒子，但负载可控 |
| 高功耗 | Galaxy, Galaxy4, NightSky, Microbes, Grass, Fall, Fireworks, vis2–6 | 大量粒子/实体 AI/音频实时处理 |

**省电：**
- 通过壁纸设置页降低粒子数量、减少草叶数等
- 全局帧率设置为 30 FPS（设置页右上角菜单 → 全局帧率）
- 支持 Vulkan 的壁纸（见壁纸清单的 VK 列）可尝试开启 Vulkan 渲染
- 天气联动功能可以关闭（Grass 设置页 → 关闭"启用天气效果"）

## 常见问题

**Q: 无法打开壁纸预览界面**
MIUI/HyperOS 用户需要在系统设置中授予"动态壁纸服务"权限。应用首次检测到 MIUI 会自动弹出引导。

**Q: 天气不显示 / 显示不正确？**
检查：① 数据源选得对不对 —— Open-Meteo 与「中国气象局」都不需要密钥（前者全球可用，后者仅大陆）② 选 OpenWeather 的话 Key 有没有填对（工具栏天气图标 →「天气数据源」→ OpenWeather →「配置API」）③ 是否给予位置权限 ④ 网络是否正常，**国内网络经常连不上 OpenWeather**，这也是内置了另外两路数据源的原因 ⑤ 免费额度是否用完（1000 次/天）。长按天气图标可查看上次刷新时间

**Q: Vulkan 开关为什么看不到？**
提供 Vulkan 后端的壁纸会显示开关，设备不支持时开关会置灰。OpenGL ES 是默认后端。

**Q: 音乐可视化没有反应？**
确认：① 已授予录音权限 ② 正在播放音频（媒体音量不为零）

**Q: 全局帧率设置多少合适？**
默认 60 FPS 适合大多数设备。低端机建议 24 FPS。高刷新率屏幕可选 90/120 FPS。注意：帧率越高越耗电。

---

# 开发文档

架构、渲染路径、Vulkan 与 MusicVis 实现、各 schema 的权威说明，都移到了 **[ARCHITECTURE.zh.md](ARCHITECTURE.zh.md)**。

贡献代码（代码约定、设置读取、多语言、验证清单、提交约定）见 [CONTRIBUTING.zh.md](CONTRIBUTING.zh.md)。

## 许可证

项目代码采用 [Apache-2.0](LICENSE)。第三方素材的出处以各壁纸目录的 `NOTICE.md` 为准，详见 [素材来源](NOTICE.md)。
