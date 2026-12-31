package com.reandroid.utils;

import android.content.Context;
import android.net.Uri;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Base64;

import com.reandroid.plugin.PluginClasses;
import com.reandroid.plugin.PluginResources;
import com.reandroid.plugin.ProxyWallpaperService;
import com.reandroid.plugin.RotationPlaylist;
import com.reandroid.wallpaper.BuildConfig;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Discovers and installs external wallpaper packages. */
public final class ExternalWallpaperPack {
    private static final int HOST_API = 1;
    private static final int SIGNED_MAGIC = 0x52455731; // REW1
    private static final int ZIP_MAGIC = 0x504B0304;
    private static final int LEGACY_SIGNATURE_BYTES = 256;
    static final int MAX_PACK_BYTES = 16 * 1024 * 1024;
    private static final int MAX_EXPANDED_BYTES = 64 * 1024 * 1024;
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_ENTRIES = 1024;
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_.-]{0,63}");
    private static final Pattern PATH_SEGMENT = Pattern.compile("[A-Za-z0-9_.-]+");

    public enum Source {
        TRUSTED,
        THIRD_PARTY_SIGNED,
        UNSIGNED,
        INVALID_SIGNATURE
    }

    /** Holds the bytes reviewed by the user, independently of future changes to the source URI. */
    public static final class PendingImport {
        public final String id;
        public final Source source;
        private final byte[] bytes;
        private final int zipOffset;

        private PendingImport(String id, Source source, byte[] bytes, int zipOffset) {
            this.id = id;
            this.source = source;
            this.bytes = bytes;
            this.zipOffset = zipOffset;
        }
    }

    private ExternalWallpaperPack() {}

    public static boolean isEnabled() {
        return BuildConfig.ENABLE_EXTERNAL_WALLPAPER_PACKS;
    }

    public static boolean isInstalled(Context context, String id) {
        if (!isEnabled() || !validId(id) || !new File(installRoot(context), id).isDirectory()) {
            return false;
        }
        try {
            // Release editions share app data. The full APK takes priority over matching imports.
            return !AssetLoader.hasBundledRoot(context, id);
        } catch (IOException e) {
            return false;
        }
    }

    static boolean hasSharedAssets(Context context, String id) {
        return isInstalled(context, id)
                && new File(installRoot(context), id + "/shared").isDirectory();
    }

    static File assetFile(Context context, String path) throws IOException {
        if (!isEnabled() || path.isEmpty()) return null;
        int slash = path.indexOf('/');
        String id = slash < 0 ? path : path.substring(0, slash);
        if (!isInstalled(context, id)) return null;
        if (!validPath(path)) throw new IOException("Invalid wallpaper asset path");
        return new File(installRoot(context), path);
    }

    public static String[] installedIds(Context context) {
        if (!isEnabled()) return new String[0];
        String[] ids = installRoot(context).list((root, name) -> isInstalled(context, name));
        return ids == null ? new String[0] : ids;
    }

    public static PendingImport inspect(Context context, Uri uri)
            throws IOException, JSONException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Cannot open wallpaper package");
            return inspect(context, input);
        }
    }

    static PendingImport inspect(Context context, InputStream input)
            throws IOException, JSONException {
        if (!isEnabled()) throw new IOException("External wallpaper packages are disabled");
        byte[] bytes = read(input, MAX_PACK_BYTES);
        if (bytes.length < Integer.BYTES) throw new IOException("Incomplete wallpaper package");

        ByteBuffer header = ByteBuffer.wrap(bytes);
        int magic = header.getInt();
        int zipOffset;
        Source source;
        byte[] trustedKey = Base64.decode(BuildConfig.TRUSTED_WALLPAPER_PACK_KEY, Base64.DEFAULT);
        if (magic == SIGNED_MAGIC) {
            if (header.remaining() < 2 * Short.BYTES)
                throw new IOException("Incomplete package header");
            int keySize = header.getShort() & 0xFFFF;
            int signatureSize = header.getShort() & 0xFFFF;
            if (keySize + signatureSize > header.remaining() - Integer.BYTES) {
                throw new IOException("Incomplete package signature header");
            }
            byte[] signer = new byte[keySize];
            header.get(signer);
            int signatureOffset = header.position();
            zipOffset = signatureOffset + signatureSize;
            source = signatureSource(bytes, zipOffset, signatureOffset, signer, trustedKey);
        } else if (magic == ZIP_MAGIC) {
            zipOffset = 0;
            source = Source.UNSIGNED;
        } else {
            // The first Cube trial put the host's RSA signature immediately before the ZIP.
            zipOffset = LEGACY_SIGNATURE_BYTES;
            source = signatureSource(bytes, zipOffset, 0, trustedKey, trustedKey);
        }
        if (zipOffset > bytes.length - Integer.BYTES || header.getInt(zipOffset) != ZIP_MAGIC) {
            throw new IOException("Invalid wallpaper package payload");
        }
        JSONObject manifest = readManifest(bytes, zipOffset);
        String id = manifest.optString("id");
        if (!validId(id) || manifest.optInt("hostApi") != HOST_API) {
            throw new IOException("Incompatible wallpaper package");
        }
        checkAvailable(context, id);
        return new PendingImport(id, source, bytes, zipOffset);
    }

    static String title(PendingImport pending) throws IOException {
        Locale locale = Locale.getDefault();
        String prefix = pending.id + "/language/";
        String language = locale.getLanguage();
        String region = locale.getCountry();
        String[] paths = {
            region.isEmpty() ? null : prefix + language + "-r" + region + ".json",
            prefix + language + ".json",
            prefix + "default.json"
        };
        int best = paths.length;
        String title = pending.id;
        int remaining = MAX_EXPANDED_BYTES;
        int entries = 0;
        try (ZipInputStream zip = openZip(pending.bytes, pending.zipOffset)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES)
                    throw new IOException("Too many wallpaper package entries");
                int match = Arrays.asList(paths).indexOf(entry.getName());
                if (match < 0 || match >= best) {
                    remaining -= copy(zip, null, remaining);
                    continue;
                }
                byte[] data = read(zip, Math.min(remaining, MAX_MANIFEST_BYTES));
                remaining -= data.length;
                try {
                    String candidate = new JSONObject(new String(data, StandardCharsets.UTF_8))
                            .optString("title")
                            .replaceAll("[\\p{Cc}\\p{Cf}]", "")
                            .trim();
                    if (!candidate.isEmpty()) {
                        title = candidate.substring(
                                0,
                                candidate.offsetByCodePoints(
                                        0,
                                        Math.min(
                                                96,
                                                candidate.codePointCount(0, candidate.length()))));
                        best = match;
                        if (best == 0 || (best == 1 && paths[0] == null)) break;
                    }
                } catch (JSONException ignored) {
                    // The ID remains a usable label when a translation is invalid.
                }
            }
        }
        return title;
    }

    public static synchronized void install(
            Context context, PendingImport pending, boolean approved)
            throws IOException, JSONException {
        if (!isEnabled() || (pending.source != Source.TRUSTED && !approved)) {
            throw new IOException("Wallpaper package import requires confirmation");
        }
        checkAvailable(context, pending.id);
        File root = installRoot(context);
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException("Cannot create the external wallpaper directory");
        }
        File staging = File.createTempFile(".import-", ".tmp", root);
        try {
            if (!staging.delete() || !staging.mkdir())
                throw new IOException("Cannot stage wallpaper");
            unpack(pending, staging);
            JSONObject info;
            try (InputStream input = new FileInputStream(new File(staging, "info.json"))) {
                info = parseObject(input);
            }
            if (info.optString("plugin").isEmpty() || !new File(staging, "classes.dex").isFile()) {
                throw new IOException("Missing wallpaper plugin entry or DEX");
            }
            if (!staging.renameTo(new File(root, pending.id))) {
                throw new IOException("Cannot install wallpaper package");
            }
        } finally {
            deleteStaging(staging);
        }
    }

    /** Removes the package, returning whether the requested settings deletion succeeded. */
    public static synchronized boolean uninstall(Context context, String id, boolean deleteSettings)
            throws IOException {
        if (!isInstalled(context, id)) throw new IOException("Wallpaper package is not installed");
        File root = installRoot(context);
        File removed = File.createTempFile(".removed-", ".tmp", root);
        try {
            if (!removed.delete()) throw new IOException("Cannot stage wallpaper removal");
            synchronized (PluginClasses.class) {
                PluginClasses.clearExternalCache(context, id);
                if (!new File(root, id).renameTo(removed)) {
                    throw new IOException("Cannot remove wallpaper package");
                }
            }
            PluginResources.clearWallpaperCache(id);
            ProxyWallpaperService.replaceRemovedWallpaper(context, id);
            RotationPlaylist.removeWallpaper(context, id);
            return !deleteSettings || context.deleteSharedPreferences("plugin_" + id);
        } finally {
            deleteStaging(removed);
        }
    }

    private static void checkAvailable(Context context, String id) throws IOException {
        if (AssetLoader.hasBundledRoot(context, id)
                || new File(installRoot(context), id).exists()) {
            throw new IOException("A built-in or imported resource already uses the ID " + id);
        }
    }

    private static File installRoot(Context context) {
        return new File(context.getFilesDir(), "external-wallpapers");
    }

    private static Source signatureSource(
            byte[] bytes, int zipOffset, int signatureOffset, byte[] signer, byte[] trustedKey) {
        if (zipOffset >= bytes.length || signer.length == 0) return Source.INVALID_SIGNATURE;
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(
                    KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(signer)));
            verifier.update(bytes, zipOffset, bytes.length - zipOffset);
            if (verifier.verify(bytes, signatureOffset, zipOffset - signatureOffset)) {
                return Arrays.equals(signer, trustedKey)
                        ? Source.TRUSTED
                        : Source.THIRD_PARTY_SIGNED;
            }
        } catch (GeneralSecurityException e) {
            return Source.INVALID_SIGNATURE;
        }
        return Source.INVALID_SIGNATURE;
    }

    private static JSONObject readManifest(byte[] bytes, int zipOffset)
            throws IOException, JSONException {
        int remaining = MAX_EXPANDED_BYTES;
        int entries = 0;
        try (ZipInputStream zip = openZip(bytes, zipOffset)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES)
                    throw new IOException("Too many wallpaper package entries");
                if ("pack.json".equals(entry.getName())) return parseObject(zip);
                remaining -= copy(zip, null, remaining);
            }
        }
        throw new IOException("Missing wallpaper package manifest");
    }

    private static void unpack(PendingImport pending, File staging) throws IOException {
        String prefix = pending.id + "/";
        Set<String> paths = new HashSet<>();
        int remaining = MAX_EXPANDED_BYTES;
        try (ZipInputStream archive = openZip(pending.bytes, pending.zipOffset)) {
            ZipEntry entry;
            while ((entry = archive.getNextEntry()) != null) {
                String path = entry.getName();
                if (!paths.add(path) || paths.size() > MAX_ENTRIES) {
                    throw new IOException("Duplicate or excessive wallpaper package entries");
                }
                if ("pack.json".equals(path) || (entry.isDirectory() && prefix.equals(path))) {
                    remaining -= copy(archive, null, remaining);
                    continue;
                }
                if (!path.startsWith(prefix))
                    throw new IOException("Resource outside wallpaper directory");
                String relative = path.substring(prefix.length());
                if (entry.isDirectory()) relative = relative.substring(0, relative.length() - 1);
                if (!validPath(relative)) throw new IOException("Invalid wallpaper package entry");
                File file = new File(staging, relative);
                File directory = entry.isDirectory() ? file : file.getParentFile();
                if (!directory.isDirectory() && !directory.mkdirs()) {
                    throw new IOException("Cannot create wallpaper asset directory");
                }
                if (entry.isDirectory()) {
                    remaining -= copy(archive, null, remaining);
                    continue;
                }
                try (OutputStream out = new FileOutputStream(file)) {
                    remaining -= copy(archive, out, remaining);
                }
            }
        }
    }

    private static ZipInputStream openZip(byte[] bytes, int offset) {
        return new ZipInputStream(new ByteArrayInputStream(bytes, offset, bytes.length - offset));
    }

    private static JSONObject parseObject(InputStream input) throws IOException, JSONException {
        return new JSONObject(new String(read(input, MAX_MANIFEST_BYTES), StandardCharsets.UTF_8));
    }

    private static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    private static boolean validPath(String path) {
        if (path.length() > 256) return false;
        for (String segment : path.split("/", -1)) {
            if (segment.equals(".")
                    || segment.equals("..")
                    || !PATH_SEGMENT.matcher(segment).matches()) {
                return false;
            }
        }
        return true;
    }

    private static byte[] read(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        copy(input, bytes, limit);
        return bytes.toByteArray();
    }

    static int copy(InputStream in, OutputStream out, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (count > limit - total) throw new IOException("Wallpaper package is too large");
            if (out != null) out.write(buffer, 0, count);
            total += count;
        }
        return total;
    }

    private static void deleteStaging(File file) {
        try {
            if (OsConstants.S_ISDIR(Os.lstat(file.getPath()).st_mode)) {
                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) deleteStaging(child);
                }
            }
        } catch (ErrnoException ignored) {
            // No directory could be read. The final delete is still limited to this path.
        }
        file.delete();
    }
}
