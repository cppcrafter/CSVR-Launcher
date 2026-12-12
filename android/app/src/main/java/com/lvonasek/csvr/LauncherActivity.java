package com.lvonasek.csvr;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * CSVR launcher: picks the folder that contains cstrike/ and valve/,
 * IPD override (mm, for VR headsets), map and fps limit,
 * then starts XashActivity with those parameters.
 */
public class LauncherActivity extends Activity {
    private static final String TAG = "CSVR-Launcher";
    private static final int REQUEST_OPEN_TREE = 42;

    private static final String PREFS = "csvr_launcher";
    private static final String KEY_PATH = "game_path";
    private static final String KEY_GAME = "game";
    private static final String KEY_IPD = "ipd";
    private static final String KEY_MAP = "map";
    private static final String KEY_FPS = "fps";

    // IPD slider position 0 = auto (headset IPD), 1..21 = 55..75 mm.
    private static final int IPD_MIN_MM = 55;
    private static final int IPD_MAX_MM = 75;

    /** Official CS 1.6 maps, used when maps/*.bsp cannot be listed. */
    private static final List<String> OFFICIAL_MAPS = Arrays.asList(
            "as_oilrig", "cs_747", "cs_assault", "cs_backalley", "cs_estate",
            "cs_havana", "cs_italy", "cs_militia", "cs_office", "cs_siege",
            "de_airstrip", "de_aztec", "de_cbble", "de_chateau", "de_dust",
            "de_dust2", "de_inferno", "de_nuke", "de_piranesi", "de_prodigy",
            "de_storm", "de_survivor", "de_torn", "de_train", "de_vertigo");

