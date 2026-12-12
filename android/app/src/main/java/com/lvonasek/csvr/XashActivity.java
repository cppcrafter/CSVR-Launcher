package com.lvonasek.csvr;
import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings.Secure;
import android.util.Log;
import android.view.KeyEvent;
import android.view.WindowManager;

import com.drbeef.externalhapticsservice.HapticsAPI;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Scanner;

public class XashActivity extends SDLActivity {
    private static Activity activity;
    private boolean mUseVolumeKeys;
    private String mPackageName;
    private String mGame = "cstrike";
    /** Game base dir (folder containing cstrike/ and valve/).
     *  Set from the "basedir" intent extra by LauncherActivity or
     *  "XASH3D_BASEDIR" env; falls back to the legacy /sdcard/xash. */
    private String mRoot = "/sdcard/xash";
    private static final String TAG = "CSVR";

    private static final int PERMISSION_CODE = 16;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activity = this;

        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            //getWindow().addFlags(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES);
            getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        // RECORD_AUDIO is only for voice chat: ask for it, but never block
        // startup on it. Storage permissions are NOT requested here any more:
        // on Android 11+ (targetSdk 30+) READ/WRITE_EXTERNAL_STORAGE are
        // no-ops, the game folder is accessed via All Files Access granted
        // from the launcher (MANAGE_EXTERNAL_STORAGE). Requesting the legacy
        // permissions on Android 13+ always returns "denied" and used to
        // terminate the app through onRequestPermissionsResult().
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_CODE);
        }

        // Game folder: launcher extra beats the legacy default.
        String basedir = getIntent().getStringExtra("basedir");
        if (basedir != null && !basedir.trim().isEmpty()) {
            mRoot = basedir.trim();
            while (mRoot.length() > 1 && mRoot.endsWith("/")) {
                mRoot = mRoot.substring(0, mRoot.length() - 1);
            }
            if (mRoot.endsWith("/cstrike") || mRoot.endsWith("/valve")) {
                mRoot = mRoot.substring(0, mRoot.lastIndexOf('/'));
            }
        }
        String gameExtra = getIntent().getStringExtra("gamedir");
        if (gameExtra != null && !gameExtra.trim().isEmpty()) mGame = gameExtra.trim();
        Log.d(TAG, "Game root: " + mRoot + ", game: " + mGame);

        // Prepare root directory
        File root = new File(mRoot);
        root.mkdirs();
        try {
            new File(root, ".nomedia").createNewFile();
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Detect which game should be started. An explicit gamedir extra
        // from the launcher wins over the legacy csvr.txt file.
        try {
            File config = new File(root, "csvr.txt");
            if (getIntent().getStringExtra("gamedir") != null) {
                FileOutputStream fos = new FileOutputStream(config);
                fos.write(mGame.getBytes());
                fos.close();
            } else if (!config.exists()) {
                FileOutputStream fos = new FileOutputStream(config);
                fos.write(mGame.getBytes());
                fos.close();
            } else {
                FileInputStream fis = new FileInputStream(config);
                Scanner sc = new Scanner(fis);
                mGame = sc.nextLine();
                sc.close();
                fis.close();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Check config
        boolean restoreModels = true;
        try {
            File config = new File(root, "cstrike/config.cfg");
            FileInputStream fis = new FileInputStream(config);
            Scanner sc = new Scanner(fis);
            while (sc.hasNext()) {
                String line = sc.nextLine();
                if (line.startsWith("vr_weapon_restore \"0\"")) {
                    restoreModels = false;
                }
            }
            sc.close();
            fis.close();
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Copy custom weapon models
        File models = new File(root, mGame + "/models");
        if (restoreModels) {
            copyAssets("models", models);
            copyAssets("models/shield", new File(models, "shield"));
        }
        copyAssets("sprites", new File(root, mGame + "/sprites"));
        // CSVR extras the engine expects inside the game folder but a
        // vanilla cstrike/valve copy does not have: on-screen touch
        // button textures (touch/gfx/*.png), menu shell buttons (gfx/)
        // and default VR/phone cvars (userconfig.d). Without them the
        // touch buttons render without textures. Copy only missing
        // files so user edits are preserved.
        copyAssetsRecursive("touch", new File(root, mGame + "/touch"));
        // Default touch button textures shipped by xash-extras
        // (touch_default/*.png); cl_dll button defaults reference them.
        copyAssetsRecursive("touch_default", new File(root, mGame + "/touch_default"));
        copyAssetsRecursive("gfx", new File(root, mGame + "/gfx"));
        copyAssetsRecursive("userconfig.d", new File(root, mGame + "/userconfig.d"));
        // The engine only executes command-line +commands (e.g. +map
        // from the launcher, +ui_menu_style) when the game .rc script
        // runs "stuffcmds". A plain Steam/manual cstrike copy often
        // has no cstrike.rc, which silently dropped +map. Create it.
        try {
            File rc = new File(root, mGame + "/" + mGame + ".rc");
            if (!rc.exists()) {
                FileOutputStream fos = new FileOutputStream(rc);
                fos.write("stuffcmds\n".getBytes());
                fos.close();
                Log.d(TAG, "Created " + rc.getPath());
            }
            // Classic menu (with New Game / singleplayer) instead of
            // the CS-style menu that hides it. userconfig.d is exec'd
            // on every startup, after config.cfg archive restore.
            File uc = new File(root, mGame + "/userconfig.d/userconfig.cfg");
            boolean hasStyle = false;
            if (uc.exists()) {
                Scanner sc = new Scanner(new FileInputStream(uc));
                while (sc.hasNextLine()) {
                    if (sc.nextLine().contains("ui_menu_style")) { hasStyle = true; break; }
                }
                sc.close();
            }
            if (!hasStyle) {
                FileOutputStream fos = new FileOutputStream(uc, true);
                fos.write("ui_menu_style 0\n".getBytes());
                fos.close();
            }
            // Without this the player joins a +map listen server as
            // observer (round already >20s old by the time the client
            // finishes loading): server sends HideWeapon bits 59,
            // hiding HUD and viewmodel. listenserver.cfg is exec'd
            // by the server before the client spawns.
            File ls = new File(root, mGame + "/listenserver.cfg");
            boolean hasForceRespawn = false;
            if (ls.exists()) {
                Scanner sc2 = new Scanner(new FileInputStream(ls));
                while (sc2.hasNextLine()) {
                    if (sc2.nextLine().contains("mp_forcerespawn")) { hasForceRespawn = true; break; }
                }
                sc2.close();
            }
            if (!hasForceRespawn) {
                FileOutputStream fos2 = new FileOutputStream(ls, true);
                fos2.write("mp_forcerespawn 1\n".getBytes());
                fos2.close();
                Log.d(TAG, "Patched " + ls.getPath());
            }
        } catch (Exception e) {
            Log.d(TAG, "Failed to patch game config: " + e.getMessage());
        }
        nativeSetenv("xr_manufacturer", Build.MANUFACTURER.toUpperCase());
        // Haptics are VR-only accessories; never fail startup on phones.
        try {
            HapticsAPI.onCreate(this);
        } catch (Exception e) {
            Log.w(TAG, "Haptics unavailable, continuing", e);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        // Voice chat is optional: continue in any case, never exit here.
        if (requestCode == PERMISSION_CODE) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Log.d(TAG, "RECORD_AUDIO " + (granted ? "granted" : "denied (voice chat off)"));
        }
    }

    @Override
    public void onDestroy()
    {
        super.onDestroy();
        try {
            HapticsAPI.onDestroy();
        } catch (Exception e) {
            Log.w(TAG, "Haptics cleanup failed", e);
        }

        // Now that we don't exit from native code, we need to exit here, resetting
        // application state (actually global variables that we don't cleanup on exit)
        //
        // When the issue with global variables will be resolved, remove that exit() call
        System.exit(0);
    }

    @Override
    protected String[] getLibraries() {
        return new String[]{"SDL2", "xash"};
    }

    @SuppressLint("HardwareIds")
    private String getAndroidID() {
        return Secure.getString(getContentResolver(), Secure.ANDROID_ID);
    }

    @SuppressLint("ApplySharedPref")
    private void saveAndroidID(String id) {
        getSharedPreferences("xash_preferences", MODE_PRIVATE).edit().putString("xash_id", id).commit();
    }

    private String loadAndroidID() {
        return getSharedPreferences("xash_preferences", MODE_PRIVATE).getString("xash_id", "");
    }

    @Override
    public String getCallingPackage() {
        if (mPackageName != null) {
            return mPackageName;
        }

        return super.getCallingPackage();
    }

    private AssetManager getAssets(boolean isEngine) {
        return getAssets();
    }

    private String[] getAssetsList(boolean isEngine, String path) {
        AssetManager am = getAssets(isEngine);

        try {
            return am.list(path);
        } catch (Exception e) {
            e.printStackTrace();
        }

        return new String[]{};
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (SDLActivity.mBrokenLibraries) {
            return false;
        }

        int keyCode = event.getKeyCode();
        if (!mUseVolumeKeys) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                    keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                    keyCode == KeyEvent.KEYCODE_CAMERA ||
                    keyCode == KeyEvent.KEYCODE_ZOOM_IN ||
                    keyCode == KeyEvent.KEYCODE_ZOOM_OUT) {
                return false;
            }
        }

        return getWindow().superDispatchKeyEvent(event);
    }

    @Override
    protected String[] getArguments() {
        String gamedir = getIntent().getStringExtra("gamedir");
        if (gamedir == null) gamedir = mGame;
        nativeSetenv("XASH3D_GAME", gamedir);

        // Base directory chosen in the launcher: honoured by the engine in
        // FS_DetermineRootDirectory() (engine/common/filesystem_engine.c),
        // which otherwise hardcodes /sdcard/xash on Android.
        String basedir = getIntent().getStringExtra("basedir");
        if (basedir == null || basedir.trim().isEmpty()) basedir = mRoot;
        nativeSetenv("XASH3D_BASEDIR", basedir);

        // Set here, not only in onCreate: getArguments() runs on the SDL
        // thread right before native main(), i.e. before Android_InitVR()
        // reads xr_manufacturer. Setting it only in onCreate raced with
        // the SDL thread and could leave the env var unset (NULL strcmp
        // in native code -> crash shortly after launch).
        nativeSetenv("xr_manufacturer", Build.MANUFACTURER.toUpperCase());

        // IPD override from the launcher, consumed by the patched engine
        // (patches/xash3d-fwgs-vr-fallback-ipd.patch). 0/absent = headset IPD.
        int ipdMm = getIntent().getIntExtra("ipd", 0);
        if (ipdMm >= 40 && ipdMm <= 90) {
            nativeSetenv("CSVR_IPD_MM", String.valueOf(ipdMm));
        }

        String gamelibdir = getIntent().getStringExtra("gamelibdir");
        if (gamelibdir != null) nativeSetenv("XASH3D_GAMELIBDIR", gamelibdir);

        String pakfile = getIntent().getStringExtra("pakfile");
        if (pakfile != null) nativeSetenv("XASH3D_EXTRAS_PAK2", pakfile);

        mUseVolumeKeys = getIntent().getBooleanExtra("usevolume", false);
        mPackageName = getIntent().getStringExtra("package");

        String[] env = getIntent().getStringArrayExtra("env");
        if (env != null) {
            for (int i = 0; i < env.length; i += 2)
                nativeSetenv(env[i], env[i + 1]);
        }

        String argv = getIntent().getStringExtra("argv");
        if (argv == null) argv = "-console -log";
        // CS-style main menu (ui_menu_style=1) has no singleplayer entry
        // (New Game/Save-Load are hidden). Force the classic menu so
        // "New Game" -> local listen-server map is available on phones.
        if (!argv.contains("ui_menu_style")) {
            argv += " +ui_menu_style 0";
        }
        return argv.split(" ");
    }

    public static int openURL(String url) {
        try {
            if (!url.startsWith("http://") && !url.startsWith("https://"))
                url = "http://" + url;
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            activity.finish();
        } catch (Exception e) {
            e.printStackTrace();
            return -1;
        }
        return 0;
    }

    private boolean copyAsset(String from, File to, boolean overwrite) {
        if (overwrite || !to.exists()) {
            try {
                File parent = to.getParentFile();
                if (parent != null) parent.mkdirs();
                InputStream in = getAssets(false).open(from);
                FileOutputStream out = new FileOutputStream(to);
                byte[] buf = new byte[1024];
                while (true) {
                    int count = in.read(buf);
                    if (count <= 0) {
                        break;
                    }
                    out.write(buf, 0, count);
                }
                out.close();
                in.close();
                Log.d(TAG, "File " + from + " unpacked");
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    // Recursive variant of copyAssets: assets may contain nested
    // folders (touch/gfx/, cmd/...). Only missing files are copied.
    private void copyAssetsRecursive(String from, File to) {
        String[] entries = getAssetsList(false, from);
        if (entries.length == 0) {
            copyAsset(from, to, false);
            return;
        }
        to.mkdirs();
        for (String entry : entries) {
            copyAssetsRecursive(from + "/" + entry, new File(to, entry));
        }
    }

    private void copyAssets(String from, File to) {
        boolean ok = true;
        for (String model : getAssetsList(false, from)) {
            if (!copyAsset(from + "/" + model, new File(to, model), true)) {
                ok = false;
            }
        }
        if (ok) {
            Log.d(TAG, "Folder " + from + " unpacked");
        }
    }
}
