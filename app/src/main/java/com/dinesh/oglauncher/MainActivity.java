package com.dinesh.oglauncher;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * OG TV Launcher — Standalone Pawan Kalyan "They Call Him OG" Console for TCL Android TV.
 * 3 Tabs: HOME (Hero + Live Backdrop + Signature Dock), CINEMA (Streaming + Local Players),
 * APPS (Glass Category Sidebar + 4-Column Grid).
 */
public class MainActivity extends Activity implements AppCardAdapter.Listener {

    private static final String BOOT_PREFS = "og_boot_prefs";
    private static final String KEY_LAST_BOOT = "last_live_tv_boot";
    private static final int TAB_HOME = 0;
    private static final int TAB_CINEMA = 1;
    private static final int TAB_APPS = 2;

    private String liveTvPackage;
    private boolean bootToLiveTv;
    private boolean wakeToLiveTv = false;

    private VideoBackdropView backdropView;
    private OgAudioEngine audioEngine;
    private AppRepository appRepo;
    private OgAssetStore assetStore;
    private final Handler heroHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingHeroSwitch;
    private String activeHeroPkg = null;

    // Top bar
    private View tabHome, tabCinema, tabApps;
    private TextView tabHomeText, tabCinemaText, tabAppsText;
    private View tabHomeBar, tabCinemaBar, tabAppsBar;
    private TextView statusClock;
    private ImageButton btnAudio, btnInputs, btnSettings;
    private ImageView iconWifi;
    private int sceneAccent = SceneAccent.DEFAULT;

    // Panels
    private View panelHome, panelCinema, panelApps;
    private TextView heroSubtitle;
    private TextView appsGridTitle;

    // Adapters
    private AppCardAdapter homeDockAdapter;
    private AppCardAdapter cinemaStreamingAdapter;
    private AppCardAdapter cinemaPlayersAdapter;
    private AppCardAdapter appsGridAdapter;
    private CategoryAdapter categoryAdapter;
    private final List<CategoryAdapter.CategoryItem> categories = new ArrayList<>();

    private RecyclerView homeDockRv;
    private RecyclerView cinemaStreamingRv;
    private RecyclerView appsSidebarRv;

