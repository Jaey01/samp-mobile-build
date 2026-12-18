package com.sampmobile.launcher.ui.fragment;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.joom.paranoid.Obfuscate;
import com.sampmobile.launcher.R;
import com.sampmobile.launcher.ui.widget.GtaTabStrip;
import com.sampmobile.launcher.utils.LauncherThemeManager;
import com.sampmobile.launcher.utils.ModAssetTool;
import com.sampmobile.launcher.utils.ModManager;
import com.sampmobile.launcher.utils.Utils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Obfuscate
public class ModsManagerFragment extends Fragment implements LauncherThemeManager.ThemeListener {

    private View rootView;

    private static final int TAB_MODLOADER = 0;
    private static final int TAB_AML = 1;
    private static final int TAB_JPATCH = 2;
    private static final int TAB_MONET = 3;
    private static final int TAB_CLEO = 4;

    private int currentTab = TAB_MODLOADER;
    private SharedPreferences prefs;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private View modsContent;
    private TextView tvSectionTitle, tvSectionStatus, tvSectionDesc, tvSectionPath, tvModEmpty;
    private Switch switchSectionMaster;
    private TextView btnActionPrimary, btnActionSecondary, btnActionTertiary, btnActionQuaternary;
    private RecyclerView rvModItems;

    private final List<RowItem> rows = new ArrayList<>();
    private final List<ModManager.ModLoaderEntry> modLoaderCache = new ArrayList<>();
    private ModListAdapter adapter;

    private static final int IMPORT_MODE_ASSET_TOOL_ZIP = 100;

    private int pendingImportTab = -1;
    private ActivityResultLauncher<String[]> filePickerLauncher;
    private ActivityResultLauncher<String[]> multiFilePickerLauncher;

