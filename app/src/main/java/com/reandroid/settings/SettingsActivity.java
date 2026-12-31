package com.reandroid.settings;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.reandroid.plugin.PluginResources;
import com.reandroid.update.UpdateHelper;
import com.reandroid.utils.ExternalWallpaperPack;
import com.reandroid.wallpaper.BuildConfig;
import com.reandroid.wallpaper.R;

import java.io.IOException;
import java.util.Arrays;

public class SettingsActivity extends AppCompatActivity
        implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private boolean mUpdateChecked;
    private SettingsToolbarHelper mToolbarHelper;
    private ActivityResultLauncher<String[]> mImportWallpaper;
    private WallpaperPackImport mWallpaperPackImport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // 高版本自动应用 Monet 动态取色
        super.onCreate(savedInstanceState);
        if (ExternalWallpaperPack.isEnabled()) {
            mWallpaperPackImport = new WallpaperPackImport(this);
            mImportWallpaper = registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(), mWallpaperPackImport::open);
        }
        setContentView(R.layout.activity_settings);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        mToolbarHelper = new SettingsToolbarHelper(this, toolbar);
        mToolbarHelper.setup();
        SystemBars.applyLightStatusBar(this);

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new SettingsMainFragment())
                    .commit();
            setTitle(R.string.settings_title);
        }

        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            // 主界面没有上一级，返回箭头点了也没反应，只在子页面显示。
            boolean root = getSupportFragmentManager().getBackStackEntryCount() == 0;
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayHomeAsUpEnabled(!root);
            }
            if (root) {
                setTitle(R.string.settings_title);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!mUpdateChecked) {
            mUpdateChecked = true;
            /*
             * 每次启动静默查一次。夜间包里查的是**夜间通道**：正式通道指向的是另一个包
             * （applicationId 带 .nightly），弹出来也装不上，只会凭空多出一个应用。
             * 来源分组的独立应用没有自己的发布清单，查到的会是全量包 —— 也装不上。
             */
            if (BuildConfig.IS_GROUP_APP || !BuildConfig.TRUSTED_WALLPAPER_PACK_KEY.isEmpty()) {
                return;
            }
            if (BuildConfig.IS_NIGHTLY) {
                UpdateHelper.checkAndShowNightly(this, true);
            } else {
                UpdateHelper.checkAndShow(this, true);
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mToolbarHelper.onStart();
    }

    @Override
    protected void onStop() {
        mToolbarHelper.onStop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (mWallpaperPackImport != null) mWallpaperPackImport.dismiss();
        mToolbarHelper.onDestroy();
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        mToolbarHelper.onCreateOptionsMenu(menu);
        if (mImportWallpaper != null) {
            menu.add(R.string.wallpaper_pack_import).setOnMenuItemClickListener(item -> {
                openWallpaperImporter();
                return true;
            });
            menu.add(R.string.wallpaper_pack_delete).setOnMenuItemClickListener(item -> {
                chooseWallpaperToDelete();
                return true;
            });
        }
        return true;
    }

    void openWallpaperImporter() {
        if (mImportWallpaper != null && !mWallpaperPackImport.isBusy()) {
            mImportWallpaper.launch(new String[] {"*/*"});
        }
    }

    private void chooseWallpaperToDelete() {
        String[] ids = ExternalWallpaperPack.installedIds(this);
        if (ids.length == 0) {
            Toast.makeText(this, R.string.wallpaper_pack_delete_empty, Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        Arrays.sort(ids);
        String[] titles = new String[ids.length];
        String[] labels = new String[ids.length];
        for (int i = 0; i < ids.length; i++) {
            String id = ids[i];
            String title =
                    PluginResources.resolveLabel(this, id, PluginResources.loadInfo(this, id));
            titles[i] = title;
            labels[i] =
                    title.equals(id) ? title : getString(R.string.wallpaper_pack_choice, title, id);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.wallpaper_pack_delete)
                .setItems(
                        labels,
                        (dialog, which) -> confirmWallpaperDeletion(ids[which], titles[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmWallpaperDeletion(String id, String title) {
        boolean[] deleteSettings = {true};
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.wallpaper_pack_delete_confirm, title))
                .setMultiChoiceItems(
                        new CharSequence[] {getString(R.string.wallpaper_pack_delete_config)},
                        deleteSettings,
                        (dialog, which, checked) -> deleteSettings[0] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wallpaper_pack_delete, (dialog, which) -> {
                    boolean removeSettings = deleteSettings[0];
                    new Thread(() -> deleteWallpaper(id, removeSettings), "WallpaperPackDelete")
                            .start();
                })
                .show();
    }

    private void deleteWallpaper(String id, boolean deleteSettings) {
        Context context = getApplicationContext();
        try {
            boolean removedSettings = ExternalWallpaperPack.uninstall(context, id, deleteSettings);
            runOnUiThread(() -> {
                Toast.makeText(
                                context,
                                removedSettings
                                        ? R.string.wallpaper_pack_delete_done
                                        : R.string.wallpaper_pack_delete_config_failed,
                                Toast.LENGTH_SHORT)
                        .show();
                if (!isFinishing() && !isDestroyed()) recreate();
            });
        } catch (IOException | SecurityException e) {
            Log.w("WallpaperPack", "Wallpaper package removal failed", e);
            runOnUiThread(() -> Toast.makeText(
                            context, R.string.wallpaper_pack_delete_failed, Toast.LENGTH_LONG)
                    .show());
        }
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        mToolbarHelper.onPrepareOptionsMenu(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mToolbarHelper.onOptionsItemSelected(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onPreferenceStartFragment(PreferenceFragmentCompat caller, Preference pref) {
        String fragmentClass = pref.getFragment();
        if (fragmentClass == null) return false;
        androidx.fragment.app.Fragment fragment = getSupportFragmentManager()
                .getFragmentFactory()
                .instantiate(getClassLoader(), fragmentClass);
        fragment.setArguments(pref.getExtras());

        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.settings_container, fragment)
                .addToBackStack(pref.getKey())
                .commit();

        CharSequence title = pref.getTitle();
        if (title != null) {
            setTitle(title);
        }
        supportInvalidateOptionsMenu();
        return true;
    }

    @Override
    public boolean onSupportNavigateUp() {
        if (getSupportFragmentManager().popBackStackImmediate()) {
            return true;
        }
        return super.onSupportNavigateUp();
    }
}
