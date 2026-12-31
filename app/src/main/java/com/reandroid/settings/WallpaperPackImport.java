package com.reandroid.settings;

import android.content.Context;
import android.content.DialogInterface;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.reandroid.utils.ExternalWallpaperPack;
import com.reandroid.utils.ExternalWallpaperPack.PendingImport;
import com.reandroid.utils.ExternalWallpaperPack.Source;
import com.reandroid.utils.WallpaperPackDocument;
import com.reandroid.utils.WallpaperPackDocument.Entry;
import com.reandroid.wallpaper.R;

import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class WallpaperPackImport {
    private final SettingsActivity activity;
    private final Context context;
    private AlertDialog dialog;
    private boolean busy;

    WallpaperPackImport(SettingsActivity activity) {
        this.activity = activity;
        context = activity.getApplicationContext();
    }

    void open(Uri uri) {
        if (uri == null || busy) return;
        busy = true;
        runInBackground(() -> {
            try {
                WallpaperPackDocument document = WallpaperPackDocument.open(context, uri);
                if (document.single != null && document.single.source == Source.TRUSTED) {
                    installSingle(document.single, false);
                } else {
                    activity.runOnUiThread(() -> showDocument(document));
                }
            } catch (IOException | JSONException | SecurityException e) {
                failed(e);
            }
        });
    }

    boolean isBusy() {
        return busy;
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
    }

    private void showDocument(WallpaperPackDocument document) {
        if (!isActive()) {
            cancel(document);
        } else if (document.single != null) {
            confirmSingle(document);
        } else if (document.entries.isEmpty()) {
            cancel(document);
            toast(activity.getString(R.string.wallpaper_pack_batch_empty));
        } else {
            chooseEntries(document);
        }
    }

    private void confirmSingle(WallpaperPackDocument document) {
        PendingImport pending = document.single;
        int sourceMessage;
        switch (pending.source) {
            case INVALID_SIGNATURE:
                sourceMessage = R.string.wallpaper_pack_invalid_signature;
                break;
            case THIRD_PARTY_SIGNED:
                sourceMessage = R.string.wallpaper_pack_third_party_signature;
                break;
            default:
                sourceMessage = R.string.wallpaper_pack_unsigned;
                break;
        }
        showConfirmation(
                new AlertDialog.Builder(activity)
                        .setTitle(R.string.wallpaper_pack_confirmation_title)
                        .setMessage(activity.getString(
                                R.string.wallpaper_pack_confirmation,
                                pending.id,
                                activity.getString(sourceMessage))),
                document,
                () -> runInBackground(() -> installSingle(pending, true)));
    }

    private void chooseEntries(WallpaperPackDocument document) {
        List<Entry> entries = document.entries;
        CharSequence[] labels = new CharSequence[entries.size()];
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            String name = entry.title.equals(entry.id)
                    ? entry.id
                    : activity.getString(R.string.wallpaper_pack_choice, entry.title, entry.id);
            int source = entry.source == Source.UNSIGNED
                    ? R.string.wallpaper_pack_status_unsigned
                    : entry.source == Source.INVALID_SIGNATURE
                            ? R.string.wallpaper_pack_status_invalid
                            : entry.source == Source.THIRD_PARTY_SIGNED
                                    ? R.string.wallpaper_pack_status_third_party
                                    : 0;
            labels[i] = source == 0
                    ? name
                    : activity.getString(
                            R.string.wallpaper_pack_batch_row, name, activity.getString(source));
        }
        if (document.skipped > 0) {
            toast(activity.getString(R.string.wallpaper_pack_batch_skipped, document.skipped));
        }
        boolean[] proceed = {false};
        AlertDialog picker = new AlertDialog.Builder(activity)
                .setTitle(R.string.wallpaper_pack_batch_title)
                .setMultiChoiceItems(labels, checked, (window, which, selected) -> {
                    checked[which] = selected;
                    ((AlertDialog) window)
                            .getButton(DialogInterface.BUTTON_POSITIVE)
                            .setEnabled(anyChecked(checked));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.wallpaper_pack_batch_select_all, null)
                .setPositiveButton(R.string.wallpaper_pack_batch_import, (window, which) -> {
                    proceed[0] = true;
                    List<Entry> selected = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) selected.add(entries.get(i));
                    }
                    confirmBatch(document, selected);
                })
                .create();
        show(picker, () -> {
            if (!proceed[0]) cancel(document);
        });
        picker.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
        picker.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(button -> {
            boolean select = picker.getListView().getCheckedItemCount() < checked.length;
            Arrays.fill(checked, select);
            for (int i = 0; i < checked.length; i++) picker.getListView().setItemChecked(i, select);
            picker.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(select);
        });
    }

    private void confirmBatch(WallpaperPackDocument document, List<Entry> selected) {
        int untrusted = 0;
        for (Entry entry : selected) {
            if (entry.source != Source.TRUSTED) untrusted++;
        }
        if (untrusted == 0) {
            runInBackground(() -> installBatch(document, selected, false));
            return;
        }
        showConfirmation(
                new AlertDialog.Builder(activity)
                        .setTitle(R.string.wallpaper_pack_batch_confirm_title)
                        .setMessage(activity.getString(
                                R.string.wallpaper_pack_batch_confirmation, untrusted)),
                document,
                () -> runInBackground(() -> installBatch(document, selected, true)));
    }

    private void showConfirmation(
            AlertDialog.Builder builder, WallpaperPackDocument document, Runnable install) {
        boolean[] approved = {false};
        AlertDialog confirmation = builder.setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wallpaper_pack_confirm_install, (window, which) -> {
                    approved[0] = true;
                    install.run();
                })
                .create();
        show(confirmation, () -> {
            if (!approved[0]) cancel(document);
        });
    }

    private void show(AlertDialog shown, Runnable afterDismiss) {
        dialog = shown;
        shown.setOnDismissListener(window -> {
            if (dialog == shown) dialog = null;
            afterDismiss.run();
        });
        shown.show();
    }

    private void installSingle(PendingImport pending, boolean approved) {
        try {
            ExternalWallpaperPack.install(context, pending, approved);
            finish(context.getString(R.string.wallpaper_pack_import_success), true);
        } catch (IOException | JSONException | SecurityException e) {
            failed(e);
        }
    }

    private void installBatch(
            WallpaperPackDocument document, List<Entry> entries, boolean approved) {
        int installed = 0;
        try (WallpaperPackDocument snapshot = document) {
            for (Entry entry : entries) {
                try {
                    snapshot.install(context, entry, approved);
                    installed++;
                } catch (IOException | JSONException | SecurityException e) {
                    Log.w("WallpaperPack", "Could not import " + entry.id, e);
                }
            }
        }
        finish(
                context.getString(
                        R.string.wallpaper_pack_batch_result,
                        installed,
                        entries.size() - installed),
                installed > 0);
    }

    private void failed(Exception error) {
        Log.w("WallpaperPack", "Wallpaper package import failed", error);
        finish(context.getString(R.string.wallpaper_pack_import_failed), false);
    }

    private void finish(String status, boolean refresh) {
        activity.runOnUiThread(() -> {
            busy = false;
            if (!isActive()) return;
            toast(status);
            if (refresh) activity.recreate();
        });
    }

    private void cancel(WallpaperPackDocument document) {
        document.close();
        busy = false;
    }

    private boolean isActive() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private void toast(String message) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    }

    private static boolean anyChecked(boolean[] checked) {
        for (boolean selected : checked) {
            if (selected) return true;
        }
        return false;
    }

    private static void runInBackground(Runnable runnable) {
        new Thread(runnable, "WallpaperPackImport").start();
    }
}
