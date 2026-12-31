package com.reandroid.utils;

import android.content.Context;
import android.net.Uri;

import com.reandroid.utils.ExternalWallpaperPack.PendingImport;
import com.reandroid.utils.ExternalWallpaperPack.Source;

import org.json.JSONException;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** A single package or a private snapshot of a ZIP collection awaiting selection. */
public final class WallpaperPackDocument implements AutoCloseable {
    private static final int ZIP_MAGIC = 0x504B0304;
    private static final int MAX_COLLECTION_BYTES = 256 * 1024 * 1024;
    private static final int MAX_COLLECTION_ENTRIES = 1024;

    public static final class Entry {
        public final String id;
        public final String title;
        public final Source source;
        private final String name;

        private Entry(String name, String title, PendingImport pending) {
            this.name = name;
            this.title = title;
            id = pending.id;
            source = pending.source;
        }
    }

    public final PendingImport single;
    public final List<Entry> entries;
    public final int skipped;
    private final File snapshot;

    private WallpaperPackDocument(
            PendingImport single, File snapshot, List<Entry> entries, int skipped) {
        this.single = single;
        this.snapshot = snapshot;
        this.entries = Collections.unmodifiableList(entries);
        this.skipped = skipped;
    }

    public static WallpaperPackDocument open(Context context, Uri uri)
            throws IOException, JSONException {
        File snapshot = null;
        try (InputStream source = context.getContentResolver().openInputStream(uri)) {
            if (source == null) throw new IOException("Cannot open wallpaper package");
            BufferedInputStream input = new BufferedInputStream(source);
            input.mark(Integer.BYTES);
            int magic = new DataInputStream(input).readInt();
            input.reset();
            if (magic != ZIP_MAGIC) return single(context, input);

            snapshot = File.createTempFile("wallpaper-import-", ".zip", context.getCacheDir());
            try (FileOutputStream out = new FileOutputStream(snapshot)) {
                ExternalWallpaperPack.copy(input, out, MAX_COLLECTION_BYTES);
            }
            try (ZipFile zip = new ZipFile(snapshot)) {
                if (zip.getEntry("pack.json") != null) {
                    try (InputStream packageStream = new FileInputStream(snapshot)) {
                        return single(context, packageStream);
                    }
                }
                WallpaperPackDocument document = scan(context, snapshot, zip);
                snapshot = null;
                return document;
            }
        } finally {
            if (snapshot != null) snapshot.delete();
        }
    }

    private static WallpaperPackDocument single(Context context, InputStream input)
            throws IOException, JSONException {
        return new WallpaperPackDocument(
                ExternalWallpaperPack.inspect(context, input), null, Collections.emptyList(), 0);
    }

    private static WallpaperPackDocument scan(Context context, File snapshot, ZipFile zip)
            throws IOException {
        if (zip.size() > MAX_COLLECTION_ENTRIES) {
            throw new IOException("Too many entries in wallpaper collection");
        }
        List<Entry> entries = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<String> ids = new HashSet<>();
        int skipped = 0;
        long remaining = MAX_COLLECTION_BYTES;
        for (Enumeration<? extends ZipEntry> items = zip.entries(); items.hasMoreElements(); ) {
            ZipEntry item = items.nextElement();
            String name = item.getName();
            if (item.isDirectory() || !name.toLowerCase(Locale.ROOT).endsWith(".rewall")) continue;
            if (!names.add(name)) throw new IOException("Duplicate wallpaper file in collection");
            long size = item.getSize();
            if (size <= 0 || size > ExternalWallpaperPack.MAX_PACK_BYTES) {
                skipped++;
                continue;
            }
            remaining -= size;
            if (remaining < 0)
                throw new IOException("Wallpaper collection expands beyond its size limit");
            try (InputStream input = zip.getInputStream(item)) {
                PendingImport pending = ExternalWallpaperPack.inspect(context, input);
                String title = ExternalWallpaperPack.title(pending);
                if (ids.add(pending.id)) {
                    entries.add(new Entry(name, title, pending));
                } else {
                    skipped++;
                }
            } catch (IOException | JSONException e) {
                skipped++;
            }
        }
        Collator labels = Collator.getInstance();
        entries.sort((a, b) -> {
            int order = labels.compare(a.title, b.title);
            return order == 0 ? a.id.compareTo(b.id) : order;
        });
        return new WallpaperPackDocument(null, snapshot, entries, skipped);
    }

    public void install(Context context, Entry entry, boolean approved)
            throws IOException, JSONException {
        try (ZipFile zip = new ZipFile(snapshot);
                InputStream input = zip.getInputStream(zip.getEntry(entry.name))) {
            PendingImport pending = ExternalWallpaperPack.inspect(context, input);
            if (!entry.id.equals(pending.id) || entry.source != pending.source) {
                throw new IOException("Wallpaper package changed after review");
            }
            ExternalWallpaperPack.install(context, pending, approved);
        }
    }

    @Override
    public void close() {
        if (snapshot != null) snapshot.delete();
    }
}
