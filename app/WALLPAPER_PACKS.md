# Stage 3 wallpaper packages

The full release and Stage 3 builds support **Import wallpaper package** in the main settings menu. Select a single .rewall file or a ZIP collection, then check the wallpapers you want to install. Wallpapers already provided by the APK or previous imports are skipped, along with duplicate IDs and unreadable packages. The app verifies each package individually.

Third-party packages run inside the host app with its permissions. The import dialog reports whether a package is unsigned, has a valid signature from an unverified publisher, or failed signature verification. When the selection includes any of these packages, choose **Allow and import** to continue.

Use **Delete wallpaper** in the same menu to remove an imported wallpaper. **Also delete wallpaper settings** is selected by default. Clear the checkbox to reuse the settings if you import a package with that ID again.

## Package contents

An unsigned .rewall file is a ZIP archive. It contains pack.json at the root and a directory named after the wallpaper ID.

    pack.json
    example.wallpaper/info.json
    example.wallpaper/classes.dex
    example.wallpaper/layout.json
    example.wallpaper/language/default.json
    example.wallpaper/shaders/GLES/example.glsl

Use a unique ID beginning with a lowercase letter. It may contain up to 64 lowercase letters, digits, dots, underscores, or hyphens.

    {"id":"example.wallpaper","hostApi":1}

Set the plugin field in info.json to the fully qualified class implementing com.reandroid.plugin.WallpaperPlugin in the package's DEX. Use pluginVk and previewClass where applicable. Compile against the corresponding Stage 3 host classes and load resources through AssetLoader, using paths that start with the wallpaper ID. Bundle your own dependencies in the DEX. Settings, translations, icons, models, and shaders can be included under the same ID directory.

For a library that refers to shared resource paths such as musicvis/drawable, store those files beneath the wallpaper's shared directory, retaining the original path. The context passed to the wallpaper resolves those paths within its own package.

## Optional signature

A signed package prefixes the ZIP with the following fields in order.

1. Four ASCII bytes REW1.
2. Two unsigned 16-bit big-endian lengths for the public key and signature.
3. The RSA public key in DER SubjectPublicKeyInfo format.
4. The SHA256withRSA signature of the complete ZIP.

The ZIP follows immediately after the signature. A valid signature from an unfamiliar key still requires confirmation.

## Building the project wallpapers

Build the external-only release and all project wallpapers as independent signed packages.

    ./gradlew :app:assembleReleaseStage3

The APK is written to app/build/outputs/apk/releaseStage3 and the wallpaper packages to app/build/outputs/wallpaper-packs/all. The same build runs archiveExternalWallpaperPacks and writes app/build/outputs/wallpaper-packs/all-wallpaper-packs.zip for distribution. Users can import the ZIP directly.

Both release APKs use com.reandroid.wallpaper and the same APK signing configuration. Installing either edition over the other shares app data. When a bundled wallpaper and an imported copy have the same ID, the full release uses its bundled copy and retains the imported files for the external-only edition.

Publish both APKs under the same version tag. The external-only release downloads app-releaseStage3.apk from that tag for in-app updates. The full release keeps its existing download options and uses app-release.apk as its default GitHub asset.

Music Visualization and weather wallpapers bundle their shared code and resources in every package that uses them. On a fresh install, the external-only release starts with an empty wallpaper list. Standard Stage 3 and full release builds start with their usual bundled wallpapers. Both release editions use the standard confirmation flow for wallpaper packages signed by an unverified key.

To build the Cube-only trial, run the following command. Its package is written to app/build/outputs/wallpaper-packs/cube-trial.

    ./gradlew :app:assembleDebugStage3 -PexternalCubeTrial

Each package contains one wallpaper and can use up to 16 MiB of input and 64 MiB of uncompressed content. A collection can use up to 256 MiB and contain up to 1024 ZIP entries. A package with an incompatible host API version cannot be imported.