    private int currentTab = TAB_HOME;
    private int currentCategoryIndex = 0;
    private int customSceneIndex = 0;

    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateClockAndWifi();
            clockHandler.postDelayed(this, 15_000);
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshApps();
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : null;
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                wakeToLiveTv = true;
            } else if (Intent.ACTION_SCREEN_ON.equals(action) && wakeToLiveTv) {
                wakeToLiveTv = false;
                if (hasWindowFocus()) {
                    launchLiveTvQuietly();
                }
            }
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        liveTvPackage = getString(R.string.live_tv_package).trim();
        bootToLiveTv = getResources().getBoolean(R.bool.boot_to_live_tv);
        audioEngine = new OgAudioEngine(this);
        appRepo = new AppRepository(this);
        assetStore = new OgAssetStore(this);

        bindViews();
        setupRecyclerViews();
        setupNavigationAndActions();
        refreshApps();
        updateAudioIcon();
        assetStore.preloadAllAsync(null);
        switchTab(TAB_HOME, false);

        // Register for app install/uninstall updates
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        registerReceiver(packageReceiver, filter);

        IntentFilter screenFilter = new IntentFilter();
        screenFilter.addAction(Intent.ACTION_SCREEN_OFF);
        screenFilter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, screenFilter);

        // Initial focus on the Signature Dock
        homeDockRv.post(() -> {
            View first = homeDockRv.getChildAt(0);
            if (first != null) {
                first.requestFocus();
            } else {
                findViewById(R.id.btn_act_dish).requestFocus();
            }
        });
    }

    private void bindViews() {
        backdropView = findViewById(R.id.backdrop_view);

        tabHome = findViewById(R.id.tab_home);
        tabCinema = findViewById(R.id.tab_cinema);
        tabApps = findViewById(R.id.tab_apps);
        tabHomeText = findViewById(R.id.tab_home_text);
        tabCinemaText = findViewById(R.id.tab_cinema_text);
        tabAppsText = findViewById(R.id.tab_apps_text);
        tabHomeBar = findViewById(R.id.tab_home_bar);
        tabCinemaBar = findViewById(R.id.tab_cinema_bar);
        tabAppsBar = findViewById(R.id.tab_apps_bar);
        backdropView.setAccentListener(this::applySceneAccent);

        statusClock = findViewById(R.id.status_clock);
        btnAudio = findViewById(R.id.btn_audio);
        btnInputs = findViewById(R.id.btn_inputs);
        iconWifi = findViewById(R.id.icon_wifi);
        btnSettings = findViewById(R.id.btn_settings);

        panelHome = findViewById(R.id.panel_home);
        panelCinema = findViewById(R.id.panel_cinema);
        panelApps = findViewById(R.id.panel_apps);

        heroSubtitle = findViewById(R.id.hero_subtitle);
        appsGridTitle = findViewById(R.id.apps_grid_title);

        homeDockRv = findViewById(R.id.home_dock_rv);
        cinemaStreamingRv = findViewById(R.id.cinema_streaming_rv);
        appsSidebarRv = findViewById(R.id.apps_sidebar_rv);
    }

    private void setupRecyclerViews() {
        homeDockAdapter = new AppCardAdapter(this, assetStore, false);
        homeDockRv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        homeDockRv.setHasFixedSize(true);
        homeDockRv.setItemViewCacheSize(12);
        homeDockRv.setItemAnimator(null);
        homeDockRv.setAdapter(homeDockAdapter);

        cinemaStreamingAdapter = new AppCardAdapter(this, assetStore, false);
        cinemaStreamingRv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        cinemaStreamingRv.setHasFixedSize(true);
        cinemaStreamingRv.setItemViewCacheSize(10);
        cinemaStreamingRv.setItemAnimator(null);
        cinemaStreamingRv.setAdapter(cinemaStreamingAdapter);

        RecyclerView cinemaPlayersRv = findViewById(R.id.cinema_players_rv);
        cinemaPlayersAdapter = new AppCardAdapter(this, assetStore, false);
        cinemaPlayersRv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        cinemaPlayersRv.setHasFixedSize(true);
        cinemaPlayersRv.setItemViewCacheSize(10);
        cinemaPlayersRv.setItemAnimator(null);
        cinemaPlayersRv.setAdapter(cinemaPlayersAdapter);

        RecyclerView appsGridRv = findViewById(R.id.apps_grid_rv);
        appsGridAdapter = new AppCardAdapter(this, assetStore, true);
        appsGridRv.setLayoutManager(new GridLayoutManager(this, 4));
        appsGridRv.setHasFixedSize(true);
        appsGridRv.setItemViewCacheSize(16);
        appsGridRv.setItemAnimator(null);
        appsGridRv.setAdapter(appsGridAdapter);

        categories.add(new CategoryAdapter.CategoryItem("all", "All Apps", 0));
        categories.add(new CategoryAdapter.CategoryItem("streaming", "Streaming", 0));
        categories.add(new CategoryAdapter.CategoryItem("players", "Media & Players", 0));
        categories.add(new CategoryAdapter.CategoryItem("tools", "Browsers & Tools", 0));
        categories.add(new CategoryAdapter.CategoryItem("recent", "Recent", 0));

        categoryAdapter = new CategoryAdapter(categories, (pos, item) -> {
            audioEngine.playFocus();
            currentCategoryIndex = pos;
            updateAppsGridForCategory(item);
        });
        appsSidebarRv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false));
        appsSidebarRv.setAdapter(categoryAdapter);
    }

    private void setupNavigationAndActions() {
        setupTab(tabHome, TAB_HOME);
        setupTab(tabCinema, TAB_CINEMA);
        setupTab(tabApps, TAB_APPS);

        View btnActDish = findViewById(R.id.btn_act_dish);
        btnActDish.setOnClickListener(v -> {
            audioEngine.playSelect();
            if (!liveTvPackage.isEmpty()) launchPackage(liveTvPackage);
        });
        attachFocusSound(btnActDish);

        btnAudio.setOnClickListener(v -> {
            boolean muted = audioEngine.toggleMute();
            updateAudioIcon();
            Toast.makeText(this, muted ? "OG Audio Muted" : "OG Audio Active", Toast.LENGTH_SHORT).show();
        });
        attachFocusSound(btnAudio);

        btnInputs.setOnClickListener(v -> {
            audioEngine.playSelect();
            openInputs();
        });
        attachFocusSound(btnInputs);

        btnSettings.setOnClickListener(v -> openControlCenter(false));
        attachFocusSound(btnSettings);
        iconWifi.setOnClickListener(v -> openControlCenter(true));
        attachFocusSound(iconWifi);
    }

    private void setupTab(View tabView, int tabIndex) {
        tabView.setOnClickListener(v -> {
            audioEngine.playSelect();
            switchTab(tabIndex, true);
        });
        tabView.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                audioEngine.playFocus();
                if (currentTab != tabIndex) {
                    switchTab(tabIndex, false);
                }
            }
        });
    }

    private void attachFocusSound(View v) {
        v.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) {
                audioEngine.playFocus();
                view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start();
            } else {
                view.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120).start();
            }
        });
    }

    private void switchTab(int tabIndex, boolean focusContent) {
        int prevTab = currentTab;
        currentTab = tabIndex;

        View targetPanel = (tabIndex == TAB_HOME) ? panelHome
                : (tabIndex == TAB_CINEMA ? panelCinema : panelApps);
        float slidePx = (tabIndex >= prevTab ? 26f : -26f) * getResources().getDisplayMetrics().density;

        panelHome.setVisibility(tabIndex == TAB_HOME ? View.VISIBLE : View.GONE);
        panelCinema.setVisibility(tabIndex == TAB_CINEMA ? View.VISIBLE : View.GONE);
        panelApps.setVisibility(tabIndex == TAB_APPS ? View.VISIBLE : View.GONE);

        // GPU-accelerated directional slide + fade transition between tabs
        if (prevTab != tabIndex) {
            targetPanel.animate().cancel();
            targetPanel.setAlpha(0f);
            targetPanel.setTranslationX(slidePx);
            targetPanel.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(190)
                    .setInterpolator(new DecelerateInterpolator(1.8f))
                    .withLayer()
                    .start();
        } else {
            targetPanel.setAlpha(1f);
            targetPanel.setTranslationX(0f);
        }

        styleTab(tabHomeText, tabHomeBar, tabIndex == TAB_HOME);
        styleTab(tabCinemaText, tabCinemaBar, tabIndex == TAB_CINEMA);
        styleTab(tabAppsText, tabAppsBar, tabIndex == TAB_APPS);

        applyBackdropForCurrentTab();

        if (focusContent) {
            if (tabIndex == TAB_HOME) {
                homeDockRv.requestFocus();
            } else if (tabIndex == TAB_CINEMA) {
                cinemaStreamingRv.requestFocus();
            } else if (tabIndex == TAB_APPS) {
                appsSidebarRv.requestFocus();
            }
        }
    }

    private void openControlCenter(boolean focusNetwork) {
        audioEngine.playSelect();
        ControlCenter.show(this, sceneAccent, audioEngine::playSelect, focusNetwork);
    }

    /** Tints focus stroke and tab underline with the dominant hue of the current backdrop. */
    private void applySceneAccent(int color) {
        sceneAccent = color;
        AppCardAdapter.setAccent(color);
        int[] laser = {SceneAccent.withAlpha(color, 0), color, SceneAccent.withAlpha(color, 0)};
        for (View bar : new View[]{tabHomeBar, tabCinemaBar, tabAppsBar}) {
            bar.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, laser));
        }
    }

    private void styleTab(TextView text, View bar, boolean active) {
        text.setTextColor(getColor(active ? R.color.og_text_primary : R.color.og_text_secondary));
        bar.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
    }

    private void cycleHomeScene() {
        assetStore.rescan();
        List<File> scenes = assetStore.getHomeScenes();
        activeHeroPkg = null;
        if (scenes.isEmpty()) {
            customSceneIndex = (customSceneIndex + 1) % 3;
            int[] builtIns = {R.drawable.bg_home, R.drawable.bg_cinema, R.drawable.bg_apps};
            String[] names = {"OG Storm Noir", "OG Crimson Dragon", "OG Midnight Steel"};
            backdropView.setScene(null, null, builtIns[customSceneIndex]);
            heroSubtitle.setText(names[customSceneIndex]);
            return;
        }
        customSceneIndex = (customSceneIndex + 1) % scenes.size();
        File next = scenes.get(customSceneIndex);
        String base = next.getName().replace(".mp4", "");
        backdropView.setScene(next, assetStore.getCachedBackdrop(assetStore.getTabImage(base)), R.drawable.bg_home);
        heroSubtitle.setText("Live Scene  •  " + base.toUpperCase(Locale.US));
    }

    private void applyBackdropForCurrentTab() {
        activeHeroPkg = null;
        if (pendingHeroSwitch != null) heroHandler.removeCallbacks(pendingHeroSwitch);

        if (currentTab == TAB_HOME) {
            List<File> scenes = assetStore.getHomeScenes();
            File vid = !scenes.isEmpty()
                    ? scenes.get(customSceneIndex % scenes.size())
                    : assetStore.getTabVideo("home");
            File img = assetStore.getTabImage(vid != null ? vid.getName().replace(".mp4", "") : "home");
            backdropView.setScene(vid, assetStore.getCachedBackdrop(img), R.drawable.bg_home);
        } else if (currentTab == TAB_CINEMA) {
            File vid = assetStore.getTabVideo("cinema");
            if (vid == null) vid = assetStore.getTabVideo("dragon");
            File img = assetStore.getTabImage("cinema");
            if (img == null) img = assetStore.getTabImage("dragon");
            backdropView.setScene(vid, assetStore.getCachedBackdrop(img), R.drawable.bg_cinema);
        } else {
            // APPS tab stays pure static image (zero video decoder overhead while scrolling 24+ apps)
            File img = assetStore.getTabImage("apps");
            if (img == null) img = assetStore.getTabImage("katana");
            backdropView.setScene(null, assetStore.getCachedBackdrop(img), R.drawable.bg_apps);
        }
    }

    private void refreshApps() {
        appRepo.reload();
        homeDockAdapter.submit(appRepo.getHomeDock());
        cinemaStreamingAdapter.submit(appRepo.getStreamingApps());
        cinemaPlayersAdapter.submit(appRepo.getPlayerApps());

        categories.get(0).count = appRepo.getAllApps().size();
        categories.get(1).count = appRepo.getStreamingApps().size();
        categories.get(2).count = appRepo.getPlayerApps().size();
        categories.get(3).count = appRepo.getUtilityApps().size();
        categories.get(4).count = appRepo.getRecentApps().size();
        categoryAdapter.notifyDataSetChanged();

        updateAppsGridForCategory(categories.get(currentCategoryIndex));
    }

    private void updateAppsGridForCategory(CategoryAdapter.CategoryItem item) {
        appsGridTitle.setText(item.title.toUpperCase(Locale.US) + " (" + item.count + ")");
        switch (item.id) {
            case "streaming":
                appsGridAdapter.submit(appRepo.getStreamingApps());
                break;
            case "players":
                appsGridAdapter.submit(appRepo.getPlayerApps());
                break;
            case "tools":
                appsGridAdapter.submit(appRepo.getUtilityApps());
                break;
            case "recent":
                appsGridAdapter.submit(appRepo.getRecentApps());
                break;
            default:
                appsGridAdapter.submit(appRepo.getAllApps());
                break;
        }
    }

    private void updateAudioIcon() {
        btnAudio.setImageResource(audioEngine.isMuted() ? R.drawable.ic_sound_off : R.drawable.ic_sound_on);
    }

    private void updateClockAndWifi() {
        statusClock.setText(clockFormat.format(new Date()));
        boolean online = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && cm.getActiveNetwork() != null) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                online = nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
        } catch (Exception ignored) {
        }
        iconWifi.setAlpha(online ? 1.0f : 0.3f);
    }

    private void openInputs() {
        // Launch TCL TV / HDMI switcher
        String[] candidates = {"com.tcl.tv", "com.android.tv.settings"};
        for (String pkg : candidates) {
            Intent i = appRepo.getLaunchIntent(pkg);
            if (i != null) {
                try {
                    startActivity(i);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void launchPackage(@NonNull String pkg) {
        Intent intent = appRepo.getLaunchIntent(pkg);
        if (intent == null) {
            Toast.makeText(this, "App not installed: " + pkg, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            appRepo.recordLaunch(pkg);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Unable to open " + pkg, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onAppClick(AppRepository.AppItem item) {
        audioEngine.playSelect();
        launchPackage(item.packageName);
    }

    @Override
    public void onAppLongClick(AppRepository.AppItem item) {
        audioEngine.playSelect();
        showAppOptionsDialog(item);
    }

    private void showAppOptionsDialog(AppRepository.AppItem item) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_app_options);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        TextView title = dialog.findViewById(R.id.opt_title);
        TextView pkg = dialog.findViewById(R.id.opt_pkg);
        TextView btnOpen = dialog.findViewById(R.id.opt_open);
        TextView btnPin = dialog.findViewById(R.id.opt_pin);
        TextView btnInfo = dialog.findViewById(R.id.opt_info);
        TextView btnRefresh = dialog.findViewById(R.id.opt_refresh);

        title.setText(item.label);
        pkg.setText(item.packageName);
        boolean pinned = appRepo.isPinned(item.packageName);
        btnPin.setText(pinned ? "Unpin from Home Dock" : "Pin to Home Dock");

        btnOpen.setOnClickListener(v -> {
            audioEngine.playSelect();
            dialog.dismiss();
            launchPackage(item.packageName);
        });
        btnPin.setOnClickListener(v -> {
            audioEngine.playSelect();
            boolean nowPinned = appRepo.togglePin(item.packageName);
            dialog.dismiss();
            refreshApps();
            Toast.makeText(this, nowPinned ? "Pinned to Home Dock" : "Removed from Pinned", Toast.LENGTH_SHORT).show();
        });
        btnInfo.setOnClickListener(v -> {
            audioEngine.playSelect();
            dialog.dismiss();
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.fromParts("package", item.packageName, null));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception ignored) {
            }
        });
        btnRefresh.setOnClickListener(v -> {
            audioEngine.playSelect();
            dialog.dismiss();
            assetStore.rescan();
            refreshApps();
            applyBackdropForCurrentTab();
            Toast.makeText(this, "OG Artwork & Scenes Refreshed", Toast.LENGTH_SHORT).show();
        });

        dialog.show();
        btnOpen.requestFocus();
    }

    @Override
    public void onAppFocused(AppRepository.AppItem item) {
        audioEngine.playFocus();
        if (currentTab == TAB_HOME) {
            heroSubtitle.setText(item.label);
        }
        // Debounced per-app dynamic hero switch (zero lag during rapid D-pad scrolling)
        if (pendingHeroSwitch != null) heroHandler.removeCallbacks(pendingHeroSwitch);
        pendingHeroSwitch = () -> {
            File appHeroVid = assetStore.getAppHeroVideo(item.packageName);
            File appHeroImg = assetStore.getAppHeroImage(item.packageName);
            if (appHeroVid != null || appHeroImg != null) {
                activeHeroPkg = item.packageName;
                backdropView.setScene(appHeroVid, assetStore.getCachedBackdrop(appHeroImg), R.drawable.bg_home);
            } else if (activeHeroPkg != null) {
                applyBackdropForCurrentTab();
            }
        };
        heroHandler.postDelayed(pendingHeroSwitch, 220);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (currentTab != TAB_HOME) {
                switchTab(TAB_HOME, true);
                return true;
            }
            return true; // Never exit the Home launcher on Back
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            cycleHomeScene();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean openLiveTvAfterBoot() {
        if (!bootToLiveTv || liveTvPackage.isEmpty()) return false;
        int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        if (boot < 0) return false;
        android.content.SharedPreferences prefs = getSharedPreferences(BOOT_PREFS, MODE_PRIVATE);
        if (prefs.getInt(KEY_LAST_BOOT, -1) == boot) return false;
        if (!prefs.edit().putInt(KEY_LAST_BOOT, boot).commit()) return false;
        return launchLiveTvQuietly();
    }

    private boolean launchLiveTvQuietly() {
        if (liveTvPackage.isEmpty()) return false;
        Intent intent = appRepo.getLaunchIntent(liveTvPackage);
        if (intent == null) return false;
        try {
            startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (openLiveTvAfterBoot()) {
            return;
        }
        if (wakeToLiveTv) {
            wakeToLiveTv = false;
            if (launchLiveTvQuietly()) {
                return;
            }
        }
        // Self-heal if external storage wasn't mounted yet during early cold boot
        if (!assetStore.hasAnyCustomAssets()) {
            assetStore.rescan();
            if (assetStore.hasAnyCustomAssets()) {
                assetStore.preloadAllAsync(null);
                refreshApps();
                applyBackdropForCurrentTab();
            }
        }
        updateClockAndWifi();
        clockHandler.removeCallbacks(clockTicker);
        clockHandler.postDelayed(clockTicker, 15_000);
        backdropView.resumeVideo();
        audioEngine.onResume();
        if (categories.size() >= 5) {
            categories.get(4).count = appRepo.getRecentApps().size();
            categoryAdapter.notifyItemChanged(4);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        clockHandler.removeCallbacks(clockTicker);
        if (pendingHeroSwitch != null) heroHandler.removeCallbacks(pendingHeroSwitch);
        backdropView.stopVideo();
        audioEngine.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(packageReceiver);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(screenReceiver);
        } catch (Exception ignored) {
        }
        audioEngine.release();
    }
}
