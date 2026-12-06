# Keep classes that expose native methods; JNI name-based lookup can break with obfuscation.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep preference fragments used through fragment class names in preference XML.
-keep public class * extends androidx.preference.PreferenceFragmentCompat

# WallpaperPlugin / GLESScene implementations are loaded reflectively by name from
# assets/*/info.json. Each group / single-wallpaper variant generates its own keep
# rules for the wallpapers it actually contains; see app/build.gradle's
# variantRulesFor(). Keeping them all here would defeat code stripping.

# The generic Vulkan JNI entry point is registered by name in JNI_OnLoad; keep all of
# its native methods, including ones only referenced from C++ (they are removed by R8
# otherwise, which makes RegisterNatives fail and JNI_OnLoad return JNI_ERR).
-keep class com.reandroid.plugin.VkPassNative { *; }
