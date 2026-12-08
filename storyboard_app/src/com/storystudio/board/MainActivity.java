package com.storystudio.board;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import java.net.HttpURLConnection;
import java.net.URL;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String STUDIO_ROOT = "/sdcard/Download/StoryStudio";

    private static final int COL_BG = Color.parseColor("#0D0F12");
    private static final int COL_SURFACE = Color.parseColor("#161920");
    private static final int COL_ELEVATED = Color.parseColor("#1F242E");
    private static final int COL_BORDER = Color.parseColor("#2B3140");
    private static final int COL_TEXT = Color.parseColor("#F2F4F8");
    private static final int COL_MUTED = Color.parseColor("#949BA8");
    private static final int COL_ACCENT = Color.parseColor("#E0A44B");
    private static final int COL_OK = Color.parseColor("#5BB97E");
    private static final int COL_WARN = Color.parseColor("#D96464");

    private final ImageCache imageCache = new ImageCache();
    private final ExecutorService bgExec = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private List<BoardModels.ProjectInfo> projects = new ArrayList<>();
    private BoardModels.ProjectInfo currentProject;
    private BoardModels.Board currentBoard;
    private long lastBoardMtime = 0L;
    private final Deque<String> undoStack = new ArrayDeque<>();
    private final Deque<String> redoStack = new ArrayDeque<>();

    // Simplified 4-Tab Studio: 0=Story, 1=Watch, 2=Vault, 3=Board
    private int activeTab = 0;
    private boolean filmstripMode = false;

    private TextView workspaceBreadcrumb;
    private Button btnViewMode;
    private TextView syncBadge;
    private LinearLayout permissionBanner;

    private FrameLayout contentHost;
    private ScrollView storyTabView;
    private EditText storyTitleInput, storyBodyInput;
    private LinearLayout storyAssetChipsRow;
    private TextView storyStatusLabel;
    private LinearLayout causalFlowContainer;
    private Button mcpPowerBtn;
    private final Set<String> linkedAssetIds = new HashSet<>();

    private LinearLayout watchTabView;
    private VideoView watchVideoView;
    private TextView watchNowPlaying;
    private LinearLayout watchVideoList;

    private LinearLayout vaultTabView;
    private LinearLayout vaultCardsList;
    private TextView vaultCountLabel;
    private String vaultCategory = "All";
    private String vaultQuery = "";
    private final List<JSONObject> universalAssets = new ArrayList<>();
    private List<BoardModels.AssetItem> scannedPhotos = new ArrayList<>();

    private FrameLayout boardTabView;
    private BoardCanvasView canvasView;
    private LinearLayout canvasControls, leftToolbar;
    private ScrollView filmstripScroll;
    private LinearLayout filmstripList;
    private Button toolSelect, toolDraw, toolErase, toolSticky, toolConnect;

    private Button tabStory, tabWatch, tabVault, tabBoard;

    private final Runnable liveSyncPoller = new Runnable() {
        @Override
        public void run() {
            checkExternalUpdates();
            uiHandler.postDelayed(this, 1800);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        refreshStoragePermissionState();
        loadUniversalVaultIndex();
        loadWorkspacesAndOpenFirst();
        pingMcpBridgeAsync();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enableImmersiveMode();
    }

    private void enableImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        enableImmersiveMode();
        refreshStoragePermissionState();
        if (currentBoard == null) loadWorkspacesAndOpenFirst();
        else checkExternalUpdates();
        if (activeTab == 1) refreshWatchList();
        uiHandler.removeCallbacks(liveSyncPoller);
        uiHandler.postDelayed(liveSyncPoller, 1500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(liveSyncPoller);
        if (watchVideoView != null && watchVideoView.isPlaying()) watchVideoView.pause();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable boxBg(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(1)), stroke);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private Button studioBtn(String label, boolean accent) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTextColor(accent ? COL_BG : COL_TEXT);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, accent ? Typeface.BOLD : Typeface.NORMAL));
        b.setBackground(boxBg(accent ? COL_ACCENT : COL_ELEVATED, accent ? COL_ACCENT : COL_BORDER, 6));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setMinHeight(dp(34));
        b.setMinimumHeight(dp(34));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private void addRightMargin(LinearLayout parent, View child, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(rightDp);
        parent.addView(child, lp);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COL_BG);

        // Clean Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(COL_SURFACE);
        topBar.setPadding(dp(14), dp(10), dp(14), dp(10));

        workspaceBreadcrumb = new TextView(this);
        workspaceBreadcrumb.setText("StoryBoard Studio");
        workspaceBreadcrumb.setTextColor(COL_TEXT);
        workspaceBreadcrumb.setTextSize(15f);
        workspaceBreadcrumb.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        workspaceBreadcrumb.setBackground(boxBg(COL_BG, COL_BORDER, 6));
        workspaceBreadcrumb.setPadding(dp(12), dp(7), dp(12), dp(7));
        workspaceBreadcrumb.setSingleLine(true);
        workspaceBreadcrumb.setOnClickListener(v -> showWorkspaceSwitcherDialog());
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bcLp.rightMargin = dp(8);
        topBar.addView(workspaceBreadcrumb, bcLp);

        btnViewMode = studioBtn("Filmstrip", false);
        btnViewMode.setOnClickListener(v -> toggleStoryboardMode());
        addRightMargin(topBar, btnViewMode, 6);

        mcpPowerBtn = studioBtn("MCP: Checking", false);
        mcpPowerBtn.setTextSize(11.5f);
        mcpPowerBtn.setOnClickListener(v -> showMcpPowerDialog());
        addRightMargin(topBar, mcpPowerBtn, 6);

        syncBadge = new TextView(this);
        syncBadge.setText("v3.1");
        syncBadge.setTextColor(COL_OK);
        syncBadge.setTextSize(11.5f);
        syncBadge.setTypeface(Typeface.MONOSPACE);
        syncBadge.setPadding(dp(8), dp(5), dp(8), dp(5));
        syncBadge.setBackground(boxBg(COL_BG, COL_BORDER, 6));
        topBar.addView(syncBadge);

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View div1 = new View(this);
        div1.setBackgroundColor(COL_BORDER);
        root.addView(div1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        permissionBanner = new LinearLayout(this);
        permissionBanner.setOrientation(LinearLayout.HORIZONTAL);
        permissionBanner.setGravity(Gravity.CENTER_VERTICAL);
        permissionBanner.setBackgroundColor(Color.parseColor("#2A1B1B"));
        permissionBanner.setPadding(dp(14), dp(8), dp(14), dp(8));
        permissionBanner.setVisibility(View.GONE);
        TextView permTxt = new TextView(this);
        permTxt.setText("Grant All Files Access so StoryBoard reads videos, stories & assets.");
        permTxt.setTextColor(COL_TEXT);
        permTxt.setTextSize(12.5f);
        permissionBanner.addView(permTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button permBtn = studioBtn("Grant", true);
        permBtn.setOnClickListener(v -> openAllFilesPermission());
        permissionBanner.addView(permBtn);
        root.addView(permissionBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentHost = new FrameLayout(this);
        root.addView(contentHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildStoryTab();
        buildWatchTab();
        buildVaultTab();
        buildBoardTab();

        contentHost.addView(storyTabView);
        contentHost.addView(watchTabView);
        contentHost.addView(vaultTabView);
        contentHost.addView(boardTabView);

        View div2 = new View(this);
        div2.setBackgroundColor(COL_BORDER);
        root.addView(div2, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // Simplified 4-Tab Bottom Navigation
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(COL_SURFACE);
        bottomBar.setPadding(dp(8), dp(6), dp(8), dp(6));

        tabStory = makeTabBtn("Story", 0);
        tabWatch = makeTabBtn("Watch", 1);
        tabVault = makeTabBtn("Vault", 2);
        tabBoard = makeTabBtn("Board", 3);

        bottomBar.addView(tabStory, new LinearLayout.LayoutParams(0, dp(42), 1f));
        bottomBar.addView(tabWatch, new LinearLayout.LayoutParams(0, dp(42), 1f));
        bottomBar.addView(tabVault, new LinearLayout.LayoutParams(0, dp(42), 1f));
        bottomBar.addView(tabBoard, new LinearLayout.LayoutParams(0, dp(42), 1f));

        root.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets sb = insets.getInsets(WindowInsets.Type.displayCutout());
                v.setPadding(sb.left, sb.top, sb.right, sb.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
        selectTab(0);
    }

    private Button makeTabBtn(String label, int idx) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setOnClickListener(v -> selectTab(idx));
        return b;
    }

    private void selectTab(int idx) {
        activeTab = idx;
        storyTabView.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        watchTabView.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        vaultTabView.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        boardTabView.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);
        btnViewMode.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);

        styleTab(tabStory, idx == 0);
        styleTab(tabWatch, idx == 1);
        styleTab(tabVault, idx == 2);
        styleTab(tabBoard, idx == 3);

        if (idx == 0) loadStoryDraft();
        if (idx == 1) refreshWatchList();
        else if (watchVideoView != null && watchVideoView.isPlaying()) watchVideoView.pause();
        if (idx == 2) renderVaultCards();
        if (idx == 3 && filmstripMode) renderFilmstrip();
    }

    private void styleTab(Button b, boolean active) {
        b.setTextColor(active ? COL_ACCENT : COL_MUTED);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, active ? Typeface.BOLD : Typeface.NORMAL));
        b.setBackground(active ? boxBg(COL_BG, COL_BORDER, 6) : null);
    }

    // ==================== TAB 1: SIMPLIFIED STORY WRITER + HUMAN ACTING CHIPS + ASSET CONNECTORS ====================

    private void buildStoryTab() {
        storyTabView = new ScrollView(this);
        storyTabView.setBackgroundColor(COL_BG);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(14), dp(16), dp(28));

        TextView hdr = new TextView(this);
        hdr.setText("Director Story Writer");
        hdr.setTextColor(COL_TEXT);
        hdr.setTextSize(18f);
        hdr.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        wrap.addView(hdr);

        TextView sub = new TextView(this);
        sub.setText("Tap human acting chips to drop them right into your script, connect characters/creatures/locations below, and save so AIs can polish it.");
        sub.setTextColor(COL_MUTED);
        sub.setTextSize(12.5f);
        sub.setPadding(0, dp(4), 0, dp(12));
        wrap.addView(sub);

        storyTitleInput = new EditText(this);
        storyTitleInput.setHint("Episode / Scene Title");
        storyTitleInput.setTextColor(COL_TEXT);
        storyTitleInput.setHintTextColor(COL_MUTED);
        storyTitleInput.setTextSize(15f);
        storyTitleInput.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        storyTitleInput.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
        storyTitleInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(10);
        wrap.addView(storyTitleInput, tLp);

        // Tap-to-Drop Human Acting Chips!
        TextView chipLbl = new TextView(this);
        chipLbl.setText("Human Acting & Emotion Chips (tap to drop at cursor)");
        chipLbl.setTextColor(COL_ACCENT);
        chipLbl.setTextSize(12.5f);
        chipLbl.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        chipLbl.setPadding(0, 0, 0, dp(6));
        wrap.addView(chipLbl);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] chips = {
                "[gasp]", "[sigh]", "[cough]", "[stutter: I-I...]", "[whisper]",
                "[nervous laugh]", "[heavy breathing]", "[swallows hard]",
                "[eating chips]", "[freeze 2s]", "[footsteps stop]"
        };
        for (String tag : chips) {
            Button cb = studioBtn(tag, false);
            cb.setTextSize(12f);
            cb.setOnClickListener(v -> insertActingChip(tag));
            addRightMargin(chipRow, cb, 6);
        }
        chipScroll.addView(chipRow);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.bottomMargin = dp(10);
        wrap.addView(chipScroll, csLp);

        // Story Editor
        storyBodyInput = new EditText(this);
        storyBodyInput.setHint("Write your story here... drop acting chips anywhere so AIs know your exact human timing and emotion.");
        storyBodyInput.setTextColor(COL_TEXT);
        storyBodyInput.setHintTextColor(COL_MUTED);
        storyBodyInput.setTextSize(14f);
        storyBodyInput.setGravity(Gravity.TOP | Gravity.START);
        storyBodyInput.setMinLines(8);
        storyBodyInput.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
        storyBodyInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.bottomMargin = dp(12);
        wrap.addView(storyBodyInput, bLp);

        // Asset Connectors (Humans, Creatures, Environments, FX, Props)
        TextView connLbl = new TextView(this);
        connLbl.setText("Connected Story Assets (tap to link/unlink from this story)");
        connLbl.setTextColor(COL_ACCENT);
        connLbl.setTextSize(12.5f);
        connLbl.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        connLbl.setPadding(0, 0, 0, dp(6));
        wrap.addView(connLbl);

        HorizontalScrollView assetScroll = new HorizontalScrollView(this);
        assetScroll.setHorizontalScrollBarEnabled(false);
        storyAssetChipsRow = new LinearLayout(this);
        storyAssetChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        assetScroll.addView(storyAssetChipsRow);
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        asLp.bottomMargin = dp(14);
        wrap.addView(assetScroll, asLp);

        // Save / AI Polish Action Row
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = studioBtn("Save Draft", false);
        saveBtn.setOnClickListener(v -> saveStoryDraft(false));
        addRightMargin(btnRow, saveBtn, 8);

        Button polishBtn = studioBtn("Save & Flag for AI Polish", true);
        polishBtn.setOnClickListener(v -> saveStoryDraft(true));
        btnRow.addView(polishBtn);
        wrap.addView(btnRow);

        storyStatusLabel = new TextView(this);
        storyStatusLabel.setTextColor(COL_OK);
        storyStatusLabel.setTextSize(12f);
        storyStatusLabel.setPadding(0, dp(8), 0, 0);
        wrap.addView(storyStatusLabel);

        // CAUSAL LOGIC FLOWCHART ("Why Everything Happens")
        LinearLayout flowHdrRow = new LinearLayout(this);
        flowHdrRow.setOrientation(LinearLayout.HORIZONTAL);
        flowHdrRow.setGravity(Gravity.CENTER_VERTICAL);
        flowHdrRow.setPadding(0, dp(18), 0, dp(8));
        TextView flowHdr = new TextView(this);
        flowHdr.setText("Causal Story Flowchart (Why Everything Happens)");
        flowHdr.setTextColor(COL_ACCENT);
        flowHdr.setTextSize(14.5f);
        flowHdr.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        flowHdrRow.addView(flowHdr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button addCauseBtn = studioBtn("+ Add Cause -> Effect", true);
        addCauseBtn.setTextSize(11.5f);
        addCauseBtn.setOnClickListener(v -> showAddCausalNodeDialog());
        flowHdrRow.addView(addCauseBtn);
        wrap.addView(flowHdrRow);

        causalFlowContainer = new LinearLayout(this);
        causalFlowContainer.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(causalFlowContainer);

        storyTabView.addView(wrap);
    }

    private void insertActingChip(String tag) {
        int start = Math.max(storyBodyInput.getSelectionStart(), 0);
        int end = Math.max(storyBodyInput.getSelectionEnd(), 0);
        String ins = " " + tag + " ";
        storyBodyInput.getText().replace(Math.min(start, end), Math.max(start, end), ins, 0, ins.length());
        storyBodyInput.requestFocus();
    }

    private void renderStoryAssetConnectors() {
        if (storyAssetChipsRow == null) return;
        storyAssetChipsRow.removeAllViews();
        for (JSONObject a : universalAssets) {
            final String id = a.optString("id", "");
            final String name = a.optString("name", id);
            final String cat = a.optString("category", "Asset");
            boolean linked = linkedAssetIds.contains(id);
            Button btn = studioBtn((linked ? "✓ " : "+ ") + name + " (" + cat + ")", linked);
            btn.setTextSize(12f);
            btn.setOnClickListener(v -> {
                if (linkedAssetIds.contains(id)) linkedAssetIds.remove(id);
                else linkedAssetIds.add(id);
                renderStoryAssetConnectors();
        renderCausalFlowchart();
            });
            addRightMargin(storyAssetChipsRow, btn, 6);
        }
    }

    private File getStoryDraftFile() {
        String pid = currentProject != null ? currentProject.id : "komashift_horror";
        String eid = currentBoard != null ? currentBoard.id : "short01_camera_four";
        File dir = new File(STUDIO_ROOT + "/workspaces/" + pid + "/episodes/" + eid);
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "director_story_draft.json");
    }

    private void loadStoryDraft() {
        renderStoryAssetConnectors();
        File f = getStoryDraftFile();
        if (!f.exists()) {
            if (currentBoard != null && storyTitleInput.getText().toString().trim().isEmpty()) {
                storyTitleInput.setText(currentBoard.title);
            }
            return;
        }
        try {
            String raw = readTextFile(f);
            JSONObject obj = new JSONObject(raw);
            storyTitleInput.setText(obj.optString("title", currentBoard != null ? currentBoard.title : ""));
            storyBodyInput.setText(obj.optString("story_text", ""));
            linkedAssetIds.clear();
            JSONArray arr = obj.optJSONArray("connected_assets");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) linkedAssetIds.add(arr.optString(i));
            }
            renderStoryAssetConnectors();
            storyStatusLabel.setText("Loaded shared draft: " + f.getName());
        } catch (Exception ignored) {}
    }

    private void saveStoryDraft(boolean flagForAi) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("title", storyTitleInput.getText().toString().trim());
            obj.put("story_text", storyBodyInput.getText().toString());
            obj.put("needs_ai_polish", flagForAi);
            obj.put("updated_at", BoardStore.nowIso());
            JSONArray arr = new JSONArray();
            for (String id : linkedAssetIds) arr.put(id);
            obj.put("connected_assets", arr);
            File f = getStoryDraftFile();
            writeTextFile(f, obj.toString(2));
            if (flagForAi && currentProject != null) {
                BoardStore.postMeetingMessage(currentProject.id, "director", "decision",
                        "Director updated Story Draft (" + obj.optString("title") + ") and flagged it for AI Polish!");
            }
            storyStatusLabel.setText(flagForAi
                    ? "Saved & Flagged for AI Polish! Every AI will read this draft."
                    : "Saved draft to " + f.getName());
            toast(flagForAi ? "Flagged for AI Polish!" : "Story draft saved");
        } catch (Exception e) {
            toast("Save failed: " + e.getMessage());
        }
    }

    // ==================== TAB 2: BUILT-IN WATCH PLAYER (00_WATCH/) ====================

    private void buildWatchTab() {
        watchTabView = new LinearLayout(this);
        watchTabView.setOrientation(LinearLayout.VERTICAL);
        watchTabView.setBackgroundColor(COL_BG);
        watchTabView.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout hdrRow = new LinearLayout(this);
        hdrRow.setOrientation(LinearLayout.HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);
        watchNowPlaying = new TextView(this);
        watchNowPlaying.setText("Watch Latest Renders (00_WATCH/)");
        watchNowPlaying.setTextColor(COL_TEXT);
        watchNowPlaying.setTextSize(15.5f);
        watchNowPlaying.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        hdrRow.addView(watchNowPlaying, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refBtn = studioBtn("Refresh", false);
        refBtn.setOnClickListener(v -> refreshWatchList());
        hdrRow.addView(refBtn);
        watchTabView.addView(hdrRow);

        FrameLayout playerFrame = new FrameLayout(this);
        playerFrame.setBackgroundColor(Color.BLACK);
        watchVideoView = new VideoView(this);
        MediaController mc = new MediaController(this);
        mc.setAnchorView(watchVideoView);
        watchVideoView.setMediaController(mc);
        FrameLayout.LayoutParams vLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        vLp.gravity = Gravity.CENTER;
        playerFrame.addView(watchVideoView, vLp);
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340));
        pfLp.topMargin = dp(10);
        pfLp.bottomMargin = dp(10);
        watchTabView.addView(playerFrame, pfLp);

        ScrollView sv = new ScrollView(this);
        watchVideoList = new LinearLayout(this);
        watchVideoList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(watchVideoList);
        watchTabView.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void refreshWatchList() {
        if (watchVideoList == null) return;
        watchVideoList.removeAllViews();
        File watchDir = new File(STUDIO_ROOT + "/00_WATCH");
        File[] files = watchDir.exists() ? watchDir.listFiles((d, name) -> name.toLowerCase(Locale.US).endsWith(".mp4")) : null;
        if (files == null || files.length == 0) {
            TextView empty = new TextView(this);
            empty.setText("No finished MP4s found in 00_WATCH/ yet.");
            empty.setTextColor(COL_MUTED);
            watchVideoList.addView(empty);
            return;
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : files) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView tv = new TextView(this);
            tv.setText(f.getName());
            tv.setTextColor(COL_TEXT);
            tv.setTextSize(14f);
            tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            col.addView(tv);

            TextView meta = new TextView(this);
            double mb = f.length() / (1024.0 * 1024.0);
            meta.setText(String.format(Locale.US, "%.1f MB   |   00_WATCH/", mb));
            meta.setTextColor(COL_MUTED);
            meta.setTextSize(12f);
            col.addView(meta);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button playBtn = studioBtn("Play", true);
            playBtn.setOnClickListener(v -> {
                watchNowPlaying.setText("Playing: " + f.getName());
                watchVideoView.setVideoURI(Uri.fromFile(f));
                watchVideoView.start();
            });
            row.addView(playBtn);

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            watchVideoList.addView(row, rlp);
        }
    }

    // ==================== TAB 3: UNIVERSAL ASSET VAULT ("POKEDEX" ACROSS ALL SERIES) ====================

    private void buildVaultTab() {
        vaultTabView = new LinearLayout(this);
        vaultTabView.setOrientation(LinearLayout.VERTICAL);
        vaultTabView.setBackgroundColor(COL_BG);
        vaultTabView.setPadding(dp(14), dp(12), dp(14), dp(8));

        EditText searchBox = new EditText(this);
        searchBox.setHint("Search all characters, creatures, wind/water FX, environments...");
        searchBox.setHintTextColor(COL_MUTED);
        searchBox.setTextColor(COL_TEXT);
        searchBox.setTextSize(13.5f);
        searchBox.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
        searchBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchBox.setSingleLine(true);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                vaultQuery = s.toString().trim().toLowerCase(Locale.US);
                renderVaultCards();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        vaultTabView.addView(searchBox);

        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setPadding(0, dp(8), 0, dp(8));
        String[] cats = {"All", "Humans", "Creatures", "Environments", "FX & Loops", "Props"};
        for (String c : cats) {
            Button cb = studioBtn(c, false);
            cb.setOnClickListener(v -> {
                vaultCategory = c;
                renderVaultCards();
            });
            addRightMargin(catRow, cb, 6);
        }
        catScroll.addView(catRow);
        vaultTabView.addView(catScroll);

        vaultCountLabel = new TextView(this);
        vaultCountLabel.setTextColor(COL_MUTED);
        vaultCountLabel.setTextSize(12f);
        vaultCountLabel.setPadding(0, 0, 0, dp(6));
        vaultTabView.addView(vaultCountLabel);

        ScrollView sv = new ScrollView(this);
        vaultCardsList = new LinearLayout(this);
        vaultCardsList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(vaultCardsList);
        vaultTabView.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void loadUniversalVaultIndex() {
        universalAssets.clear();
        File idx = new File(STUDIO_ROOT + "/workspaces/asset_vault_index.json");
        if (!idx.exists()) return;
        try {
            JSONObject root = new JSONObject(readTextFile(idx));
            JSONArray arr = root.optJSONArray("assets");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) universalAssets.add(arr.getJSONObject(i));
            }
        } catch (Exception ignored) {}
    }

    private void renderVaultCards() {
        if (vaultCardsList == null) return;
        loadUniversalVaultIndex();
        vaultCardsList.removeAllViews();
        int shown = 0;
        for (JSONObject a : universalAssets) {
            String name = a.optString("name", "Asset");
            String cat = a.optString("category", "All");
            String series = a.optString("series", "Universal");
            String desc = a.optString("description", "");
            String eps = a.optString("used_in", "");
            if (!"All".equalsIgnoreCase(vaultCategory) && !vaultCategory.equalsIgnoreCase(cat)) continue;
            if (!vaultQuery.isEmpty() && !(name + " " + cat + " " + series + " " + desc + " " + eps).toLowerCase(Locale.US).contains(vaultQuery)) continue;
            shown++;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
            card.setPadding(dp(12), dp(10), dp(12), dp(12));

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(this);
            title.setText(name);
            title.setTextColor(COL_TEXT);
            title.setTextSize(15f);
            title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = new TextView(this);
            badge.setText(cat + "  |  " + series);
            badge.setTextColor(COL_ACCENT);
            badge.setTextSize(11.5f);
            badge.setTypeface(Typeface.MONOSPACE);
            top.addView(badge);
            card.addView(top);

            TextView epTv = new TextView(this);
            epTv.setText("Used in: " + (eps.isEmpty() ? "Ready for all episodes" : eps));
            epTv.setTextColor(COL_OK);
            epTv.setTextSize(12f);
            epTv.setPadding(0, dp(4), 0, dp(4));
            card.addView(epTv);

            if (!desc.isEmpty()) {
                TextView dTv = new TextView(this);
                dTv.setText(desc);
                dTv.setTextColor(COL_MUTED);
                dTv.setTextSize(12.5f);
                dTv.setPadding(0, 0, 0, dp(8));
                card.addView(dTv);
            }

            LinearLayout actRow = new LinearLayout(this);
            actRow.setOrientation(LinearLayout.HORIZONTAL);
            Button prevBtn = studioBtn("Live Preview", true);
            prevBtn.setOnClickListener(v -> showLiveVaultPreviewDialog(name));
            addRightMargin(actRow, prevBtn, 8);

            final String aid = a.optString("id", name);
            Button linkBtn = studioBtn(linkedAssetIds.contains(aid) ? "Linked to Story" : "+ Link to Story", false);
            linkBtn.setOnClickListener(v -> {
                linkedAssetIds.add(aid);
                toast("Linked " + name + " to Story");
                renderVaultCards();
            });
            actRow.addView(linkBtn);
            card.addView(actRow);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(8);
            vaultCardsList.addView(card, clp);
        }
        vaultCountLabel.setText(shown + " universal studio assets across all series");
    }

    private void showLiveVaultPreviewDialog(String title) {
        WebView wv = new WebView(this);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        wv.setBackgroundColor(COL_BG);
        wv.loadUrl("http://127.0.0.1:8790/studio_hub.html#vault");
        wv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(440)));
        new AlertDialog.Builder(this)
                .setTitle("Live Asset Preview: " + title)
                .setView(wv)
                .setPositiveButton("Close", null)
                .show();
    }

    // ==================== TAB 4: SIMPLIFIED STORYBOARD CANVAS + FILMSTRIP ====================

    private void buildBoardTab() {
        boardTabView = new FrameLayout(this);
        boardTabView.setBackgroundColor(COL_BG);

        canvasView = new BoardCanvasView(this, imageCache);
        canvasView.setListener(new BoardCanvasView.Listener() {
            @Override public void onBeforeMutate() { pushUndoSnapshot(); }
            @Override public void onNodeTapped(BoardModels.BoardNode node) { showNodeInspectorDialog(node); }
            @Override public void onNodeMoved(BoardModels.BoardNode node) {
                if (currentBoard != null) {
                    node.updatedAt = BoardStore.nowIso();
                    BoardStore.saveBoard(currentBoard);
                    updateBoardMtime();
                }
            }
            @Override public void onToggleLinkNodes(BoardModels.BoardNode from, BoardModels.BoardNode to) {
                if (currentBoard == null) return;
                pushUndoSnapshot();
                boolean removed = currentBoard.edges.removeIf(e ->
                        (from.id.equals(e.from) && to.id.equals(e.to))
                        || (to.id.equals(e.from) && from.id.equals(e.to)));
                if (!removed) {
                    BoardModels.BoardEdge e = new BoardModels.BoardEdge();
                    e.id = "e_" + UUID.randomUUID().toString().substring(0, 8);
                    e.from = from.id; e.to = to.id; e.label = "next"; e.kind = "flow";
                    currentBoard.edges.add(e);
                }
                BoardStore.saveBoard(currentBoard);
                updateBoardMtime();
                canvasView.invalidate();
                toast(removed ? "Unlinked cards" : "Linked cards");
            }
            @Override public void onDropStickyAt(float wx, float wy) { showQuickStickyDialog(wx, wy); }
            @Override public void onCanvasMutated() {
                if (currentBoard != null) { BoardStore.saveBoard(currentBoard); updateBoardMtime(); }
            }
        });
        boardTabView.addView(canvasView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        canvasControls = new LinearLayout(this);
        canvasControls.setOrientation(LinearLayout.HORIZONTAL);
        canvasControls.setPadding(dp(12), dp(12), dp(12), dp(12));
        Button btnFit = studioBtn("Fit View", false);
        btnFit.setOnClickListener(v -> canvasView.fitToScreen());
        addRightMargin(canvasControls, btnFit, 6);
        Button btnAdd = studioBtn("+ Frame", true);
        btnAdd.setOnClickListener(v -> showCreateNodeDialog());
        canvasControls.addView(btnAdd);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.BOTTOM | Gravity.START;
        boardTabView.addView(canvasControls, clp);

        leftToolbar = new LinearLayout(this);
        leftToolbar.setOrientation(LinearLayout.VERTICAL);
        leftToolbar.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
        leftToolbar.setPadding(dp(6), dp(8), dp(6), dp(8));
        toolSelect = makeToolBtn("Move", BoardCanvasView.ToolMode.SELECT);
        toolDraw = makeToolBtn("Pen", BoardCanvasView.ToolMode.DRAW);
        toolErase = makeToolBtn("Erase", BoardCanvasView.ToolMode.ERASE);
        toolSticky = makeToolBtn("Note", BoardCanvasView.ToolMode.STICKY);
        toolConnect = makeToolBtn("Link", BoardCanvasView.ToolMode.CONNECT);
        for (Button tb : new Button[]{toolSelect, toolDraw, toolErase, toolSticky, toolConnect}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(54), dp(34));
            lp.bottomMargin = dp(6);
            leftToolbar.addView(tb, lp);
        }
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
        tlp.leftMargin = dp(12);
        boardTabView.addView(leftToolbar, tlp);
        setCanvasTool(BoardCanvasView.ToolMode.SELECT);

        filmstripScroll = new ScrollView(this);
        filmstripScroll.setBackgroundColor(COL_BG);
        filmstripScroll.setVisibility(View.GONE);
        filmstripList = new LinearLayout(this);
        filmstripList.setOrientation(LinearLayout.VERTICAL);
        filmstripList.setPadding(dp(16), dp(14), dp(16), dp(28));
        filmstripScroll.addView(filmstripList);
        boardTabView.addView(filmstripScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private Button makeToolBtn(String label, BoardCanvasView.ToolMode mode) {
        Button b = studioBtn(label, false);
        b.setTextSize(11.5f);
        b.setPadding(dp(4), dp(4), dp(4), dp(4));
        b.setOnClickListener(v -> setCanvasTool(mode));
        return b;
    }

    private void setCanvasTool(BoardCanvasView.ToolMode mode) {
        canvasView.setToolMode(mode);
        styleToolBtn(toolSelect, mode == BoardCanvasView.ToolMode.SELECT);
        styleToolBtn(toolDraw, mode == BoardCanvasView.ToolMode.DRAW);
        styleToolBtn(toolErase, mode == BoardCanvasView.ToolMode.ERASE);
        styleToolBtn(toolSticky, mode == BoardCanvasView.ToolMode.STICKY);
        styleToolBtn(toolConnect, mode == BoardCanvasView.ToolMode.CONNECT);
    }

    private void styleToolBtn(Button b, boolean active) {
        if (b == null) return;
        b.setBackground(boxBg(active ? COL_ACCENT : COL_ELEVATED, active ? COL_ACCENT : COL_BORDER, 4));
        b.setTextColor(active ? COL_BG : COL_TEXT);
    }

    private void toggleStoryboardMode() {
        filmstripMode = !filmstripMode;
        btnViewMode.setText(filmstripMode ? "Canvas" : "Filmstrip");
        canvasView.setVisibility(filmstripMode ? View.GONE : View.VISIBLE);
        canvasControls.setVisibility(filmstripMode ? View.GONE : View.VISIBLE);
        leftToolbar.setVisibility(filmstripMode ? View.GONE : View.VISIBLE);
        filmstripScroll.setVisibility(filmstripMode ? View.VISIBLE : View.GONE);
        if (filmstripMode) renderFilmstrip();
    }

    private void renderFilmstrip() {
        filmstripList.removeAllViews();
        if (currentBoard == null) return;
        for (BoardModels.BoardNode n : currentBoard.nodes) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(boxBg(COL_SURFACE, COL_BORDER, 6));
            card.setPadding(dp(12), dp(10), dp(12), dp(12));
            card.setOnClickListener(v -> showNodeInspectorDialog(n));

            if (n.imagePath != null && !n.imagePath.isEmpty()) {
                File mf = BoardStore.resolveMediaFile(n.imagePath);
                if (mf != null && mf.exists()) {
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    Bitmap bmp = ImageCache.decodeSampled(mf.getAbsolutePath(), 640, 360);
                    if (bmp != null) iv.setImageBitmap(bmp);
                    card.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)));
                }
            }
            TextView tv = new TextView(this);
            tv.setText(n.title);
            tv.setTextColor(COL_TEXT);
            tv.setTextSize(15f);
            tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            tv.setPadding(0, dp(6), 0, dp(3));
            card.addView(tv);

            if (n.notes != null && !n.notes.isEmpty()) {
                TextView nt = new TextView(this);
                nt.setText(n.notes);
                nt.setTextColor(COL_MUTED);
                nt.setTextSize(12.5f);
                card.addView(nt);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            filmstripList.addView(card, lp);
        }
    }

    private void pushUndoSnapshot() {
        if (currentBoard == null) return;
        try {
            undoStack.push(currentBoard.toJson().toString());
            while (undoStack.size() > 25) undoStack.removeLast();
            redoStack.clear();
        } catch (Exception ignored) {}
    }

    private void showQuickStickyDialog(float wx, float wy) {
        if (currentBoard == null) return;
        EditText titleEt = makeInput("", "Note title");
        EditText bodyEt = makeInput("", "Note for AIs");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(12), dp(18), dp(6));
        form.addView(titleEt); form.addView(bodyEt);
        new AlertDialog.Builder(this).setTitle("Add Note").setView(form)
                .setPositiveButton("Add", (d, w) -> {
                    BoardModels.BoardNode n = new BoardModels.BoardNode();
                    n.id = "note_" + UUID.randomUUID().toString().substring(0, 8);
                    n.type = "note";
                    n.title = titleEt.getText().toString().trim().isEmpty() ? "Note" : titleEt.getText().toString().trim();
                    n.notes = bodyEt.getText().toString().trim();
                    n.status = "planned"; n.x = wx; n.y = wy; n.w = 240f; n.h = 145f;
                    n.createdBy = "director"; n.lastEditedBy = "director"; n.updatedAt = BoardStore.nowIso();
                    currentBoard.nodes.add(n);
                    BoardStore.saveBoard(currentBoard);
                    updateBoardMtime();
                    canvasView.setBoard(currentBoard);
                    setCanvasTool(BoardCanvasView.ToolMode.SELECT);
                }).setNegativeButton("Cancel", null).show();
    }

    private void showCreateNodeDialog() {
        if (currentBoard == null) return;
        EditText titleEt = makeInput("", "Frame title");
        EditText notesEt = makeInput("", "Beat / AI note");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(12), dp(18), dp(6));
        form.addView(titleEt); form.addView(notesEt);
        new AlertDialog.Builder(this).setTitle("Add Frame").setView(form)
                .setPositiveButton("Add", (d, w) -> {
                    BoardModels.BoardNode n = new BoardModels.BoardNode();
                    n.id = "n_" + UUID.randomUUID().toString().substring(0, 8);
                    n.title = titleEt.getText().toString().trim().isEmpty() ? "New Frame" : titleEt.getText().toString().trim();
                    n.notes = notesEt.getText().toString().trim();
                    n.type = "scene"; n.status = "planned";
                    n.x = canvasView.getCenterWorldX() - 150f; n.y = canvasView.getCenterWorldY() - 90f;
                    n.w = 300f; n.h = 160f;
                    n.createdBy = "director"; n.lastEditedBy = "director"; n.updatedAt = BoardStore.nowIso();
                    currentBoard.nodes.add(n);
                    BoardStore.saveBoard(currentBoard);
                    updateBoardMtime();
                    canvasView.setBoard(currentBoard);
                }).setNegativeButton("Cancel", null).show();
    }

    private void showNodeInspectorDialog(BoardModels.BoardNode node) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(12), dp(18), dp(6));
        EditText titleEt = makeInput(node.title, "Title");
        EditText notesEt = makeInput(node.notes, "Notes");
        notesEt.setMinLines(3); notesEt.setSingleLine(false);
        Spinner statusSp = makeSpinner(BoardModels.NODE_STATUSES, node.status);
        form.addView(titleEt); form.addView(statusSp); form.addView(notesEt);
        new AlertDialog.Builder(this).setTitle(node.title).setView(form)
                .setPositiveButton("Save", (d, w) -> {
                    node.title = titleEt.getText().toString().trim();
                    node.notes = notesEt.getText().toString().trim();
                    node.status = BoardModels.NODE_STATUSES[statusSp.getSelectedItemPosition()];
                    node.lastEditedBy = "director"; node.updatedAt = BoardStore.nowIso();
                    BoardStore.saveBoard(currentBoard);
                    updateBoardMtime();
                    canvasView.setBoard(currentBoard);
                    if (filmstripMode) renderFilmstrip();
                })
                .setNegativeButton("Delete", (d, w) -> {
                    currentBoard.nodes.remove(node);
                    BoardStore.saveBoard(currentBoard);
                    updateBoardMtime();
                    canvasView.setBoard(currentBoard);
                    if (filmstripMode) renderFilmstrip();
                }).show();
    }

    private void showWorkspaceSwitcherDialog() {
        projects = BoardStore.listProjects();
        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(12), dp(16), dp(12));
        sv.addView(list);
        AlertDialog[] holder = new AlertDialog[1];
        for (BoardModels.ProjectInfo p : projects) {
            TextView pTitle = new TextView(this);
            pTitle.setText(p.title);
            pTitle.setTextColor(COL_ACCENT);
            pTitle.setTextSize(14.5f);
            pTitle.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            pTitle.setPadding(0, dp(8), 0, dp(6));
            list.addView(pTitle);
            for (String epId : p.episodeIds) {
                Button epBtn = studioBtn("  " + epId,
                        currentProject != null && currentBoard != null
                                && p.id.equals(currentProject.id) && epId.equals(currentBoard.id));
                epBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                epBtn.setOnClickListener(v -> {
                    openProjectEpisode(p, epId);
                    if (holder[0] != null) holder[0].dismiss();
                });
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                elp.bottomMargin = dp(5);
                list.addView(epBtn, elp);
            }
        }
        holder[0] = new AlertDialog.Builder(this)
                .setTitle("Switch Series & Episode")
                .setView(sv)
                .setNegativeButton("Close", null)
                .create();
        holder[0].show();
    }

    private void loadWorkspacesAndOpenFirst() {
        projects = BoardStore.listProjects();
        if (projects.isEmpty()) {
            BoardModels.ProjectInfo p = BoardStore.createProject("Main Studio", "KomaShiftAnimation", "");
            projects.add(p);
        }
        BoardModels.ProjectInfo pick = projects.get(0);
        for (BoardModels.ProjectInfo p : projects) {
            if (p.id.contains("horror")) { pick = p; break; }
        }
        if (pick.episodeIds.isEmpty()) {
            BoardModels.Board ep = BoardStore.createEpisode(pick.id, "Episode 1");
            pick.episodeIds.add(ep.id);
        }
        openProjectEpisode(pick, pick.episodeIds.get(0));
    }

    private void openProjectEpisode(BoardModels.ProjectInfo proj, String episodeId) {
        currentProject = proj;
        currentBoard = BoardStore.loadBoard(proj.id, episodeId);
        if (currentBoard == null) return;
        BoardStore.saveActiveContext(proj.id, currentBoard.id, proj.title, currentBoard.title);
        workspaceBreadcrumb.setText(proj.title + " / " + currentBoard.title + " ▾");
        updateBoardMtime();
        canvasView.setBoard(currentBoard);
        canvasView.post(canvasView::fitToScreen);
        loadStoryDraft();
    }

    private void updateBoardMtime() {
        if (currentProject == null || currentBoard == null) return;
        File bf = BoardStore.getEpisodeBoardFile(currentProject.id, currentBoard.id);
        if (bf.exists()) lastBoardMtime = bf.lastModified();
    }

    private void checkExternalUpdates() {
        if (currentProject == null || currentBoard == null) return;
        File bf = BoardStore.getEpisodeBoardFile(currentProject.id, currentBoard.id);
        if (bf.exists() && bf.lastModified() > lastBoardMtime) {
            BoardModels.Board updated = BoardStore.loadBoard(currentProject.id, currentBoard.id);
            if (updated != null) {
                currentBoard = updated;
                lastBoardMtime = bf.lastModified();
                canvasView.setBoard(currentBoard);
                syncBadge.setText("Synced r" + updated.revision);
            }
        }
    }

    private EditText makeInput(String text, String hint) {
        EditText et = new EditText(this);
        et.setText(text != null ? text : "");
        et.setHint(hint);
        et.setTextColor(COL_TEXT);
        et.setHintTextColor(COL_MUTED);
        et.setTextSize(14f);
        return et;
    }

    private Spinner makeSpinner(String[] options, String current) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
        for (int i = 0; i < options.length; i++) {
            if (options[i].equalsIgnoreCase(current)) { sp.setSelection(i); break; }
        }
        return sp;
    }

    private String readTextFile(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = fis.read(buf);
            return new String(buf, 0, Math.max(0, n), StandardCharsets.UTF_8);
        }
    }

    private void writeTextFile(File f, String content) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void refreshStoragePermissionState() {
        boolean granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();
        if (permissionBanner != null) permissionBanner.setVisibility(granted ? View.GONE : View.VISIBLE);
    }

    private void openAllFilesPermission() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ==================== CAUSAL FLOWCHART ("WHY EVERYTHING HAPPENS") ====================

    private File getCausalFlowFile() {
        String pid = currentProject != null ? currentProject.id : "komashift_horror";
        String eid = currentBoard != null ? currentBoard.id : "short01_camera_four";
        File dir = new File(STUDIO_ROOT + "/workspaces/" + pid + "/episodes/" + eid);
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "causal_flowchart.json");
    }

    private void renderCausalFlowchart() {
        if (causalFlowContainer == null) return;
        causalFlowContainer.removeAllViews();
        File f = getCausalFlowFile();
        if (!f.exists()) {
            TextView empty = new TextView(this);
            empty.setText("No causal steps yet. Tap '+ Add Cause -> Effect' to link every action to its reason.");
            empty.setTextColor(COL_MUTED);
            empty.setTextSize(12.5f);
            causalFlowContainer.addView(empty);
            return;
        }
        try {
            JSONObject obj = new JSONObject(readTextFile(f));
            JSONArray nodes = obj.optJSONArray("nodes");
            if (nodes == null || nodes.length() == 0) return;
            for (int i = 0; i < nodes.length(); i++) {
                JSONObject n = nodes.getJSONObject(i);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(boxBg(COL_SURFACE, COL_BORDER, 8));
                card.setPadding(dp(12), dp(10), dp(12), dp(10));

                TextView step = new TextView(this);
                step.setText("STEP " + (i + 1) + "  |  BECAUSE:");
                step.setTextColor(COL_ACCENT);
                step.setTextSize(11f);
                step.setTypeface(Typeface.MONOSPACE);
                card.addView(step);

                TextView reason = new TextView(this);
                reason.setText(n.optString("reason", ""));
                reason.setTextColor(COL_MUTED);
                reason.setTextSize(12.5f);
                reason.setPadding(0, dp(2), 0, dp(6));
                card.addView(reason);

                TextView action = new TextView(this);
                action.setText("->  " + n.optString("action", ""));
                action.setTextColor(COL_TEXT);
                action.setTextSize(14f);
                action.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
                card.addView(action);

                causalFlowContainer.addView(card, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                if (i < nodes.length() - 1) {
                    TextView arrow = new TextView(this);
                    arrow.setText("|\nv");
                    arrow.setTextColor(COL_OK);
                    arrow.setTextSize(13f);
                    arrow.setGravity(Gravity.CENTER_HORIZONTAL);
                    arrow.setPadding(0, dp(2), 0, dp(2));
                    causalFlowContainer.addView(arrow);
                }
            }
        } catch (Exception ignored) {}
    }

    private void showAddCausalNodeDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(12), dp(18), dp(6));
        EditText reasonEt = makeInput("", "BECAUSE (Reason, e.g. He was hungry on the 3 AM shift)");
        reasonEt.setMinLines(2); reasonEt.setSingleLine(false);
        EditText actionEt = makeInput("", "ACTION (What happens, e.g. Tariq eats chips at the desk)");
        actionEt.setMinLines(2); actionEt.setSingleLine(false);
        form.addView(reasonEt); form.addView(actionEt);
        new AlertDialog.Builder(this)
                .setTitle("Add Cause -> Effect Step")
                .setView(form)
                .setPositiveButton("Add to Flowchart", (d, w) -> {
                    String r = reasonEt.getText().toString().trim();
                    String a = actionEt.getText().toString().trim();
                    if (r.isEmpty() || a.isEmpty()) { toast("Enter both reason and action"); return; }
                    try {
                        File f = getCausalFlowFile();
                        JSONObject root = f.exists() ? new JSONObject(readTextFile(f)) : new JSONObject();
                        JSONArray arr = root.optJSONArray("nodes");
                        if (arr == null) arr = new JSONArray();
                        JSONObject item = new JSONObject();
                        item.put("id", "cf_" + (arr.length() + 1));
                        item.put("reason", r);
                        item.put("action", a);
                        arr.put(item);
                        root.put("nodes", arr);
                        writeTextFile(f, root.toString(2));
                        renderCausalFlowchart();
                        toast("Added causal link for all AIs!");
                    } catch (Exception e) { toast("Error saving flowchart"); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==================== BUILT-IN MCP BRIDGE POWER ====================

    private void pingMcpBridgeAsync() {
        bgExec.execute(() -> {
            boolean online = false;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:8787/mcp").openConnection();
                c.setConnectTimeout(1200);
                c.setReadTimeout(1200);
                int code = c.getResponseCode();
                online = code > 0;
                c.disconnect();
            } catch (Exception ignored) {}
            final boolean isUp = online;
            uiHandler.post(() -> {
                if (mcpPowerBtn != null) {
                    mcpPowerBtn.setText(isUp ? "MCP: LIVE" : "MCP: Off");
                    mcpPowerBtn.setTextColor(isUp ? COL_OK : COL_WARN);
                }
            });
        });
    }

    private void showMcpPowerDialog() {
        pingMcpBridgeAsync();
        String mcpConfig = "{\n  \"mcpServers\": {\n    \"storystudio\": {\n      \"url\": \"http://127.0.0.1:8787/mcp\",\n      \"workspace\": \"/sdcard/Download/StoryStudio\"\n    }\n  }\n}";
        TextView info = new TextView(this);
        info.setText("Built-in StoryStudio MCP Bridge\n\nLocal Endpoint: http://127.0.0.1:8787/mcp\nShared Workspace: /sdcard/Download/StoryStudio/workspaces/\n\nEvery Story Draft, Causal Flowchart, Asset Vault item, and Board Card syncs live with Gemini, Claude, OpenCode, and DeepSeek.\n\nRun 'gs' in Termux to wake the bridge if offline.");
        info.setTextColor(COL_TEXT);
        info.setTextSize(13f);
        info.setPadding(dp(18), dp(14), dp(18), dp(10));
        new AlertDialog.Builder(this)
                .setTitle("StoryBoard MCP Power")
                .setView(info)
                .setPositiveButton("Copy MCP Config", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("StoryStudio MCP Config", mcpConfig));
                        toast("MCP Config JSON copied!");
                    }
                })
                .setNeutralButton("Re-Check", (d, w) -> pingMcpBridgeAsync())
                .setNegativeButton("Close", null)
                .show();
    }
}
