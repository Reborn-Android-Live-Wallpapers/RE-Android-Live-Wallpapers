<p align="center">
  <img src="app/src/main/res/drawable/ic_launcher_wallpaper.png" width="120" alt="Reborn Android Live Wallpapers"/>
</p>

<h1 align="center">Reborn Android Live Wallpapers</h1>

<p align="center">
  <img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/dynnbw/RE-Android-Live-Wallpapers?style=flat-square&color=green"/>
  <img alt="License" src="https://img.shields.io/badge/License-Apache_2.0-green"/>
  <img alt="Android" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white&color=green"/>
  <img alt="Wallpapers" src="https://img.shields.io/badge/Wallpapers-46-3DDC84?style=flat-square&color=green"/>
   <img alt="Wallpapers" src="https://img.shields.io/github/downloads/dynnbw/RE-Android-Live-Wallpapers/total?logo=github&logoColor=white&label=Release%20downloads&color=green"/>
</p>

<font color=#98FB98>An Android live wallpaper collection that ports classic AOSP and vendor wallpapers from legacy graphics pipelines to OpenGL ES 3.0 and Vulkan, allowing them to run on modern Android versions.</font>

>  **Language**：[简体中文](README.zh.md)

> **Quick Navigation**: [User Guide](#user-guide) · [Installation](#installation) · [Weather Setup](#weather-setup) · [Music Visualization](#music-visualization) · [Permissions](#permissions) · [Performance Reference](#performance-reference) · [FAQ](#faq) 　|　 [Developer Docs](ARCHITECTURE.md) · [Contributing](CONTRIBUTING.md)

---

<a id="user-guide"></a>
# User Guide

## Installation

**Download & Install**
1. Download the APK from [GitHub Releases](../../releases) or [APKPure](https://apkpure.com/p/com.reandroid.wallpaper)
2. Allow "Install unknown apps" permission for your browser/file manager, then install
3. Supports Android 7.0 (API 24) and above

**Setting as Wallpaper**

Method 1 (recommended): Open the app → select a wallpaper → enter its settings page → tap "Set as wallpaper"

Method 2: Open the app → open wallpaper picker → find "REAndroid Live Wallpapers" (may not work on heavily customized Chinese ROMs)

Method 3: Long-press home screen → Wallpapers → find "REAndroid Live Wallpapers" (may not work on heavily customized Chinese ROMs)

> Method 1 skips the system wallpaper picker and goes directly to preview. MIUI users will see a permission guide popup on first setup.

**Each wallpaper has its own settings.** Open a tile for a live preview, then swipe the bottom sheet up to see its controls. Long-press the wallpaper title in the toolbar to choose portrait or landscape fullscreen preview.

Use **Export settings** or **Import settings** in the overflow menu to back up or restore global preferences, per-wallpaper preferences and the selected wallpaper ID. Reapply the wallpaper after importing.

## Wallpaper List

The full release includes **46** wallpapers, **43** of which offer Vulkan. Four hidden wallpapers are kept in the source tree. Group and single-wallpaper builds contain a subset.

| Wallpaper | Type | VK | Description |
| --- | --- | --- | --- |
| Galaxy | Starfield | ✓ | Rotating star field, color gradients |
| Galaxy4 | Starfield | ✓ | Rotating star field, color gradients |
| NightSky | Starfield | ✓ | 9,000 real stars from the Hipparcos catalog, gyroscope tracking, long-press to accelerate star trails |
| Microbes | Particles | ✓ | Microbial swarm AI, touch to feed, reproduction/death cycle |
| Grass | Nature | ✓ | Wind-blown grass, solar/lunar eclipses, weather integration |
| WildWorld | Nature | ✓ | Prehistoric world with volcanoes, dinosaurs, pterosaurs, fireballs |
| WalkAround | Nature | | Camera perspective — what you see is what you get |
| Cube | 3D | ✓ | 8 wireframe shapes, 3D rotation, touch drag |
| Forest | Nature | ✓ | Forest with parallax scrolling |
| DeepSea | Nature | ✓ | Deep-sea jellyfish swarm, gyroscope tracking |
| BlueSea | Nature | ✓ | Floating jellyfish, rising particles, tap to light up |
| Fall | Nature | ✓ | Falling autumn leaves, water ripples |
| Ocean | Weather | ✓ | Ocean weather wallpaper — waves/clouds/precipitation linked to real weather |
| Windmill | Weather | ✓ | Windmill weather wallpaper — wind speed and sky change with weather |
| Nexus | Effects | ✓ | Pulsed halo |
| PhaseBeam | Effects | ✓ | Phase beam, HSL color tuning |
| NoiseField | Effects | ✓ | Perlin noise particles, touch perturbation |
| HoloSpiral | Effects | ✓ | Holographic spiral, 3D perspective rotation |
| MagicSmoke | Effects | ✓ | Multi-layer smoke blending, psychedelic effect |
| Aurora1 | Aurora | ✓ | Northern lights, 99-frame glow animation |
| Aurora2 | Aurora | ✓ | Northern lights v2, more brilliant colors |
| Fireworks | Effects | ✓ | Firework particles, tap to launch |
| LuminousDots | Effects | ✓ | Luminous particle field |
| Bokeh Rainbow | Effects | ✓ | Rainbow bokeh spots, tap to spawn, scrolls with the launcher |
| Dandelion | Nature | ✓ | Dandelions swaying in the wind, tap to blow the seeds away, flower heads change with battery level, 1–10 plants |
| Ocean Waves | Effects | ✓ | Caustics and reflections over a coral seabed, the water drifts with the launcher |
| CosmicFlow | Effects | ✓ | Grey ripple background with a GPU noise flow field, 8 colour themes |
| Silk | Effects | ✓ | Flowing silk ribbons, 3 colour themes |
| Droid | Effects | ✓ | Android robots in parts, driven by gravity, acceleration and touch (listed in the app as "Shake Them All") |
| PolarClock | Clock | ✓ | Polar clock, three palette styles |
| NixieTube | Clock | ✓ | Nixie tube clock, audio-reactive |
| Chroma | Effects | ✓ | Rainbow ribbon with a slow drifting shimmer |
| Connection | Effects | ✓ | Colored rings represent Wi-Fi networks and their status |
| Flow | Effects | ✓ | Drapes of light in motion |
| Fluorescence | Effects | ✓ | Colored dots drift and pulse on a dark background |
| Layers of Light | Effects | ✓ | Moving layers of luminous stripes |
| Luminescence | Effects | ✓ | Light moves behind a matrix grid |
| 3D Mushroom | Nature | | A 3D mushroom grove with butterflies and moving water |
| Seismo | Sensors | | Plots device acceleration as a seismograph |
| Sparks | Effects | ✓ | Moving light trails emit sparks where they cross |
| vis1 | Music | ✓ | Audio visualization — single-line trace (AOSP Visualizer) |
| vis2 | Music | ✓ | Waveform — PCM audio trace |
| vis3 | Music | ✓ | Spectrum — FFT bars with adjustable height |
| vis4 | Music | ✓ | Audio visualization — VU meter style |
| vis5 | Music | ✓ | Audio visualization — Waveform + VU combo |
| vis6 | Music | ✓ | Audio visualization — Circular spectrum |

## Feature Highlights

Compared to the original AOSP/MediaTek wallpapers:
- **Modern OS Compatibility**: Originals relied on RenderScript (deprecated in Android 12+). Everything is rewritten in GLES/Vulkan.
- **Independent Settings**: Each wallpaper has its own settings page — adjust particle count, color, animation speed, etc.
- **Weather Integration**: Grass, Ocean, and Windmill change visuals based on real weather with three providers. Open-Meteo and the China Meteorological Administration source work without an API key.
- **Music Visualization**: 6 audio visualization wallpapers — wallpapers react to music in real time.
- **Vulkan Backend**: 43 wallpapers support optional Vulkan rendering (see the VK column in the wallpaper list).

<a id="weather-setup"></a>
## Weather Setup

Three wallpapers — Grass (dynamic meadow), Ocean (ocean weather), Windmill — can change their visuals based on real weather: sunny skies, thicker clouds on overcast days, rain/snow particle effects.

Three weather sources are built in. Switch between them via the weather icon in the toolbar → "**Weather Source**":

| Source | Key | Coverage |
|---|---|---|
| Open-Meteo | **None needed** | Worldwide |
| China Meteorological Administration (weather.com.cn) | **None needed** | Mainland China only |
| OpenWeather | You apply for one | Worldwide |

### Open-Meteo (default)

This is the default; switch sources from the weather icon → "Weather Source". **No account, no key.** One request returns the current weather, the day's high and low, and sunrise and sunset.

### China Meteorological Administration (mainland China)

This is the default; switch sources from the weather icon → "Weather Source". **No account, no key.**

> Its observations only exist for mainland stations, and the gate is the **system region**: when that is not mainland China (Hong Kong, Macao and Taiwan included) the entry is greyed out and fetching falls back to OpenWeather.
> Travelling abroad with the region still set to mainland China yields no data — the last reading stays on screen.
> Separately, OpenWeather is frequently unreachable from mainland networks (connections time out in practice), so this source is usually the more reliable one there.

### OpenWeather

1. Open the [OpenWeatherMap sign-up page](https://home.openweathermap.org/users/sign_up) and register a free account
2. After login, go to [API Keys](https://home.openweathermap.org/api_keys) and copy the default key
3. Tap the weather icon → "Weather Source" → "**Configure API**" on the OpenWeather row → paste your key → confirm
4. Return to the main screen — the weather icon should display current weather conditions

That row also carries "**Guide**", a step-by-step walkthrough of registering and configuring. Free tier: 1,000 calls/day.

Both sources default to a 30-minute update interval (changeable to 15/30/60/180 min in "Update Interval"). With no usable source (no key filled in and the China source not selected), the weather wallpapers still work — they just don't follow real weather.

**Debugging**: Long-press the weather icon to manually override weather conditions (clear/cloudy/rain/snow etc. — 10 presets), useful for testing how wallpapers look under different weather.

<a id="music-visualization"></a>
## Music Visualization

The six music wallpapers (vis1–vis6) react to audio playback. Select one and grant **Record Audio** for the visualization.

| Plugin | In-app name | Audio data |
| --- | --- | --- |
| vis1 | Visualizer | PCM waveform |
| vis2 | Waveform | PCM waveform |
| vis3 | Spectrum | FFT frequency spectrum |
| vis4 | VU Meter | PCM audio level |
| vis5 | Many | PCM waveform and level plus FFT spectrum |
| vis6 | Circular Spectrum | FFT frequency spectrum |

In **Spectrum**, **Spectrum bar height** ranges from 25 to 200. At 100 it preserves the original height. The separate **Follow system volume** switch makes the effect respond to media volume.

<a id="permissions"></a>
## Permissions

| Permission | Used by | Purpose |
| --- | --- | --- |
| Approximate or precise location | Grass, NightSky, Ocean, Windmill | Local weather or local sky calculations |
| Camera | WalkAround | Use the camera feed as the wallpaper background |
| Record audio | vis1–vis6, NixieTube | Enable audio-reactive effects |
| Internet and network state | Weather and update checks | Fetch weather, check for releases and detect connectivity |
| Wi-Fi state | Connection | Display Wi-Fi information available to the app |

The system file picker grants access to images selected as custom backgrounds. Android binds the wallpaper service using its system-level `BIND_WALLPAPER` permission.

<a id="performance-reference"></a>
## Performance Reference

Hardware consumption varies significantly across wallpapers:

| Level | Wallpapers | Notes |
| --- | --- | --- |
| Low Power | PolarClock, HoloSpiral, Forest | Mostly static, minimal animation updates |
| Medium | Ocean, Windmill, Aurora1/2, Cube, DeepSea, BlueSea, Nexus, PhaseBeam, NoiseField, MagicSmoke, WalkAround, WildWorld | Continuous animation or particles, but manageable load |
| High Power | Galaxy, Galaxy4, NightSky, Microbes, Grass, Fall, Fireworks, vis2–6 | Large particle count / entity AI / real-time audio processing |

**Power-saving Tips:**
- Lower particle count or grass blade count via wallpaper settings
- Set global framerate to 30 FPS (Settings page overflow menu → Global Framerate)
- For wallpapers with a Vulkan backend (see the VK column), try enabling Vulkan rendering
- Weather integration can be turned off (Grass settings → disable "Enable Weather Effects")

<a id="faq"></a>
## FAQ

**Q: Can't open wallpaper preview**
MIUI/HyperOS users need to grant "Live Wallpaper Service" permission in system settings. The app automatically detects MIUI on first launch and shows a guide.

**Q: Weather not showing / showing incorrectly?**
Check: ① Is the right source selected? (Open-Meteo and the China Meteorological Administration source both need no key — the former worldwide, the latter in the mainland) ② If you picked OpenWeather, is the key filled in? (weather icon → "Weather Source" → OpenWeather → "Configure API") ③ Is location permission granted? ④ Is the network working? — **OpenWeather is often unreachable from mainland networks**, which is why the other two sources are built in ⑤ Has the free quota run out? (1,000 calls/day) Long-press the weather icon to see the last refresh time.

**Q: Why can't I see the Vulkan toggle?**
The toggle appears for wallpapers that offer Vulkan. It is disabled on unsupported devices. OpenGL ES is the default backend.

**Q: Music visualization isn't responding?**
Confirm: ① Record Audio permission is granted ② Audio is currently playing (media volume is not zero)

**Q: What's the ideal global framerate setting?**
Default 60 FPS suits most devices. Low-end devices: 24 FPS recommended. High-refresh-rate screens: 90/120 FPS. Note: higher framerate = more battery consumption.

---

<a id="developer-docs"></a>
# Developer Docs

Architecture, render paths, the Vulkan and MusicVis implementations, and the
authoritative version of each schema now live in **[ARCHITECTURE.md](ARCHITECTURE.md)**.

For how to contribute — code conventions, settings access, i18n, verification
checklist, commit rules — see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Code: [Apache-2.0](LICENSE). Wallpaper images: copyright remains with their respective owners; each wallpaper directory has a `NOTICE.md` naming its image source (see [NOTICE](NOTICE.md)).