    private SharedPreferences prefs;
    private EditText etPath;
    private TextView tvStatus;
    private TextView tvIpd;
    private SeekBar seekIpd;
    private Spinner spinnerGame;
    private Spinner spinnerMap;
    private Spinner spinnerFps;
    private CheckBox checkMap;
    private Button btnAccess;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.launcher);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        etPath = findViewById(R.id.et_path);
        tvStatus = findViewById(R.id.tv_status);
        tvIpd = findViewById(R.id.tv_ipd);
        seekIpd = findViewById(R.id.seek_ipd);
        spinnerGame = findViewById(R.id.spinner_game);
        spinnerMap = findViewById(R.id.spinner_map);
        spinnerFps = findViewById(R.id.spinner_fps);
        checkMap = findViewById(R.id.check_map);
        btnAccess = findViewById(R.id.btn_access);
        Button btnBrowse = findViewById(R.id.btn_browse);
        Button btnRefreshMaps = findViewById(R.id.btn_refresh_maps);
        Button btnLaunch = findViewById(R.id.btn_launch);

        // Game selector: cstrike (Counter-Strike) or valve (Half-Life).
        ArrayAdapter<String> gameAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"cstrike", "valve"});
        spinnerGame.setAdapter(gameAdapter);

        // FPS limit: "свой" — значение fps_max для движка (0 = без лимита).
        ArrayAdapter<String> fpsAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"60", "90", "120", "144", "240", "0 (без лимита)"});
        spinnerFps.setAdapter(fpsAdapter);

        // Restore saved settings.
        String savedPath = prefs.getString(KEY_PATH, defaultGamePath());
        etPath.setText(savedPath);
        String savedGame = prefs.getString(KEY_GAME, "cstrike");
        spinnerGame.setSelection("valve".equals(savedGame) ? 1 : 0);
        seekIpd.setMax(IPD_MAX_MM - IPD_MIN_MM + 1);
        seekIpd.setProgress(clamp(prefs.getInt(KEY_IPD, 0), 0, IPD_MAX_MM - IPD_MIN_MM + 1));
        spinnerFps.setSelection(Arrays.asList(
                "60", "90", "120", "144", "240", "0 (без лимита)")
                .indexOf(prefs.getString(KEY_FPS, "120")));
        if (spinnerFps.getSelectedItemPosition() < 0) spinnerFps.setSelection(2);

        seekIpd.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                updateIpdLabel();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });

        etPath.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                validateAndRefreshMaps();
            }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        spinnerGame.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, android.view.View v, int pos, long id) {
                validateAndRefreshMaps();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });

        btnBrowse.setOnClickListener(v -> openTreePicker());
        btnRefreshMaps.setOnClickListener(v -> refreshMaps());
        btnAccess.setOnClickListener(v -> openAllFilesSettings());
        btnLaunch.setOnClickListener(v -> launch());
        checkMap.setOnCheckedChangeListener((btn, checked) -> {
            spinnerMap.setEnabled(checked);
            findViewById(R.id.btn_refresh_maps).setEnabled(checked);
        });

        updateIpdLabel();
        validateAndRefreshMaps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAccessButton();
        validateAndRefreshMaps();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OPEN_TREE || resultCode != RESULT_OK || data == null) return;
        Uri treeUri = data.getData();
        if (treeUri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception e) {
            Log.w(TAG, "takePersistableUriPermission failed", e);
        }
        String path = treeUriToPath(treeUri);
        if (path != null) {
            etPath.setText(path);
            Toast.makeText(this, path, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "Не удалось определить путь, введите вручную",
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---- folder picking / validation ------------------------------------

    private void openTreePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_OPEN_TREE);
        } catch (Exception e) {
            Toast.makeText(this, "Проводник недоступен, введите путь вручную",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** content://tree/... -> real filesystem path (/storage/emulated/0/...). */
    private String treeUriToPath(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            int colon = docId.indexOf(':');
            if (colon < 0) return null;
            String volume = docId.substring(0, colon);
            String relative = docId.substring(colon + 1);
            String root = "primary".equals(volume)
                    ? Environment.getExternalStorageDirectory().getAbsolutePath()
                    : "/storage/" + volume;
            return relative.isEmpty() ? root : root + "/" + relative;
        } catch (Exception e) {
            Log.w(TAG, "treeUriToPath failed", e);
            return null;
        }
    }

    /**
     * Treat "..../cstrike" (or ".../valve") as the game folder itself and
     * return its parent, which is the base directory the engine expects.
     */
    static String normalizeBasePath(String raw) {
        if (raw == null) return "";
        String path = raw.trim();
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (path.endsWith("/cstrike") || path.endsWith("/valve")) {
            path = path.substring(0, path.lastIndexOf('/'));
        }
        return path;
    }

    private String selectedGame() {
        Object item = spinnerGame.getSelectedItem();
        return item != null ? item.toString() : "cstrike";
    }

    private void validateAndRefreshMaps() {
        String base = normalizeBasePath(etPath.getText().toString());
        String game = selectedGame();
        File baseDir = base.isEmpty() ? null : new File(base);
        boolean hasCstrike = baseDir != null && new File(baseDir, "cstrike").isDirectory();
        boolean hasValve = baseDir != null && new File(baseDir, "valve").isDirectory();

        StringBuilder sb = new StringBuilder();
        sb.append("cstrike: ").append(hasCstrike ? "OK" : "НЕТ").append('\n');
        sb.append("valve:   ").append(hasValve ? "OK" : "НЕТ");
        if (baseDir == null || !baseDir.isDirectory()) {
            sb.append("\nПапка не найдена или нет доступа к ней.");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    && !Environment.isExternalStorageManager()) {
                sb.append("\nНужен доступ \"Все файлы\" (кнопка выше).");
            }
        } else if (!hasValve) {
            sb.append("\nНет папки valve — для cstrike она обычно нужна движку.");
        }
        tvStatus.setText(sb.toString());
        refreshMaps();
    }

    // ---- maps ------------------------------------------------------------

    private void refreshMaps() {
        String base = normalizeBasePath(etPath.getText().toString());
        String game = selectedGame();
        String previous = (String) spinnerMap.getSelectedItem();

        List<String> maps = new ArrayList<>();
        File mapsDir = new File(new File(base, game), "maps");
        File[] files = mapsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".bsp"));
        if (files != null && files.length > 0) {
            for (File f : files) {
                String name = f.getName();
                maps.add(name.substring(0, name.length() - 4));
            }
            java.util.Collections.sort(maps);
        } else {
            maps.addAll(OFFICIAL_MAPS);
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, maps);
        spinnerMap.setAdapter(adapter);
        int pos = maps.indexOf(previous != null ? previous : prefs.getString(KEY_MAP, "de_dust2"));
        if (pos >= 0) spinnerMap.setSelection(pos);
    }

    // ---- IPD -------------------------------------------------------------

    /** Slider 0 = auto (headset IPD); 1..21 maps to 55..75 mm. 0 mm returned for auto. */
    private int selectedIpdMm() {
        int pos = seekIpd.getProgress();
        return pos == 0 ? 0 : IPD_MIN_MM + pos - 1;
    }

    private void updateIpdLabel() {
        int mm = selectedIpdMm();
        tvIpd.setText(mm == 0 ? "IPD: авто (как у шлема)" : "IPD: " + mm + " мм");
    }

    // ---- all-files access (Android 11+) ----------------------------------

    private boolean hasAllFilesAccess() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                || Environment.isExternalStorageManager();
    }

    private void refreshAccessButton() {
        btnAccess.setVisibility(hasAllFilesAccess() ? Button.GONE : Button.VISIBLE);
    }

    private void openAllFilesSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    // ---- launch ----------------------------------------------------------

    private void launch() {
        String base = normalizeBasePath(etPath.getText().toString());
        String game = selectedGame();
        File baseDir = new File(base);

        if (!new File(baseDir, game).isDirectory()) {
            Toast.makeText(this, "Нет папки " + game + " в " + base, Toast.LENGTH_LONG).show();
            validateAndRefreshMaps();
            return;
        }
        // The engine hard-fails without the shared valve/ data, so refuse
        // to launch a folder that will only crash with a black screen.
        if (!new File(baseDir, "valve").isDirectory()) {
            Toast.makeText(this, "Нет папки valve в " + base +
                    ". Положите cstrike и valve рядом (как в Counter-Strike 1.6).",
                    Toast.LENGTH_LONG).show();
            validateAndRefreshMaps();
            return;
        }
        if (!hasAllFilesAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && (!new File(baseDir, game).canRead() || !new File(baseDir, "valve").canRead())) {
            Toast.makeText(this, "Нет доступа к папке. Включите \"Все файлы\" для приложения.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        int ipdMm = selectedIpdMm();
        String fpsRaw = String.valueOf(spinnerFps.getSelectedItem());
        int fps = 0;
        try {
            fps = Integer.parseInt(fpsRaw.split(" ")[0]);
        } catch (Exception ignored) { }

        String map = checkMap.isChecked() ? String.valueOf(spinnerMap.getSelectedItem()) : "";
        if (!map.matches("[A-Za-z0-9_-]+")) map = "";

        prefs.edit()
                .putString(KEY_PATH, base)
                .putString(KEY_GAME, game)
                .putInt(KEY_IPD, ipdMm)
                .putString(KEY_MAP, map)
                .putString(KEY_FPS, fpsRaw)
                .apply();

        StringBuilder argv = new StringBuilder("-console -log");
        if (fps > 0) argv.append(" +fps_max ").append(fps);
        if (!map.isEmpty()) argv.append(" +map ").append(map);

        Intent intent = new Intent(this, XashActivity.class);
        intent.putExtra("basedir", base);
        intent.putExtra("gamedir", game);
        intent.putExtra("argv", argv.toString());
        intent.putExtra("ipd", ipdMm);
        intent.putExtra("map", map);
        startActivity(intent);
        finish();
    }

    // ---- helpers -----------------------------------------------------------

    private static String defaultGamePath() {
        return Environment.getExternalStorageDirectory().getAbsolutePath() + "/xash";
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