    private static class RowItem {
        String title;
        String subtitle;
        String badge;
        boolean badgeDanger;
        boolean showSwitch = true;
        boolean checked;
        boolean showUpDown;
        boolean showDelete = true;
        String valueText; // non-null for non-boolean JPatch INI values
        Object payload;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        filePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri == null || pendingImportTab < 0) return;
                    if (pendingImportTab == IMPORT_MODE_ASSET_TOOL_ZIP) {
                        showAssetImportConfigDialog(Collections.singletonList(uri));
                    } else {
                        handleImportedFile(pendingImportTab, uri);
                    }
                }
        );
        multiFilePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenMultipleDocuments(),
                uris -> {
                    if (uris != null && !uris.isEmpty()) {
                        showAssetImportConfigDialog(uris);
                    }
                }
        );
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_mods_manager, container, false);
        rootView = v;
        prefs = requireActivity().getSharedPreferences("samp_settings", Context.MODE_PRIVATE);

        TextView tvAbi = v.findViewById(R.id.tv_process_abi);
        tvAbi.setText(ModManager.getProcessAbiLabel());

        v.findViewById(R.id.btn_mods_logs).setOnClickListener(view -> showLogsDialog());
        v.findViewById(R.id.btn_mods_refresh).setOnClickListener(view -> reloadCurrentTab());

        modsContent = v.findViewById(R.id.mods_content);
        GtaTabStrip modTabs = v.findViewById(R.id.mod_tabs);
        modTabs.setTabs("Modloader", "Plugin AML", "Patch JPatch", "MonetLoader", "Skrip CLEO");
        modTabs.setOnTabSelectedListener((index, reselected) -> {
            if (reselected) {
                reloadCurrentTab();
            } else {
                selectTab(index);
                modsContent.animate().cancel();
                modsContent.setAlpha(0f);
                modsContent.animate().alpha(1f).setDuration(180).start();
            }
        });

        tvSectionTitle = v.findViewById(R.id.tv_section_title);
        tvSectionStatus = v.findViewById(R.id.tv_section_status);
        tvSectionDesc = v.findViewById(R.id.tv_section_desc);
        tvSectionPath = v.findViewById(R.id.tv_section_path);
        tvModEmpty = v.findViewById(R.id.tv_mod_empty);
        switchSectionMaster = v.findViewById(R.id.switch_section_master);

        btnActionPrimary = v.findViewById(R.id.btn_action_primary);
        btnActionSecondary = v.findViewById(R.id.btn_action_secondary);
        btnActionTertiary = v.findViewById(R.id.btn_action_tertiary);
        btnActionQuaternary = v.findViewById(R.id.btn_action_quaternary);

        rvModItems = v.findViewById(R.id.rv_mod_items);
        rvModItems.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new ModListAdapter();
        rvModItems.setAdapter(adapter);

        ioExecutor.execute(() -> ModManager.ensureDirectories(requireContext().getApplicationContext()));

        LauncherThemeManager.addListener(this);
        selectTab(TAB_MODLOADER);
        onThemeColorChanged(LauncherThemeManager.getAccentColor(requireContext()));
        return v;
    }

    @Override
    public void onDestroyView() {
        LauncherThemeManager.removeListener(this);
        super.onDestroyView();
        ioExecutor.shutdownNow();
    }

    @Override
    public void onThemeColorChanged(int accentColor) {
        if (rootView == null || !isAdded()) return;
        LauncherThemeManager.applyThemeToTree(rootView, accentColor);
        if (btnActionPrimary != null) {
            btnActionPrimary.setBackgroundTintList(ColorStateList.valueOf(accentColor));
        }
        if (currentTab == TAB_MODLOADER || currentTab == TAB_AML || currentTab == TAB_MONET) {
            if (tvSectionStatus != null) tvSectionStatus.setTextColor(accentColor);
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void selectTab(int tab) {
        currentTab = tab;
        configureSectionPanel();
        reloadCurrentTab();
    }

    private String prefKeyForTab(int tab) {
        switch (tab) {
            case TAB_MODLOADER: return "modloader";
            case TAB_AML: return "aml_scripts";
            case TAB_JPATCH: return "jpatch_enabled";
            case TAB_MONET: return "monet_scripts";
            case TAB_CLEO: return "cleo_scripts";
            default: return "modloader";
        }
    }

    private void configureSectionPanel() {
        Context ctx = requireContext();
        String key = prefKeyForTab(currentTab);
        boolean enabled = prefs.getBoolean(key, false);

        switchSectionMaster.setOnCheckedChangeListener(null);
        switchSectionMaster.setChecked(enabled);
        switchSectionMaster.setOnCheckedChangeListener((btn, isChecked) -> {
            prefs.edit().putBoolean(key, isChecked).commit();
            if (currentTab == TAB_JPATCH) {
                if (isChecked && !prefs.getBoolean("aml_scripts", false)) {
                    prefs.edit().putBoolean("aml_scripts", true).commit();
                    Toast.makeText(ctx, "AML otomatis ikut diaktifkan (JPatch membutuhkan AML untuk berjalan)", Toast.LENGTH_SHORT).show();
                }
                ioExecutor.execute(() -> ModManager.syncJPatchBinaryState(ctx.getApplicationContext(), isChecked));
            }
            Utils.saveSettings(ctx);
            reloadCurrentTab();
        });

        btnActionSecondary.setVisibility(View.VISIBLE);
        btnActionTertiary.setVisibility(View.GONE);
        btnActionQuaternary.setVisibility(View.GONE);

        int accentColor = LauncherThemeManager.getAccentColor(ctx);
        btnActionPrimary.setBackgroundTintList(ColorStateList.valueOf(accentColor));
        btnActionTertiary.setTextColor(accentColor);
        LauncherThemeManager.applySwitchTheme(switchSectionMaster, accentColor);

        File pathDir;
        switch (currentTab) {
            case TAB_MODLOADER:
                tvSectionTitle.setText("Timpa Resource Modloader");
                tvSectionStatus.setText("Status: siap · IMG+TXD bawaan, penimpaan tanpa mengotori file asli");
                tvSectionStatus.setTextColor(accentColor);
                tvSectionDesc.setText("Tidak perlu mengubah gta3.img resmi maupun tekstur dasar: alat IMG+TXD bawaan bisa langsung mengimpor model skin/kendaraan/senjata (.dff/.ifp/.col) dan tekstur PNG/PC .txd. Saat masuk game, models.img virtual dibuat otomatis dan texdb kustom dipasang.");
                pathDir = ModManager.getModLoaderDir(ctx);
                btnActionPrimary.setText("Impor Skin/Model (IMG+TXD)");
                btnActionPrimary.setOnClickListener(v -> showAssetImportSourceChooser());
                btnActionSecondary.setText("Impor Paket Mod ZIP Lengkap");
                btnActionSecondary.setOnClickListener(v -> launchPicker(TAB_MODLOADER, new String[]{"application/zip", "application/x-zip-compressed", "*/*"}));
                btnActionTertiary.setVisibility(View.VISIBLE);
                btnActionTertiary.setText("Buat Folder Mod Kosong");
                btnActionTertiary.setOnClickListener(v -> showCreateModFolderDialog());
                break;

            case TAB_AML:
                tvSectionTitle.setText("AndroidModLoader (AML)");
                tvSectionStatus.setText("Status: AML 1.5.0 sudah bawaan · mendukung 64-bit/32-bit");
                tvSectionStatus.setTextColor(accentColor);
                tvSectionDesc.setText("Memuat plugin native .so dari direktori mods/. Saat dijalankan, nama paket otomatis disamarkan menjadi com.rockstargames.gtasa dan log dikeluarkan. Pastikan plugin yang diimpor sesuai dengan arsitektur proses saat ini, yaitu plugin " + ModManager.getProcessAbiName() + ".");
                pathDir = ModManager.getAmlModsDir(ctx);
                btnActionPrimary.setText("Impor Plugin AML (.so)");
                btnActionPrimary.setOnClickListener(v -> launchPicker(TAB_AML, new String[]{"*/*"}));
                btnActionSecondary.setText("Konfigurasi Inti AML");
                btnActionSecondary.setOnClickListener(v -> showAmlCoreSettingsDialog());
                break;

            case TAB_JPATCH:
                tvSectionTitle.setText("Patch Engine JPatch");
                tvSectionStatus.setText("Memeriksa status libJPatch.so…");
                tvSectionStatus.setTextColor(ctx.getColor(R.color.launcher_text_dim));
                tvSectionDesc.setText("Kumpulan patch perbaikan GTA:SA 2.10 dari RusJJ (membutuhkan AML). Karena lisensi hak cipta melarang distribusi ulang file biner, unduh libJPatch.so untuk " + ModManager.getProcessAbiName() + " dari halaman resminya lalu ketuk impor di bawah; di sisi kanan kamu bisa mengedit JPatch.ini secara visual.");
                pathDir = ModManager.getJPatchConfigFile(ctx);
                btnActionPrimary.setText("Impor libJPatch.so");
                btnActionPrimary.setOnClickListener(v -> launchPicker(TAB_JPATCH, new String[]{"*/*"}));
                btnActionSecondary.setText("Terapkan Preset Aman SA-MP");
                btnActionSecondary.setOnClickListener(v -> applyJPatchSafePreset());
                btnActionTertiary.setVisibility(View.VISIBLE);
                btnActionTertiary.setText("Tambah Item Konfigurasi Kustom");
                btnActionTertiary.setOnClickListener(v -> showAddJPatchKeyDialog());
                btnActionQuaternary.setVisibility(View.VISIBLE);
                btnActionQuaternary.setText("Buka Halaman Resmi JPatch");
                btnActionQuaternary.setOnClickListener(v -> openUrl(ModManager.JPATCH_OFFICIAL_URL));
                break;

            case TAB_MONET:
                tvSectionTitle.setText("MonetLoader (Lua)");
                tvSectionStatus.setText("Status: MonetLoader 3.8.0 sudah bawaan · dual ABI + jembatan SA-MP native");
                tvSectionStatus.setTextColor(accentColor);
                tvSectionDesc.setText("Menjalankan skrip .lua di direktori files/monetloader/ (LuaJIT 5.1 + mimgui + samp.events + jembatan RakHook native, kompatibel dengan ekosistem MoonLoader). Saat pertama diaktifkan, pustaka standar Lua bawaan akan dilepas otomatis.");
                pathDir = ModManager.getMonetDir(ctx);
                btnActionPrimary.setText("Impor Skrip Lua (.lua)");
                btnActionPrimary.setOnClickListener(v -> launchPicker(TAB_MONET, new String[]{"*/*"}));
                btnActionSecondary.setVisibility(View.VISIBLE);
                btnActionSecondary.setText("Pasang Ulang Pustaka Standar Lua Bawaan");
                btnActionSecondary.setOnClickListener(v -> {
                    final Context appCtx = ctx.getApplicationContext();
                    Toast.makeText(ctx, "Melepas pustaka Lua bawaan MonetLoader…", Toast.LENGTH_SHORT).show();
                    ioExecutor.execute(() -> {
                        boolean ok = ModManager.ensureMonetLibsInstalled(appCtx, true);
                        if (isAdded()) {
                            requireActivity().runOnUiThread(() -> Toast.makeText(ctx,
                                    ok ? "Pustaka standar mimgui / samp.events / moonloader dipasang ulang" : "Gagal melepas pustaka standar",
                                    Toast.LENGTH_SHORT).show());
                        }
                    });
                });
                break;

            case TAB_CLEO:
            default:
                tvSectionTitle.setText("Skrip CLEO");
                tvSectionStatus.setText("Status: mesin CLEO native sudah bawaan · mendukung 64-bit/32-bit");
                tvSectionStatus.setTextColor(accentColor);
                tvSectionDesc.setText("Menjalankan .csa/.cs (mulai otomatis), .csi (geser ke bawah dari tengah atas layar di dalam game untuk membuka menu CLEO), dan teks kustom .fxt di direktori files/cleo/. Kompatibel native dengan dual ABI dan otomatis menyinkronkan handle pemain multiplayer.");
                pathDir = ModManager.getCleoDir(ctx);
                btnActionPrimary.setText("Impor Skrip CLEO");
                btnActionPrimary.setOnClickListener(v -> launchPicker(TAB_CLEO, new String[]{"*/*"}));
                btnActionSecondary.setVisibility(View.GONE);
                break;
        }

        final String pathStr = pathDir != null ? pathDir.getAbsolutePath() : "";
        tvSectionPath.setText("Path (ketuk untuk menyalin):\n" + pathStr);
        tvSectionPath.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("mod_path", pathStr));
                Toast.makeText(ctx, "Path disalin", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void reloadCurrentTab() {
        final int tab = currentTab;
        final Context appCtx = requireContext().getApplicationContext();

        ioExecutor.execute(() -> {
            List<RowItem> loaded = new ArrayList<>();
            String jpatchStatusText = null;
            boolean jpatchStatusOk = false;

            if (tab == TAB_MODLOADER) {
                List<ModManager.ModLoaderEntry> list = ModManager.listModLoaderPacks(appCtx);
                synchronized (modLoaderCache) {
                    modLoaderCache.clear();
                    modLoaderCache.addAll(list);
                }
                for (ModManager.ModLoaderEntry e : list) {
                    RowItem r = new RowItem();
                    r.title = e.name;
                    r.subtitle = e.fileCount + " file · " + Utils.convertBytesToString(e.totalBytes) + " · prioritas " + e.priority;
                    r.badge = e.enabled ? "Aktif" : "Nonaktif";
                    r.badgeDanger = !e.enabled;
                    r.checked = e.enabled;
                    r.showUpDown = true;
                    r.showDelete = true;
                    r.payload = e;
                    loaded.add(r);
                }
            } else if (tab == TAB_AML) {
                List<ModManager.FileModEntry> list = ModManager.listAmlPlugins(appCtx);
                for (ModManager.FileModEntry e : list) {
                    RowItem r = new RowItem();
                    r.title = e.displayName;
                    r.subtitle = Utils.convertBytesToString(e.sizeBytes)
                            + (e.isJPatch ? " · Plugin patch JPatch" : " · Plugin native AML")
                            + (e.abiCompatible ? "" : " · Tidak cocok dengan arsitektur proses saat ini!");
                    r.badge = e.abiCompatible ? e.abiLabel : ("Tidak kompatibel: " + e.abiLabel);
                    r.badgeDanger = !e.abiCompatible;
                    r.checked = e.enabled;
                    r.showDelete = true;
                    r.payload = e;
                    loaded.add(r);
                }
            } else if (tab == TAB_JPATCH) {
                ModManager.FileModEntry jpBin = ModManager.findJPatchBinary(appCtx);
                if (jpBin == null) {
                    jpatchStatusText = "libJPatch.so tidak ditemukan — ketuk impor di bawah dulu (konfigurasi bisa diedit lebih awal)";
                    jpatchStatusOk = false;
                } else if (!jpBin.abiCompatible) {
                    jpatchStatusText = "Terdeteksi " + jpBin.displayName + ", tetapi arsitekturnya " + jpBin.abiLabel + " (tidak cocok dengan proses saat ini!)";
                    jpatchStatusOk = false;
                } else {
                    jpatchStatusText = "Terpasang: " + jpBin.displayName + " (" + jpBin.abiLabel + ") · "
                            + (jpBin.enabled ? "Aktif" : "Nonaktif");
                    jpatchStatusOk = true;
                }

                List<ModManager.JPatchOption> opts = ModManager.loadJPatchOptions(appCtx);
                for (ModManager.JPatchOption opt : opts) {
                    RowItem r = new RowItem();
                    r.title = opt.title;
                    r.subtitle = opt.key + " — " + opt.description;
                    if (!opt.safeForSamp) {
                        r.badge = "Hati-hati di multiplayer";
                        r.badgeDanger = true;
                    } else if (!opt.fromKnownCatalog) {
                        r.badge = opt.section;
                        r.badgeDanger = false;
                    }
                    r.showDelete = false;
                    if (opt.isBoolean) {
                        r.showSwitch = true;
                        r.checked = ModManager.parseIniBool(opt.value, false);
                    } else {
                        r.showSwitch = false;
                        r.valueText = opt.value;
                    }
                    r.payload = opt;
                    loaded.add(r);
                }
            } else if (tab == TAB_MONET) {
                List<ModManager.FileModEntry> list = ModManager.listMonetScripts(appCtx);
                for (ModManager.FileModEntry e : list) {
                    RowItem r = new RowItem();
                    r.title = e.displayName;
                    r.subtitle = Utils.convertBytesToString(e.sizeBytes) + " · Skrip Lua";
                    r.badge = e.enabled ? "Aktif" : "Nonaktif";
                    r.badgeDanger = !e.enabled;
                    r.checked = e.enabled;
                    r.showDelete = true;
                    r.payload = e;
                    loaded.add(r);
                }
            } else if (tab == TAB_CLEO) {
                List<ModManager.FileModEntry> list = ModManager.listCleoScripts(appCtx);
                for (ModManager.FileModEntry e : list) {
                    RowItem r = new RowItem();
                    r.title = e.displayName;
                    r.subtitle = Utils.convertBytesToString(e.sizeBytes) + " · Skrip CLEO";
                    r.badge = e.enabled ? "Aktif" : "Nonaktif";
                    r.badgeDanger = !e.enabled;
                    r.checked = e.enabled;
                    r.showDelete = true;
                    r.payload = e;
                    loaded.add(r);
                }
            }

            final String finalJpStatus = jpatchStatusText;
            final boolean finalJpOk = jpatchStatusOk;

            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (!isAdded() || currentTab != tab) return;
                if (tab == TAB_JPATCH && finalJpStatus != null) {
                    tvSectionStatus.setText(finalJpStatus);
                    tvSectionStatus.setTextColor(finalJpOk
                            ? LauncherThemeManager.getAccentColor(requireContext())
                            : requireContext().getColor(R.color.launcher_danger));
                }
                rows.clear();
                rows.addAll(loaded);
                adapter.notifyDataSetChanged();

                if (rows.isEmpty()) {
                    tvModEmpty.setVisibility(View.VISIBLE);
                    tvModEmpty.setText(emptyHintForTab(tab));
                } else {
                    tvModEmpty.setVisibility(View.GONE);
                }
            });
        });
    }

    private String emptyHintForTab(int tab) {
        switch (tab) {
            case TAB_MODLOADER:
                return "Belum ada paket mod Modloader\nKetuk \"Impor Skin/Model (IMG+TXD)\" atau \"Impor Paket Mod ZIP Lengkap\" di kanan, atau letakkan manual di files/modloader/";
            case TAB_AML:
                return "Belum ada plugin AML (.so)\nKetuk \"Impor Plugin AML (.so)\" di kanan atau letakkan di Android/data/com.sampmobile.launcher/mods/";
            case TAB_MONET:
                return "Belum ada skrip Lua MonetLoader\nKetuk \"Impor Skrip Lua (.lua)\" di kanan atau letakkan di files/monetloader/";
            case TAB_CLEO:
                return "Belum ada skrip CLEO\nKetuk \"Impor Skrip CLEO\" di kanan atau letakkan di files/cleo/";
            default:
                return "Belum ada entri";
        }
    }

    private void launchPicker(int tab, String[] mimeTypes) {
        pendingImportTab = tab;
        try {
            filePickerLauncher.launch(mimeTypes);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Tidak dapat membuka pemilih file sistem: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void handleImportedFile(int tab, Uri uri) {
        Context appCtx = requireContext().getApplicationContext();
        Toast.makeText(requireContext(), "Mengimpor…", Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            String msg;
            try {
                if (tab == TAB_MODLOADER) {
                    String folder = ModManager.importModLoaderZip(appCtx, uri);
                    msg = "Paket mod diimpor: " + folder;
                } else if (tab == TAB_AML || tab == TAB_JPATCH) {
                    String origName = ModManager.queryDisplayName(appCtx, uri);
                    if (origName == null || !origName.toLowerCase(Locale.ROOT).endsWith(".so")) {
                        throw new IllegalArgumentException("Pilih file plugin berformat .so");
                    }
                    File dest = ModManager.importFileToDir(appCtx, uri, ModManager.getAmlModsDir(appCtx),
                            tab == TAB_JPATCH ? "libJPatch.so" : "plugin.so");
                    ModManager.ElfInfo elf = ModManager.inspectElfAbi(dest);
                    if (!elf.valid) {
                        dest.delete();
                        throw new IllegalArgumentException("File yang diimpor bukan pustaka Android .so (ELF) yang valid");
                    }
                    if (!elf.matchesProcess) {
                        msg = "Diimpor " + dest.getName() + ", perhatian: plugin ini untuk " + elf.abiName + ", tidak cocok dengan " + ModManager.getProcessAbiLabel() + " saat ini!";
                    } else {
                        msg = "Diimpor " + dest.getName() + " (" + elf.abiName + ")";
                    }
                } else if (tab == TAB_MONET) {
                    File dest = ModManager.importFileToDir(appCtx, uri, ModManager.getMonetDir(appCtx), "script.lua");
                    msg = "Skrip Lua diimpor: " + dest.getName();
                } else {
                    File dest = ModManager.importFileToDir(appCtx, uri, ModManager.getCleoDir(appCtx), "script.csa");
                    msg = "Skrip CLEO diimpor: " + dest.getName();
                }
            } catch (Exception e) {
                msg = "Impor gagal: " + e.getMessage();
            }

            final String finalMsg = msg;
            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), finalMsg, Toast.LENGTH_LONG).show();
                reloadCurrentTab();
            });
        });
    }

    private void showCreateModFolderDialog() {
        EditText input = new EditText(requireContext());
        input.setHint("Masukkan nama folder mod (misalnya HD_Roads)");
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout wrap = new LinearLayout(requireContext());
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(requireContext())
                .setTitle("Buat Folder Modloader Baru")
                .setView(wrap)
                .setPositiveButton("Buat", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Context appCtx = requireContext().getApplicationContext();
                    ioExecutor.execute(() -> {
                        File created = ModManager.createModLoaderFolder(appCtx, name);
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() -> {
                            if (!isAdded()) return;
                            Toast.makeText(requireContext(),
                                    created != null ? ("Folder dibuat: " + created.getName()) : "Gagal membuat folder",
                                    Toast.LENGTH_SHORT).show();
                            reloadCurrentTab();
                        });
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    // ══════════ Built-in GTA IMG + TXD Tool Wizard ══════════

    private void showAssetImportSourceChooser() {
        Context ctx = requireContext();
        String[] choices = {
                "Impor dari arsip ZIP (otomatis mengenali .dff + .png / PC .txd)",
                "Impor beberapa file lepas sekaligus (.dff / .ifp / .col / .txd / .png)"
        };
        new AlertDialog.Builder(ctx)
                .setTitle("Impor IMG + TXD bawaan tanpa mengotori file asli")
                .setItems(choices, (d, which) -> {
                    if (which == 0) {
                        launchPicker(IMPORT_MODE_ASSET_TOOL_ZIP,
                                new String[]{"application/zip", "application/x-zip-compressed", "*/*"});
                    } else {
                        try {
                            multiFilePickerLauncher.launch(new String[]{"*/*"});
                        } catch (Exception e) {
                            Toast.makeText(ctx, "Tidak dapat membuka pemilih banyak file: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showAssetImportConfigDialog(List<Uri> uris) {
        if (!isAdded() || uris == null || uris.isEmpty()) return;
        Context ctx = requireContext();

        String suggestedPack = "";
        StringBuilder summary = new StringBuilder();
        if (uris.size() == 1) {
            String name = ModManager.queryDisplayName(ctx, uris.get(0));
            if (name == null) name = "File terpilih";
            summary.append("File dipilih: ").append(name);
            int dot = name.lastIndexOf('.');
            suggestedPack = (dot > 0) ? name.substring(0, dot) : name;
        } else {
            summary.append("Memilih beberapa ").append(uris.size()).append(" file: ");
            int shown = 0;
            for (Uri u : uris) {
                String n = ModManager.queryDisplayName(ctx, u);
                if (n == null) continue;
                if (suggestedPack.isEmpty() && n.toLowerCase(Locale.ROOT).endsWith(".dff")) {
                    int dot = n.lastIndexOf('.');
                    suggestedPack = (dot > 0) ? n.substring(0, dot) : n;
                }
                if (shown < 3) {
                    if (shown > 0) summary.append(", ");
                    summary.append(n);
                    shown++;
                }
            }
            if (uris.size() > 3) summary.append(" dll.");
            if (suggestedPack.isEmpty()) suggestedPack = "CustomSkin";
        }
        suggestedPack = suggestedPack.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (suggestedPack.length() > 36) suggestedPack = suggestedPack.substring(0, 36);

        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        ScrollView sv = new ScrollView(ctx);
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, pad / 2);
        sv.addView(layout);

        TextView tvSummary = new TextView(ctx);
        tvSummary.setText(summary.toString());
        tvSummary.setTextSize(12);
        layout.addView(tvSummary);

        TextView lblPack = new TextView(ctx);
        lblPack.setText("\nNama paket mod (dibuat di modloader/<nama>/, bisa diaktifkan, dimatikan, atau dihapus kapan saja):");
        lblPack.setTextSize(12);
        layout.addView(lblPack);

        EditText etPack = new EditText(ctx);
        etPack.setText(suggestedPack);
        etPack.setHint("Misalnya MaiShiranui_Skin1");
        etPack.setSingleLine(true);
        layout.addView(etPack);

        TextView lblTarget = new TextView(ctx);
        lblTarget.setText("\nNama model target (opsional; kosongkan = pertahankan nama file .dff asli. Untuk skin/kendaraan yang perlu diganti nama, ketuk daftar cepat di bawah):");
        lblTarget.setTextSize(12);
        layout.addView(lblTarget);

        EditText etTarget = new EditText(ctx);
        etTarget.setHint("Kosongkan untuk nama asli, atau isi seperti truth / infernus");
        etTarget.setSingleLine(true);
        layout.addView(etTarget);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnPickSkin = new Button(ctx);
        btnPickSkin.setText("Pilih ID Skin");
        btnPickSkin.setOnClickListener(v -> showIdeSelectorDialog(true, etTarget));
        Button btnPickVeh = new Button(ctx);
        btnPickVeh.setText("Pilih ID Kendaraan");
        btnPickVeh.setOnClickListener(v -> showIdeSelectorDialog(false, etTarget));
        Button btnClearTarget = new Button(ctx);
        btnClearTarget.setText("Pertahankan nama asli");
        btnClearTarget.setOnClickListener(v -> etTarget.setText(""));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(btnPickSkin, lp);
        btnRow.addView(btnPickVeh, lp);
        btnRow.addView(btnClearTarget, lp);
        layout.addView(btnRow);

        TextView tvHint = new TextView(ctx);
        tvHint.setText("\nCatatan: PNG/JPG/WEBP dan PC .txd otomatis dikompilasi menjadi pustaka tekstur Android, sedangkan .dff/.ifp/.col otomatis dimuat ke models.img virtual saat masuk game, tanpa mengubah gta3.img resmi sama sekali.");
        tvHint.setTextSize(11);
        layout.addView(tvHint);

        new AlertDialog.Builder(ctx)
                .setTitle("Atur dan Kompilasi Paket Model / Tekstur")
                .setView(sv)
                .setPositiveButton("Mulai Kompilasi dan Pasang", (d, w) -> {
                    String packName = etPack.getText().toString().trim();
                    String targetModel = etTarget.getText().toString().trim();
                    runAssetImport(uris, packName, targetModel.isEmpty() ? null : targetModel);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showIdeSelectorDialog(boolean isSkins, EditText targetField) {
        Context ctx = requireContext();
        Context appCtx = ctx.getApplicationContext();
        Toast.makeText(ctx, isSkins ? "Membaca SAMP/peds.ide…" : "Membaca SAMP/vehicles.ide…", Toast.LENGTH_SHORT).show();

        ioExecutor.execute(() -> {
            List<ModAssetTool.IdeEntry> allEntries = isSkins
                    ? ModAssetTool.loadPedSkins(appCtx)
                    : ModAssetTool.loadVehicles(appCtx);

            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) return;
                if (allEntries.isEmpty()) {
                    Toast.makeText(ctx,
                            isSkins ? "SAMP/peds.ide tidak ditemukan (deploy data game dulu)" : "SAMP/vehicles.ide tidak ditemukan (deploy data game dulu)",
                            Toast.LENGTH_LONG).show();
                    return;
                }

                int pad = (int) (12 * getResources().getDisplayMetrics().density);
                LinearLayout box = new LinearLayout(ctx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(pad, pad / 2, pad, pad / 2);

                EditText etSearch = new EditText(ctx);
                etSearch.setHint(isSkins ? "Cari ID atau nama skin (misalnya 1 / truth / swat)" : "Cari ID atau nama kendaraan (misalnya 411 / infernus / sultan)");
                etSearch.setSingleLine(true);
                box.addView(etSearch);

                List<ModAssetTool.IdeEntry> filtered = new ArrayList<>(allEntries);
                List<String> labels = new ArrayList<>(allEntries.size());
                for (ModAssetTool.IdeEntry e : allEntries) labels.add(e.displayLabel());

                ArrayAdapter<String> listAdapter = new ArrayAdapter<>(ctx, android.R.layout.simple_list_item_1, labels);
                ListView lv = new ListView(ctx);
                lv.setAdapter(listAdapter);
                int listHeight = (int) (220 * getResources().getDisplayMetrics().density);
                box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

                AlertDialog pickerDlg = new AlertDialog.Builder(ctx)
                        .setTitle(isSkins ? "Pilih Skin SA-MP Target" : "Pilih Kendaraan SA-MP Target")
                        .setView(box)
                        .setNegativeButton("Batal", null)
                        .create();

                etSearch.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        String q = s.toString().trim().toLowerCase(Locale.ROOT);
                        filtered.clear();
                        labels.clear();
                        for (ModAssetTool.IdeEntry e : allEntries) {
                            if (q.isEmpty()
                                    || String.valueOf(e.id).contains(q)
                                    || e.modelName.toLowerCase(Locale.ROOT).contains(q)
                                    || e.extra.toLowerCase(Locale.ROOT).contains(q)) {
                                filtered.add(e);
                                labels.add(e.displayLabel());
                            }
                        }
                        listAdapter.notifyDataSetChanged();
                    }
                });

                lv.setOnItemClickListener((parent, view, position, id) -> {
                    if (position >= 0 && position < filtered.size()) {
                        ModAssetTool.IdeEntry picked = filtered.get(position);
                        targetField.setText(picked.modelName);
                        Toast.makeText(ctx, "Dipilih " + picked.displayLabel(), Toast.LENGTH_SHORT).show();
                        pickerDlg.dismiss();
                    }
                });

                pickerDlg.show();
            });
        });
    }

    private void runAssetImport(List<Uri> uris, String packName, @Nullable String targetModel) {
        Context ctx = requireContext();
        Context appCtx = ctx.getApplicationContext();

        TextView tvProg = new TextView(ctx);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        tvProg.setPadding(pad, pad, pad, pad);
        tvProg.setText("Menyiapkan parsing dan kompilasi aset…");

        AlertDialog progDlg = new AlertDialog.Builder(ctx)
                .setTitle("Mengompilasi dan memasang mod")
                .setView(tvProg)
                .setCancelable(false)
                .create();
        progDlg.show();

        ioExecutor.execute(() -> {
            try {
                ModAssetTool.ImportResult res = ModAssetTool.importAssetPack(
                        appCtx,
                        uris,
                        packName,
                        targetModel,
                        msg -> {
                            if (!isAdded()) return;
                            requireActivity().runOnUiThread(() -> {
                                if (progDlg.isShowing()) tvProg.setText(msg);
                            });
                        }
                );

                // Ensure Modloader master toggle is enabled so the installed pack works right away
                boolean autoEnabledMaster = false;
                if (!prefs.getBoolean("modloader", false)) {
                    prefs.edit().putBoolean("modloader", true).commit();
                    Utils.saveSettings(appCtx);
                    autoEnabledMaster = true;
                }
                final boolean enabledNow = autoEnabledMaster;

                androidx.fragment.app.FragmentActivity act = getActivity();
                if (act == null || !isAdded()) return;
                act.runOnUiThread(() -> {
                    if (progDlg.isShowing()) progDlg.dismiss();
                    if (!isAdded() || getContext() == null) return;

                    if (enabledNow) {
                        configureSectionPanel();
                    }
                    reloadCurrentTab();

                    StringBuilder detail = new StringBuilder();
                    detail.append("Folder paket mod: modloader/").append(res.packName).append("\n");
                    detail.append("• File model: ").append(res.modelCount).append(" file (otomatis dimuat ke models.img virtual saat masuk game)\n");
                    if (res.renamedPrimaryModel != null) {
                        detail.append("• Model utama diganti nama menjadi: ").append(res.renamedPrimaryModel).append("\n");
                    }
                    if (res.compiledTextureCount > 0) {
                        detail.append("• Tekstur terkompilasi: ").append(res.compiledTextureCount)
                                .append(" gambar → texdb/").append(res.texDbName).append("/\n");
                    }
                    if (res.passthroughFileCount > 0) {
                        detail.append("• File pendamping diimpor apa adanya: ").append(res.passthroughFileCount).append(" file\n");
                    }
                    if (enabledNow) {
                        detail.append("• Saklar utama Modloader otomatis diaktifkan\n");
                    }
                    if (!res.warnings.isEmpty()) {
                        detail.append("\nCatatan:\n");
                        for (String w : res.warnings) {
                            detail.append("- ").append(w).append("\n");
                        }
                    }

                    new AlertDialog.Builder(getContext())
                            .setTitle("Kompilasi dan pemasangan berhasil")
                            .setMessage(detail.toString().trim())
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception e) {
                androidx.fragment.app.FragmentActivity act = getActivity();
                if (act == null || !isAdded()) return;
                act.runOnUiThread(() -> {
                    if (progDlg.isShowing()) progDlg.dismiss();
                    if (!isAdded() || getContext() == null) return;
                    new AlertDialog.Builder(getContext())
                            .setTitle("Impor gagal")
                            .setMessage(e.getMessage() != null ? e.getMessage() : e.toString())
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void showAmlCoreSettingsDialog() {
        Context ctx = requireContext();
        ModManager.AmlCoreSettings cur = ModManager.readAmlCoreSettings(ctx);

        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, 0);

        TextView lblFake = new TextView(ctx);
        lblFake.setText("Nama paket samaran (FakePackageName, untuk dikenali plugin GTA:SA):");
        lblFake.setTextSize(12);
        layout.addView(lblFake);

        EditText etFake = new EditText(ctx);
        etFake.setText(cur.fakePackageName);
        etFake.setSingleLine(true);
        layout.addView(etFake);

        CheckBox cbOverlay = new CheckBox(ctx);
        cbOverlay.setText("Tampilkan notifikasi mod AML dimuat saat masuk game (disarankan dimatikan di Android 12+ agar tidak menutupi keyboard)");
        cbOverlay.setChecked(cur.showModsOverlay);
        layout.addView(cbOverlay);

        CheckBox cbLogFile = new CheckBox(ctx);
        cbLogFile.setText("Tulis log AML ke android_log_print.txt");
        cbLogFile.setChecked(cur.printLogsToFile);
        layout.addView(cbLogFile);

        CheckBox cbVerbose = new CheckBox(ctx);
        cbVerbose.setText("Output log detail (catat info pemuatan level INFO)");
        cbVerbose.setChecked(cur.verboseLogs);
        layout.addView(cbVerbose);

        CheckBox cbSignal = new CheckBox(ctx);
        cbSignal.setText("Aktifkan penangkap sinyal crash AML (default mati, disarankan tetap memakai log crash native client ini)");
        cbSignal.setChecked(cur.signalHandler);
        layout.addView(cbSignal);

        new AlertDialog.Builder(ctx)
                .setTitle("Konfigurasi Inti AML (ModLoaderCore.ini)")
                .setView(layout)
                .setPositiveButton("Simpan", (d, w) -> {
                    ModManager.AmlCoreSettings updated = new ModManager.AmlCoreSettings();
                    updated.fakePackageName = etFake.getText().toString().trim();
                    updated.showModsOverlay = cbOverlay.isChecked();
                    updated.printLogsToFile = cbLogFile.isChecked();
                    updated.verboseLogs = cbVerbose.isChecked();
                    updated.signalHandler = cbSignal.isChecked();
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        ModManager.saveAmlCoreSettings(appCtx, updated);
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() ->
                                Toast.makeText(ctx, "ModLoaderCore.ini disimpan", Toast.LENGTH_SHORT).show());
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void applyJPatchSafePreset() {
        Context ctx = requireContext();
        new AlertDialog.Builder(ctx)
                .setTitle("Terapkan Preset Aman SA-MP")
                .setMessage("Nilai rekomendasi aman SA-MP 2.10 akan ditulis ke JPatch.ini: aktifkan anti-crash 2.10 / dinding kabut / fisika frame rate tinggi / optimasi NEON, matikan UVAnim / paksa format tekstur / perluasan memori streaming berulang yang bentrok dengan client ini. Lanjutkan?")
                .setPositiveButton("Terapkan", (d, w) -> {
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        ModManager.applyJPatchSampSafePreset(appCtx);
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() -> {
                            Toast.makeText(ctx, "Preset aman SA-MP diterapkan ke JPatch.ini", Toast.LENGTH_SHORT).show();
                            reloadCurrentTab();
                        });
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showAddJPatchKeyDialog() {
        Context ctx = requireContext();
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, 0);

        EditText etSec = new EditText(ctx);
        etSec.setHint("Nama Section (default Patches)");
        etSec.setText("Patches");
        layout.addView(etSec);

        EditText etKey = new EditText(ctx);
        etKey.setHint("Kunci konfigurasi Key (misalnya FixWaterQuadrant)");
        layout.addView(etKey);

        EditText etVal = new EditText(ctx);
        etVal.setHint("Nilai Value (misalnya 1 atau 0)");
        etVal.setText("1");
        layout.addView(etVal);

        new AlertDialog.Builder(ctx)
                .setTitle("Tambah Item Konfigurasi JPatch.ini")
                .setView(layout)
                .setPositiveButton("Simpan", (d, w) -> {
                    String rawSec = etSec.getText().toString().trim();
                    final String sec = rawSec.isEmpty() ? "Patches" : rawSec;
                    final String key = etKey.getText().toString().trim();
                    final String val = etVal.getText().toString().trim();
                    if (key.isEmpty()) return;
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        ModManager.saveJPatchOption(appCtx, sec, key, val);
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() -> {
                            Toast.makeText(ctx, "Ditulis ke " + key + "=" + val, Toast.LENGTH_SHORT).show();
                            reloadCurrentTab();
                        });
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showEditJPatchValueDialog(ModManager.JPatchOption opt) {
        Context ctx = requireContext();
        EditText etVal = new EditText(ctx);
        etVal.setText(opt.value);
        etVal.setSingleLine(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(etVal, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(ctx)
                .setTitle("Edit " + opt.key)
                .setView(wrap)
                .setPositiveButton("Simpan", (d, w) -> {
                    String val = etVal.getText().toString().trim();
                    opt.value = val;
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        ModManager.saveJPatchOption(appCtx, opt.section, opt.key, val);
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(this::reloadCurrentTab);
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showLogsDialog() {
        Context ctx = requireContext();
        String[] choices = {
                "Log AML (android_log_print.txt)",
                "Log client terbaru (ModLoader / Hook)",
                "Log MonetLoader (logs/monetloader.log)",
                "Log mesin CLEO (cleo/cleo.log)"
        };
        new AlertDialog.Builder(ctx)
                .setTitle("Pilih log yang ingin dilihat")
                .setItems(choices, (d, which) -> {
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        File logFile;
                        if (which == 0) logFile = ModManager.getAmlLogFile(appCtx);
                        else if (which == 1) logFile = ModManager.getLatestClientLogFile(appCtx);
                        else if (which == 2) logFile = ModManager.getMonetLogFile(appCtx);
                        else logFile = ModManager.getCleoLogFile(appCtx);

                        String content = ModManager.readLogTail(logFile, 32 * 1024);
                        if (content.isEmpty()) {
                            content = "Belum ada isi log.\nPath file: " + (logFile != null ? logFile.getAbsolutePath() : "Belum dibuat");
                        }
                        final String finalContent = content;
                        final File finalFile = logFile;
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() -> showLogTextPopup(choices[which], finalContent, finalFile));
                    });
                })
                .show();
    }

    private void showLogTextPopup(String title, String content, @Nullable File file) {
        Context ctx = requireContext();
        ScrollView sv = new ScrollView(ctx);
        TextView tv = new TextView(ctx);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(10);
        tv.setTextIsSelectable(true);
        tv.setText(content);
        sv.addView(tv);

        AlertDialog.Builder b = new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Salin", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("mod_log", content));
                        Toast.makeText(ctx, "Log disalin", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Tutup", null);
        if (file != null && file.isFile()) {
            b.setNeutralButton("Kosongkan", (d, w) -> ioExecutor.execute(() -> {
                file.delete();
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> Toast.makeText(ctx, "File log dikosongkan", Toast.LENGTH_SHORT).show());
            }));
        }
        b.show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Tidak dapat membuka tautan: " + url, Toast.LENGTH_SHORT).show();
        }
    }

    private void moveModLoaderPriority(ModManager.ModLoaderEntry target, int delta) {
        Context appCtx = requireContext().getApplicationContext();
        ioExecutor.execute(() -> {
            synchronized (modLoaderCache) {
                int idx = modLoaderCache.indexOf(target);
                int swapIdx = idx + delta;
                if (idx < 0 || swapIdx < 0 || swapIdx >= modLoaderCache.size()) return;
                ModManager.ModLoaderEntry other = modLoaderCache.get(swapIdx);
                modLoaderCache.set(idx, other);
                modLoaderCache.set(swapIdx, target);
                // Reassign descending priorities cleanly (e.g. 100, 90, 80...)
                int base = modLoaderCache.size() * 10;
                for (int i = 0; i < modLoaderCache.size(); i++) {
                    modLoaderCache.get(i).priority = base - i * 10;
                }
                ModManager.saveModLoaderConfig(appCtx, modLoaderCache);
            }
            if (!isAdded()) return;
            requireActivity().runOnUiThread(this::reloadCurrentTab);
        });
    }

    // ══════════ RecyclerView Adapter ══════════

    private class ModListAdapter extends RecyclerView.Adapter<ModListAdapter.VH> {

        class VH extends RecyclerView.ViewHolder {
            final TextView title, subtitle, badge, btnValue;
            final ImageView btnUp, btnDown, btnDelete;
            final Switch swEnabled;

            VH(@NonNull View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.tv_item_title);
                subtitle = itemView.findViewById(R.id.tv_item_subtitle);
                badge = itemView.findViewById(R.id.tv_item_badge);
                btnUp = itemView.findViewById(R.id.btn_item_up);
                btnDown = itemView.findViewById(R.id.btn_item_down);
                btnValue = itemView.findViewById(R.id.btn_item_value);
                swEnabled = itemView.findViewById(R.id.switch_item_enabled);
                btnDelete = itemView.findViewById(R.id.btn_item_delete);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mod_entry, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            RowItem item = rows.get(position);
            Context ctx = h.itemView.getContext();

            h.title.setText(item.title);
            h.subtitle.setText(item.subtitle);

            int accentColor = LauncherThemeManager.getAccentColor(ctx);
            if (item.badge != null && !item.badge.isEmpty()) {
                h.badge.setVisibility(View.VISIBLE);
                h.badge.setText(item.badge);
                h.badge.setTextColor(item.badgeDanger ? ctx.getColor(R.color.launcher_danger) : accentColor);
            } else {
                h.badge.setVisibility(View.GONE);
            }

            h.btnUp.setVisibility(item.showUpDown ? View.VISIBLE : View.GONE);
            h.btnDown.setVisibility(item.showUpDown ? View.VISIBLE : View.GONE);
            if (item.showUpDown && item.payload instanceof ModManager.ModLoaderEntry) {
                ModManager.ModLoaderEntry entry = (ModManager.ModLoaderEntry) item.payload;
                h.btnUp.setOnClickListener(v -> moveModLoaderPriority(entry, -1));
                h.btnDown.setOnClickListener(v -> moveModLoaderPriority(entry, 1));
            }

            if (item.showSwitch) {
                h.swEnabled.setVisibility(View.VISIBLE);
                h.btnValue.setVisibility(View.GONE);
                LauncherThemeManager.applySwitchTheme(h.swEnabled, accentColor);
                h.swEnabled.setOnCheckedChangeListener(null);
                h.swEnabled.setChecked(item.checked);
                h.swEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
                    item.checked = isChecked;
                    onRowToggle(item, isChecked);
                });
            } else {
                h.swEnabled.setVisibility(View.GONE);
                h.btnValue.setVisibility(View.VISIBLE);
                h.btnValue.setTextColor(accentColor);
                h.btnValue.setText(item.valueText != null ? item.valueText : "");
                h.btnValue.setOnClickListener(v -> {
                    if (item.payload instanceof ModManager.JPatchOption) {
                        showEditJPatchValueDialog((ModManager.JPatchOption) item.payload);
                    }
                });
            }

            h.btnDelete.setVisibility(item.showDelete ? View.VISIBLE : View.GONE);
            h.btnDelete.setOnClickListener(v -> confirmDelete(item));
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    private void onRowToggle(RowItem item, boolean isChecked) {
        Context appCtx = requireContext().getApplicationContext();
        if (item.payload instanceof ModManager.ModLoaderEntry) {
            ModManager.ModLoaderEntry entry = (ModManager.ModLoaderEntry) item.payload;
            entry.enabled = isChecked;
            ioExecutor.execute(() -> {
                synchronized (modLoaderCache) {
                    ModManager.saveModLoaderConfig(appCtx, modLoaderCache);
                }
                if (!isAdded()) return;
                requireActivity().runOnUiThread(this::reloadCurrentTab);
            });
        } else if (item.payload instanceof ModManager.FileModEntry) {
            ModManager.FileModEntry entry = (ModManager.FileModEntry) item.payload;
            ioExecutor.execute(() -> {
                File renamed = ModManager.toggleDisabledFile(entry.file, isChecked);
                if (renamed != null) {
                    entry.file = renamed;
                    entry.enabled = isChecked;
                    if (entry.isJPatch) {
                        prefs.edit().putBoolean("jpatch_enabled", isChecked).commit();
                        Utils.saveSettings(appCtx);
                    }
                }
                androidx.fragment.app.FragmentActivity act = getActivity();
                if (act == null || !isAdded()) return;
                act.runOnUiThread(() -> {
                    if (isAdded()) reloadCurrentTab();
                });
            });
        } else if (item.payload instanceof ModManager.JPatchOption) {
            ModManager.JPatchOption opt = (ModManager.JPatchOption) item.payload;
            opt.value = isChecked ? "1" : "0";
            ioExecutor.execute(() -> ModManager.saveJPatchOption(appCtx, opt.section, opt.key, opt.value));
        }
    }

    private void confirmDelete(RowItem item) {
        Context ctx = requireContext();
        new AlertDialog.Builder(ctx)
                .setTitle("Konfirmasi Hapus")
                .setMessage("Yakin ingin menghapus permanen \"" + item.title + "\"? Tindakan ini tidak bisa dibatalkan.")
                .setPositiveButton("Hapus", (d, w) -> {
                    Context appCtx = ctx.getApplicationContext();
                    ioExecutor.execute(() -> {
                        if (item.payload instanceof ModManager.ModLoaderEntry) {
                            ModManager.ModLoaderEntry entry = (ModManager.ModLoaderEntry) item.payload;
                            ModManager.deleteRecursive(new File(ModManager.getModLoaderDir(appCtx), entry.name));
                            synchronized (modLoaderCache) {
                                modLoaderCache.remove(entry);
                                ModManager.saveModLoaderConfig(appCtx, modLoaderCache);
                            }
                        } else if (item.payload instanceof ModManager.FileModEntry) {
                            ModManager.FileModEntry entry = (ModManager.FileModEntry) item.payload;
                            ModManager.deleteRecursive(entry.file);
                        }
                        if (!isAdded()) return;
                        requireActivity().runOnUiThread(() -> {
                            Toast.makeText(ctx, "Dihapus " + item.title, Toast.LENGTH_SHORT).show();
                            reloadCurrentTab();
                        });
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }
}
