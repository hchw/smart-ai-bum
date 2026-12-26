package io.dsh.smartalbum;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "知图相册" home: offline OCR / image-label search and anonymous face groups, backed by the
 * on-device index built by IndexService. No network permission is requested anywhere.
 */
public class MainActivity extends Activity {
    private static final int REQ_MEDIA = 6101;
    private static final int REQ_NOTIFICATIONS = 6102;
    private static final int COLOR_INK = 0xFF15251F;
    private static final int COLOR_MUTED = 0xFF65786F;
    private static final int COLOR_ACCENT = 0xFF146C5B;
    private static final int COLOR_ACCENT_DARK = 0xFF0D5447;
    private static final int COLOR_ACCENT_SOFT = 0xFFE3F2EC;
    private static final int COLOR_PAGE = 0xFFF4F7F4;
    private static final int COLOR_CARD = 0xFFFFFFFF;
    private static final String TAB_PHOTOS = "photos";
    private static final String TAB_PEOPLE = "people";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final List<String> quickChips = List.of("发票", "微信", "美食", "猫", "身份证", "汽车", "宝宝", "截图");

    private EditText searchInput;
    private ImageView clearButton;
    private TextView tabPhotos;
    private TextView tabPeople;
    private TextView tvResultInfo;
    private TextView tvIndexStatus;
    private ProgressBar indexProgress;
    private LinearLayout indexCard;
    private HorizontalScrollView chipsScroll;
    private RecyclerView recycler;
    private LinearLayout emptyView;
    private TextView emptyTitle;
    private TextView emptyBody;
    private TextView emptyAction;
    private PhotoAdapter photoAdapter;
    private SearchAdapter searchAdapter;
    private PeopleAdapter peopleAdapter;
    private LinearLayout permissionView;
    private TextView permissionButton;

    private String activeTab = TAB_PHOTOS;
    private String currentQuery = "";
    private boolean hasMediaPermission;
    private boolean notificationAsked;
    private boolean suppressWatcher;
    private boolean allPhotosLoaded;
    private int lastAllTotal = -1;
    private int lastSearchSignature = -1;
    private int lastPeopleSignature = -1;
    private long lastPeopleLoadAt;
    private int searchGeneration;
    private int peopleGeneration;
    private boolean pollInFlight;
    private int lastUiSignature = -1;
    private AlbumDb.IndexCounts lastCounts = new AlbumDb.IndexCounts();
    private String emptyActionMode = "none";
    private boolean firstResume = true;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            pollOnce();
            handler.postDelayed(this, 900);
        }
    };

    private final Runnable searchRunnable = new Runnable() {
        @Override
        public void run() {
            applySearchNow();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureWindow();
        buildUi();
        hasMediaPermission = hasMediaPermission();
        applyPermissionState();
        if (!hasMediaPermission) {
            requestMediaPermission();
        } else {
            requestNotificationIfNeeded();
            handleDebugIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (hasMediaPermission && BuildConfig.DEBUG) {
            handleDebugIntent(intent);
        }
    }

    /** Debug builds only: lets adb drive Chinese queries/tabs that `input text` cannot type. */
    private void handleDebugIntent(Intent intent) {
        if (!BuildConfig.DEBUG || intent == null) {
            return;
        }
        String tab = intent.getStringExtra("debug_tab");
        String query = intent.getStringExtra("debug_query");
        if ("people".equals(tab) && query == null) {
            selectTab(TAB_PEOPLE);
        }
        if (query != null) {
            handler.removeCallbacks(searchRunnable);
            activeTab = TAB_PHOTOS;
            updateTabStyles();
            suppressWatcher = true;
            searchInput.setText(query);
            searchInput.setSelection(searchInput.getText().length());
            suppressWatcher = false;
            clearButton.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
            applySearchNow();
        }
        if (intent.getBooleanExtra("debug_clear", false)) {
            clearSearch();
        }
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    // ---------------------------------------------------------------------------------------------
    // UI construction
    // ---------------------------------------------------------------------------------------------

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_PAGE);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setBackgroundColor(COLOR_PAGE);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(22), dp(12), dp(22), dp(2));
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView eyebrow = text("全本地 · 离线 AI 相册", 11.5f, COLOR_ACCENT, true);
        eyebrow.setLetterSpacing(0.10f);
        titles.addView(eyebrow);
        TextView title = text("知图相册", 30f, COLOR_INK, true);
        LinearLayout.LayoutParams titleParams = wrapParams();
        titleParams.topMargin = dp(3);
        titles.addView(title, titleParams);
        topRow.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView privacy = text("不上传 · 不联网", 11.5f, COLOR_ACCENT, true);
        privacy.setPadding(dp(11), dp(6), dp(11), dp(6));
        privacy.setBackground(rounded(COLOR_ACCENT_SOFT, 100));
        topRow.addView(privacy);
        header.addView(topRow);
        TextView subtitle = text("搜图里的文字、物品和相似人脸，照片只留在手机里。", 13.5f, COLOR_MUTED, false);
        LinearLayout.LayoutParams subtitleParams = wrapParams();
        subtitleParams.topMargin = dp(5);
        header.addView(subtitle, subtitleParams);
        main.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Search bar
        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(dp(15), dp(0), dp(6), dp(0));
        GradientDrawable searchBg = rounded(COLOR_CARD, 28);
        searchBg.setStroke(dp(1), 0xFFE1EAE4);
        searchBar.setBackground(searchBg);
        searchBar.setElevation(dp(2));

        ImageView searchIcon = new ImageView(this);
        searchIcon.setImageResource(R.drawable.ic_search);
        searchBar.addView(searchIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));

        searchInput = new EditText(this);
        searchInput.setBackground(null);
        searchInput.setHint("搜文字、物品，如：发票、美食、猫");
        searchInput.setHintTextColor(0xFF8B9C93);
        searchInput.setTextColor(COLOR_INK);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        searchInput.setPadding(dp(10), 0, dp(4), 0);
        searchInput.setIncludeFontPadding(false);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, dp(54), 1f);
        searchBar.addView(searchInput, inputParams);

        clearButton = new ImageView(this);
        clearButton.setImageResource(R.drawable.ic_close);
        clearButton.setPadding(dp(9), dp(9), dp(9), dp(9));
        clearButton.setContentDescription("清除搜索");
        clearButton.setVisibility(View.GONE);
        clearButton.setOnClickListener(v -> clearSearch());
        searchBar.addView(clearButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        searchParams.setMargins(dp(20), dp(12), dp(20), 0);
        main.addView(searchBar, searchParams);

        // Tabs
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(rounded(0xFFE5EDE8, 26));
        tabPhotos = makeTab("照片");
        tabPeople = makeTab("人物");
        tabs.addView(tabPhotos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabPeople, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabPhotos.setOnClickListener(v -> selectTab(TAB_PHOTOS));
        tabPeople.setOnClickListener(v -> selectTab(TAB_PEOPLE));
        LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsParams.setMargins(dp(20), dp(12), dp(20), 0);
        main.addView(tabs, tabsParams);

        tvResultInfo = text("", 12.5f, COLOR_MUTED, false);
        LinearLayout.LayoutParams infoParams = wrapParams();
        infoParams.setMargins(dp(23), dp(11), dp(23), dp(2));
        main.addView(tvResultInfo, infoParams);

        // Quick search suggestion chips
        chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(20), dp(5), dp(20), dp(3));
        for (String chip : quickChips) {
            TextView pill = text(chip, 13f, COLOR_ACCENT, true);
            pill.setPadding(dp(15), dp(8), dp(15), dp(8));
            pill.setBackground(rounded(0xFFE6F1EB, 100));
            LinearLayout.LayoutParams lp = wrapParams();
            lp.rightMargin = dp(8);
            pill.setOnClickListener(v -> {
                searchInput.setText(chip);
                searchInput.setSelection(searchInput.getText().length());
                handler.removeCallbacks(searchRunnable);
                applySearchNow();
            });
            chipRow.addView(pill, lp);
        }
        chipsScroll.addView(chipRow);
        main.addView(chipsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Index status card
        indexCard = new LinearLayout(this);
        indexCard.setOrientation(LinearLayout.VERTICAL);
        indexCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        indexCard.setBackground(rounded(0xFFE6F2EB, 20));
        tvIndexStatus = text("正在准备离线索引…", 12.5f, 0xFF244C3D, true);
        tvIndexStatus.setLineSpacing(dp(2), 1.06f);
        indexCard.addView(tvIndexStatus);
        indexProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        indexProgress.setIndeterminate(false);
        indexProgress.setMax(100);
        indexProgress.setProgress(0);
        indexProgress.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        indexProgress.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFCFE3D7));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
        progressParams.topMargin = dp(9);
        indexCard.addView(indexProgress, progressParams);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(dp(18), dp(10), dp(18), dp(3));
        main.addView(indexCard, cardParams);

        // Content: grid/list + empty state overlay
        FrameLayout contentFrame = new FrameLayout(this);
        recycler = new RecyclerView(this);
        recycler.setClipToPadding(false);
        recycler.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        contentFrame.addView(recycler, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyView = new LinearLayout(this);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyView.setPadding(dp(36), dp(30), dp(36), dp(30));
        emptyView.setVisibility(View.GONE);
        ImageView emptyIcon = new ImageView(this);
        emptyIcon.setImageResource(R.drawable.ic_search);
        emptyIcon.setImageAlpha(90);
        emptyView.addView(emptyIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        emptyTitle = text("", 17.5f, COLOR_INK, true);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams etParams = wrapParams();
        etParams.topMargin = dp(14);
        emptyView.addView(emptyTitle, etParams);
        emptyBody = text("", 13.5f, COLOR_MUTED, false);
        emptyBody.setGravity(Gravity.CENTER);
        emptyBody.setLineSpacing(dp(3), 1.06f);
        LinearLayout.LayoutParams ebParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ebParams.topMargin = dp(9);
        emptyView.addView(emptyBody, ebParams);
        emptyAction = text("", 14f, Color.WHITE, true);
        emptyAction.setGravity(Gravity.CENTER);
        emptyAction.setPadding(dp(22), dp(11), dp(22), dp(11));
        emptyAction.setBackground(rounded(COLOR_ACCENT, 100));
        emptyAction.setOnClickListener(v -> onEmptyAction());
        LinearLayout.LayoutParams eaParams = wrapParams();
        eaParams.topMargin = dp(18);
        emptyView.addView(emptyAction, eaParams);
        contentFrame.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        main.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(main, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Permission onboarding
        permissionView = new LinearLayout(this);
        permissionView.setOrientation(LinearLayout.VERTICAL);
        permissionView.setGravity(Gravity.CENTER_HORIZONTAL);
        permissionView.setPadding(dp(34), dp(40), dp(34), dp(40));
        permissionView.setBackgroundColor(COLOR_PAGE);
        permissionView.setVisibility(View.GONE);
        ImageView pIcon = new ImageView(this);
        pIcon.setImageResource(R.drawable.ic_launcher_foreground);
        permissionView.addView(pIcon, new LinearLayout.LayoutParams(dp(150), dp(150)));
        TextView pTitle = text("让知图相册读取你的照片", 23f, COLOR_INK, true);
        pTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ptParams = wrapParams();
        ptParams.topMargin = dp(16);
        permissionView.addView(pTitle, ptParams);
        TextView pBody = text("全部识别都在手机本地完成：不上传照片、不联网、不需要账号。\n需要“照片和视频”权限来读取你的相册并建立离线索引。", 14.5f, COLOR_MUTED, false);
        pBody.setGravity(Gravity.CENTER);
        pBody.setLineSpacing(dp(3), 1.08f);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbParams.topMargin = dp(12);
        permissionView.addView(pBody, pbParams);
        permissionButton = text("允许访问照片", 15f, Color.WHITE, true);
        permissionButton.setGravity(Gravity.CENTER);
        permissionButton.setPadding(dp(26), dp(13), dp(26), dp(13));
        permissionButton.setBackground(rounded(COLOR_ACCENT, 100));
        permissionButton.setOnClickListener(v -> handlePermissionButton());
        LinearLayout.LayoutParams pbtnParams = wrapParams();
        pbtnParams.topMargin = dp(24);
        permissionView.addView(permissionButton, pbtnParams);
        root.addView(permissionView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();

        // Adapters
        photoAdapter = new PhotoAdapter(this, (item, position) -> openViewer(item.id, photoAdapter.getItems()));
        searchAdapter = new SearchAdapter(this, (item, position) -> openViewer(item.id, searchAdapter.getItems()));
        peopleAdapter = new PeopleAdapter(this, (cluster, position) -> {
            Intent intent = new Intent(this, ReaderActivity.class);
            intent.putExtra(ReaderActivity.EXTRA_CLUSTER_ID, cluster.id);
            intent.putExtra(ReaderActivity.EXTRA_RANK, position + 1);
            startActivity(intent);
        });
        showPhotosTabLayout();
        updateTabStyles();

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressWatcher) {
                    return;
                }
                String raw = s.toString();
                clearButton.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);
                if (!raw.trim().isEmpty() && TAB_PEOPLE.equals(activeTab)) {
                    activeTab = TAB_PHOTOS;
                    updateTabStyles();
                    showPhotosTabLayout();
                }
                updateChipsVisibilityForPending(raw);
                handler.removeCallbacks(searchRunnable);
                handler.postDelayed(searchRunnable, 240);
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                handler.removeCallbacks(searchRunnable);
                applySearchNow();
                hideKeyboard();
                return true;
            }
            return false;
        });
    }

    private TextView makeTab(String value) {
        TextView tab = text(value, 14.5f, COLOR_MUTED, true);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(8), dp(9), dp(8), dp(9));
        tab.setClickable(true);
        tab.setFocusable(true);
        return tab;
    }

    private void showPhotosTabLayout() {
        if (recycler.getAdapter() == photoAdapter && recycler.getLayoutManager() instanceof GridLayoutManager) {
            return;
        }
        GridLayoutManager lm = new GridLayoutManager(this, 3);
        recycler.setLayoutManager(lm);
        recycler.setPadding(dp(11), dp(4), dp(11), dp(14));
        recycler.setAdapter(photoAdapter);
    }

    private void showSearchLayout() {
        if (recycler.getAdapter() == searchAdapter) {
            return;
        }
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setPadding(0, dp(4), 0, dp(16));
        recycler.setAdapter(searchAdapter);
    }

    private void updateTabStyles() {
        boolean photos = TAB_PHOTOS.equals(activeTab);
        tabPhotos.setTextColor(photos ? COLOR_ACCENT_DARK : COLOR_MUTED);
        tabPhotos.setBackground(photos ? rounded(COLOR_CARD, 22) : rounded(0x00FFFFFF, 22));
        tabPhotos.setElevation(photos ? dp(1) : 0);
        tabPeople.setTextColor(!photos ? COLOR_ACCENT_DARK : COLOR_MUTED);
        tabPeople.setBackground(!photos ? rounded(COLOR_CARD, 22) : rounded(0x00FFFFFF, 22));
        tabPeople.setElevation(!photos ? dp(1) : 0);
    }

    private void updateChipsVisibilityForPending(String raw) {
        boolean show = hasMediaPermission && TAB_PHOTOS.equals(activeTab) && raw.trim().isEmpty();
        chipsScroll.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------------------------------------
    // Navigation / search input
    // ---------------------------------------------------------------------------------------------

    private void selectTab(String tab) {
        if (tab.equals(activeTab)) {
            return;
        }
        activeTab = tab;
        handler.removeCallbacks(searchRunnable);
        // A tab switch must always redraw its data even when photo counts did not change since the
        // last poll. Without these resets the cached signature/allPhotosLoaded shortcut can return
        // early and leave the People tab (or its result info) showing a loading placeholder forever.
        lastUiSignature = -1;
        lastPeopleSignature = -1;
        if (TAB_PEOPLE.equals(tab)) {
            hideKeyboard();
            if (!currentQuery.isEmpty() || (searchInput.getText() != null && searchInput.getText().length() > 0)) {
                suppressWatcher = true;
                searchInput.setText("");
                suppressWatcher = false;
                clearButton.setVisibility(View.GONE);
                currentQuery = "";
            }
            chipsScroll.setVisibility(View.GONE);
            GridLayoutManager lm = new GridLayoutManager(this, 3);
            recycler.setLayoutManager(lm);
            recycler.setPadding(dp(8), dp(4), dp(8), dp(14));
            recycler.setAdapter(peopleAdapter);
        } else {
            showPhotosTabLayout();
            updateChipsVisibilityForPending(searchInput.getText() == null ? "" : searchInput.getText().toString());
        }
        updateTabStyles();
        hideEmpty();
        tvResultInfo.setText(TAB_PEOPLE.equals(tab) ? "正在读取人物分组…" : "正在读取照片…");
        handler.removeCallbacks(pollRunnable);
        pollOnce();
        handler.postDelayed(pollRunnable, 250);
    }

    private void applySearchNow() {
        String query = searchInput.getText() == null ? "" : searchInput.getText().toString().trim();
        currentQuery = query;
        if (!query.isEmpty() && TAB_PEOPLE.equals(activeTab)) {
            activeTab = TAB_PHOTOS;
            updateTabStyles();
            showPhotosTabLayout();
        }
        chipsScroll.setVisibility(hasMediaPermission && TAB_PHOTOS.equals(activeTab) && query.isEmpty()
                ? View.VISIBLE : View.GONE);
        if (TAB_PHOTOS.equals(activeTab)) {
            if (query.isEmpty()) {
                showPhotosTabLayout();
            } else {
                showSearchLayout();
            }
        }
        lastSearchSignature = -1;
        lastAllTotal = -1;
        lastPeopleSignature = -1;
        refreshContent(true, lastCounts);
    }

    private void clearSearch() {
        handler.removeCallbacks(searchRunnable);
        suppressWatcher = true;
        searchInput.setText("");
        suppressWatcher = false;
        clearButton.setVisibility(View.GONE);
        hideKeyboard();
        currentQuery = "";
        applySearchNow();
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Permissions / service lifecycle
    // ---------------------------------------------------------------------------------------------

    private boolean hasMediaPermission() {
        String permission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES}, REQ_MEDIA);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA);
        }
    }

    private void requestNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !notificationAsked
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAsked = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    private void handlePermissionButton() {
        if (!hasMediaPermission()) {
            boolean canAsk = shouldShowRequestPermissionRationale(permissionForMedia());
            if (!canAsk && permissionRequestedOnce) {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                } catch (RuntimeException e) {
                    requestMediaPermission();
                }
            } else {
                permissionRequestedOnce = true;
                requestMediaPermission();
            }
        } else if (TAB_PEOPLE.equals(activeTab)) {
            selectTab(TAB_PHOTOS);
        } else {
            clearSearch();
        }
    }

    private boolean permissionRequestedOnce;

    private String permissionForMedia() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void applyPermissionState() {
        hasMediaPermission = hasMediaPermission();
        permissionView.setVisibility(hasMediaPermission ? View.GONE : View.VISIBLE);
        if (!hasMediaPermission) {
            clearButton.setVisibility(View.GONE);
            hideEmpty();
        } else {
            updateChipsVisibilityForPending(searchInput.getText() == null ? "" : searchInput.getText().toString());
        }
    }

    private void startIndexServiceIfNeeded() {
        try {
            startForegroundService(new Intent(this, IndexService.class));
        } catch (RuntimeException e) {
            Toast.makeText(this, "后台索引暂时无法启动：" + e.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
        }
    }

    private void pollOnce() {
        if (!hasMediaPermission) {
            applyPermissionState();
            return;
        }
        if (pollInFlight) {
            return;
        }
        pollInFlight = true;
        dbExecutor.execute(() -> {
            AlbumDb.IndexCounts counts = AlbumDb.get(this).getCounts();
            runOnUiThread(() -> {
                pollInFlight = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                lastCounts = counts;
                updateIndexCard(counts);
                refreshContent(false, counts);
            });
        });
    }

    private void updateIndexCard(AlbumDb.IndexCounts c) {
        int processed = c.done + c.failed;
        boolean working = IndexStatus.running || (c.total > 0 && processed < c.total);
        tvIndexStatus.setTextColor(0xFF244C3D);
        if (c.total == 0) {
            tvIndexStatus.setText(IndexStatus.running ? "正在扫描手机相册…" : "正在读取相册…");
            indexProgress.setIndeterminate(true);
            indexProgress.setVisibility(View.VISIBLE);
            return;
        }
        if (working) {
            String stage = IndexStatus.stage == null || IndexStatus.stage.isEmpty() ? "正在离线分析…" : IndexStatus.stage;
            tvIndexStatus.setText(stage + "\n已处理 " + processed + " / " + c.total + " 张 · 全部在本机离线完成");
            indexProgress.setVisibility(View.VISIBLE);
            indexProgress.setIndeterminate(false);
            indexProgress.setMax(c.total);
            indexProgress.setProgress(Math.min(processed, c.total));
        } else {
            String summary = "离线索引已就绪 · 共 " + c.total + " 张照片";
            if (c.failed > 0) {
                summary += "（" + c.failed + " 张未能读取）";
            }
            summary += "\n文字 " + c.withOcr + " 张 · 画面标签 " + c.withLabels + " 张 · 人脸 "
                    + c.faces + " 个 · 人物 " + c.peopleClusters + " 组";
            tvIndexStatus.setText(summary);
            indexProgress.setVisibility(View.GONE);
        }
        tabPeople.setText(c.peopleClusters > 0 ? "人物 · " + c.peopleClusters : "人物");
    }

    private void refreshContent(boolean force, AlbumDb.IndexCounts counts) {
        if (!hasMediaPermission) {
            return;
        }
        int signature = counts.done * 1000003 + counts.failed * 9176 + counts.total * 97
                + (IndexStatus.running ? 1 : 0);
        if (!force && signature == lastUiSignature && allPhotosLoaded) {
            return;
        }
        lastUiSignature = signature;
        if (TAB_PHOTOS.equals(activeTab)) {
            if (currentQuery.isEmpty()) {
                if ((!allPhotosLoaded || lastAllTotal != counts.total || force) && counts.total > 0) {
                    loadAllPhotos();
                } else if (counts.total == 0) {
                    tvResultInfo.setText("正在读取相册…");
                    if (!IndexStatus.running && !IndexStatus.completed) {
                        showEmpty("正在准备相册", "正在扫描本机照片，稍等片刻…", "", "none");
                    }
                } else if (allPhotosLoaded && lastAllTotal == counts.total) {
                    // Keep the header in sync as the background worker starts/stops even when the
                    // number of photos did not change during an incremental scan/recluster.
                    String info = "共 " + counts.total + " 张照片 · 按时间从新到旧";
                    if (IndexStatus.running) {
                        info += " · 后台正在建立离线索引";
                    }
                    tvResultInfo.setText(info);
                }
            } else {
                if (force || lastSearchSignature != signature) {
                    runSearch(currentQuery, signature);
                }
            }
        } else if (TAB_PEOPLE.equals(activeTab)) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (force || (lastPeopleSignature != signature && now - lastPeopleLoadAt > 1200)) {
                loadPeople(signature);
            }
        }
    }

    private void loadAllPhotos() {
        long started = System.currentTimeMillis();
        dbExecutor.execute(() -> {
            List<PhotoItem> all = AlbumDb.get(this).getAllPhotos();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                allPhotosLoaded = true;
                lastAllTotal = all.size();
                if (TAB_PHOTOS.equals(activeTab) && currentQuery.isEmpty()) {
                    photoAdapter.submit(all);
                    String info = "共 " + all.size() + " 张照片 · 按时间从新到旧";
                    if (IndexStatus.running) {
                        info += " · 后台正在建立离线索引";
                    }
                    tvResultInfo.setText(info);
                    if (all.isEmpty()) {
                        if (IndexStatus.running) {
                            showEmpty("正在扫描相册", "正在读取本机照片并建立离线索引，请稍候…", "", "none");
                        } else {
                            showEmpty("相册里还没有照片", "拍照或保存图片后回到这里，知图相册会自动发现新照片。", "", "none");
                        }
                    } else {
                        hideEmpty();
                    }
                    recycler.scrollToPosition(0);
                }
            });
        });
    }

    private void runSearch(String query, int signature) {
        int generation = ++searchGeneration;
        final List<String> tokens = SearchAdapter.normalizeTokens(query);
        searchExecutor.execute(() -> {
            List<PhotoItem> result = AlbumDb.get(this).searchPhotos(tokens);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != searchGeneration) {
                    return;
                }
                if (!TAB_PHOTOS.equals(activeTab) || !query.equals(currentQuery)) {
                    return;
                }
                lastSearchSignature = signature;
                searchAdapter.submit(result, query);
                recycler.scrollToPosition(0);
                String info = result.isEmpty() ? "没有匹配“" + query + "”的照片" : "找到 " + result.size() + " 张相关照片";
                if (IndexStatus.running) {
                    info += " · 索引进行中，结果会继续增加";
                }
                tvResultInfo.setText(info);
                if (result.isEmpty()) {
                    String body = IndexStatus.running
                            ? "离线索引仍在后台进行，已处理 " + lastCounts.done + " / " + lastCounts.total
                            + " 张。完成后可再搜一次，或换个更短的关键词。"
                            : "换个更短的关键词试试，例如“发票”“美食”“猫”；也可以切到“人物”按相似人脸找图。";
                    showEmpty("还没有找到相关照片", body, "清除搜索", "clear");
                } else {
                    hideEmpty();
                }
            });
        });
    }

    private void loadPeople(int signature) {
        int generation = ++peopleGeneration;
        lastPeopleSignature = signature;
        lastPeopleLoadAt = android.os.SystemClock.elapsedRealtime();
        dbExecutor.execute(() -> {
            AlbumDb db = AlbumDb.get(this);
            final List<PersonCluster> clusters = db.getPersonClusters(2);
            final AlbumDb.IndexCounts counts = db.getCounts();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != peopleGeneration) {
                    return;
                }
                if (!TAB_PEOPLE.equals(activeTab)) {
                    return;
                }
                peopleAdapter.submit(clusters);
                String info = "发现 " + clusters.size() + " 位多次出现的人物 · 同一张脸自动聚合";
                if (IndexStatus.running) {
                    info += " · 仍在分析";
                }
                tvResultInfo.setText(info);
                if (clusters.isEmpty()) {
                    if (IndexStatus.running) {
                        showEmpty("正在分析人脸…",
                                "已在本机提取 " + counts.faces + " 个人脸特征。需要同一张脸出现在 2 张以上照片才会形成人物分组，请稍候。",
                                "", "none");
                    } else {
                        showEmpty("还没有可聚合的人物",
                                "当同一张人脸出现在两张或更多照片中时，会自动聚合到这里。所有人脸分组只在本机计算，不会猜测真实姓名。",
                                "查看全部照片", "photos");
                    }
                } else {
                    hideEmpty();
                }
            });
        });
    }

    private void showEmpty(String title, String body, String action, String mode) {
        emptyTitle.setText(title);
        emptyBody.setText(body);
        emptyActionMode = mode;
        if (action == null || action.isEmpty()) {
            emptyAction.setVisibility(View.GONE);
        } else {
            emptyAction.setVisibility(View.VISIBLE);
            emptyAction.setText(action);
        }
        emptyView.setVisibility(View.VISIBLE);
    }

    private void hideEmpty() {
        emptyView.setVisibility(View.GONE);
    }

    private void onEmptyAction() {
        if ("clear".equals(emptyActionMode)) {
            clearSearch();
        } else if ("photos".equals(emptyActionMode)) {
            selectTab(TAB_PHOTOS);
        } else if ("permission".equals(emptyActionMode)) {
            handlePermissionButton();
        }
    }

    private void openViewer(long id, List<PhotoItem> scope) {
        Intent intent = new Intent(this, ViewerActivity.class);
        intent.putExtra(ViewerActivity.EXTRA_PHOTO_ID, id);
        if (scope != null && !scope.isEmpty()) {
            long[] ids = new long[scope.size()];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = scope.get(i).id;
            }
            intent.putExtra(ViewerActivity.EXTRA_PHOTO_IDS, ids);
        }
        startActivity(intent);
    }

    // ---------------------------------------------------------------------------------------------
    // Activity lifecycle / permission result
    // ---------------------------------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        hasMediaPermission = hasMediaPermission();
        applyPermissionState();
        if (hasMediaPermission) {
            startIndexServiceIfNeeded();
            handler.removeCallbacks(pollRunnable);
            pollOnce();
            handler.postDelayed(pollRunnable, 900);
        }
        firstResume = false;
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(pollRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        dbExecutor.shutdownNow();
        searchExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MEDIA) {
            hasMediaPermission = hasMediaPermission();
            applyPermissionState();
            if (hasMediaPermission) {
                requestNotificationIfNeeded();
                startIndexServiceIfNeeded();
                handler.removeCallbacks(pollRunnable);
                pollOnce();
                handler.postDelayed(pollRunnable, 900);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Small view helpers
    // ---------------------------------------------------------------------------------------------

    private TextView text(String value, float sizeSp, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
