package git.artdeell.mojo.fragments;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import org.json.JSONArray;
import org.json.JSONObject;

import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Modrinth mod browser with a card based layout.
 * Search, install, one-tap update, installed mods list with delete, and automatic
 * download of required dependencies.
 * The whole UI is built in code, so no layout XML is needed.
 */
public class ModBrowserFragment extends Fragment {
    public static final String TAG = "ModBrowserFragment";

    private static final String USER_AGENT = "talhakerem193434-cell/CubeLaunch/0.5.0";
    private static final String API = "https://api.modrinth.com/v2";
    private static final String CDN_PREFIX = "https://cdn.modrinth.com/";
    private static final String CF_API = "https://api.curseforge.com/v1";
    private static final int PAGE_SIZE = 20;
    /** The release this build belongs to. Change it when you publish a new release. */
    private static final String APP_VERSION = "0.5.0-beta";
    private static final String RELEASES_API = "https://api.github.com/repos/talhakerem193434-cell/Cubelauncer/releases?per_page=1";
    private static final String RELEASES_PAGE = "https://github.com/talhakerem193434-cell/Cubelauncer/releases";
    private static final String[] LOADERS = {"fabric", "forge", "neoforge", "quilt"};
    private static final String[] LOADER_LABELS = {"Fabric", "Forge", "NeoForge", "Quilt"};

    private static final String COLOR_BG = "#181818";
    private static final String COLOR_CARD = "#232323";
    private static final String COLOR_CHIP = "#2B2B2B";
    private static final String COLOR_GREEN = "#5DAA3B";
    private static final String COLOR_GREEN_DARK_TEXT = "#0E1A08";
    private static final String COLOR_MUTED = "#B2B2B2";

    private int mLoaderIndex = 0;
    private EditText mQuery;
    private EditText mVersion;
    private TextView[] mChips;
    private TextView mStatus;
    private TextView mProfileInfo;
    private final ArrayDeque<QueueItem> mQueue = new ArrayDeque<>();
    private boolean mWorkerRunning = false;
    private final List<String> mFinished = new ArrayList<>();
    private Button mQueueButton;
    private FrameLayout mOverlay;
    private int mPage = 0;
    private boolean mHasNext = false;
    private Button mPrevButton, mNextButton;
    private TextView mPageLabel;
    private String mSource = "modrinth";
    private String mContentType = "mod";
    private TextView mSrcPack, mSrcShader, mSrcMods;
    private TextView mUpdateBanner;
    private TextView mSrcModrinth, mSrcCurse;
    private volatile String mCfKeyCache = "";
    private TextView mIssueBanner;
    private LinearLayout mWeeklyHolder;
    private List<String> mLastConflicts = new ArrayList<>();
    private Map<String, String> mLastMissing = new LinkedHashMap<>();
    private Map<String, String> mLastTitles = new HashMap<>();
    private int mLastUnknown = 0;
    private String mLastVersion = "";
    private String mLastLoader = "";
    private final ActivityResultLauncher<String[]> mPickJar =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) importJar(uri);
            });
    private final ActivityResultLauncher<String[]> mPickModSet =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) importModSet(uri);
            });
    private ProgressBar mProgress;
    private LinearLayout mResults;
    private volatile boolean mBusy = false;
    private final Map<String, Bitmap> mIconCache =
            Collections.synchronizedMap(new HashMap<String, Bitmap>());

    public ModBrowserFragment() {
        super();
    }

    // ---------- small UI helpers ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(String color, int radiusDp) {
        int c = Color.parseColor(color);
        GradientDrawable d = new GradientDrawable();
        // glass: the colour shows through a little, with a thin light edge
        d.setColor(Color.argb(0xB8, Color.red(c), Color.green(c), Color.blue(c)));
        d.setStroke(dp(1), Color.argb(0x4D, 255, 255, 255));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** The screen background: a soft colour gradient so the glass surfaces have something to show. */
    private GradientDrawable glassBackground() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                Color.parseColor("#0F2A14"), Color.parseColor("#161616"), Color.parseColor("#0C1B2E")});
        return bg;
    }

    private LinearLayout.LayoutParams lp(int width, int height, int topMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = dp(topMarginDp);
        return p;
    }

    private void ui(Runnable r) {
        if (getActivity() != null && isAdded()) getActivity().runOnUiThread(r);
    }

    private void setStatus(String s) {
        if (mStatus != null) mStatus.setText(s);
    }

    private void setWorking(boolean working) {
        if (mProgress != null) mProgress.setVisibility(working ? View.VISIBLE : View.GONE);
    }

    private static String formatCount(long n) {
        if (n >= 1000000L) return String.format(java.util.Locale.US, "%.1f Mn", n / 1000000.0);
        if (n >= 1000L) return String.format(java.util.Locale.US, "%.1f B", n / 1000.0);
        return String.valueOf(n);
    }

    /** Adds a small icon in front of the known button labels. */
    private static String iconLabel(String label) {
        switch (label) {
            case "G\u00dcNCELLE": return "\uD83D\uDD04 " + label;
            case "Y\u00dcKL\u00dc MODLAR": return "\uD83D\uDCE6 " + label;
            case "KUYRUK": return "\u23F3 " + label;
            case "ARA\u00c7LAR": return "\uD83E\uDDF0 " + label;
            case "DOSYADAN MOD EKLE": return "\u2795 " + label;
            case "PAKETTEN MOD AKTAR": return "\uD83D\uDCE5 " + label;
            case "PAKETLE": return "\uD83D\uDCE4 " + label;
            default: return label;
        }
    }

    private Button styledActionButton(String text) {
        Button b = new Button(requireContext());
        b.setText(iconLabel(text));
        b.setTextSize(12);
        b.setTextColor(Color.parseColor(COLOR_GREEN));
        b.setBackground(rounded(COLOR_CHIP, 22));
        return b;
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(java.util.Locale.US, "%d KB", Math.max(1L, bytes / 1024L));
    }

    private static String cleanVersion(String raw) {
        return raw.replaceAll("[^0-9A-Za-z.\\-]", "");
    }

    // ---------- screen ----------

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(glassBackground());
        root.setPadding(dp(16), dp(16), dp(16), 0);

        final boolean landscape = isLandscape();
        final LinearLayout controls = new LinearLayout(requireContext());
        controls.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout results = landscape ? new LinearLayout(requireContext()) : root;
        if (landscape) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setPadding(dp(12), dp(12), dp(12), dp(12));
            results.setOrientation(LinearLayout.VERTICAL);
            int screenWidth = getResources().getDisplayMetrics().widthPixels
                    - 2 * dp(12); // leave room for the page padding on both sides
            ScrollView leftScroll = new ScrollView(requireContext());
            leftScroll.addView(controls, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(leftScroll, new LinearLayout.LayoutParams(
                    (int) (screenWidth * 0.42f), ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(results, new LinearLayout.LayoutParams(
                    (int) (screenWidth * 0.58f), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            root.addView(controls, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        }

        // Title
        TextView title = new TextView(requireContext());
        title.setText("MODLAR  \u00b7  Modrinth");
        title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        controls.addView(title, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        // Detected profile info
        mProfileInfo = new TextView(requireContext());
        mProfileInfo.setTextSize(12);
        mProfileInfo.setTextColor(Color.parseColor(COLOR_GREEN));
        mProfileInfo.setText("Profil okunuyor...");
        controls.addView(mProfileInfo, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4));

        // Search row: rounded input + green button
        LinearLayout searchRow = new LinearLayout(requireContext());
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        mQuery = new EditText(requireContext());
        mQuery.setHint("Mod ara (\u00f6rn. sodium)");
        mQuery.setTextColor(Color.WHITE);
        mQuery.setHintTextColor(Color.parseColor(COLOR_MUTED));
        mQuery.setTextSize(15);
        mQuery.setSingleLine(true);
        mQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mQuery.setBackground(rounded(COLOR_CARD, 24));
        mQuery.setPadding(dp(16), 0, dp(16), 0);
        mQuery.setOnEditorActionListener((v, actionId, event) -> {
            startSearch();
            return true;
        });
        searchRow.addView(mQuery, new LinearLayout.LayoutParams(0, dp(48), 1f));

        Button searchButton = new Button(requireContext());
        searchButton.setText("ARA");
        searchButton.setTextColor(Color.parseColor(COLOR_GREEN_DARK_TEXT));
        searchButton.setBackground(rounded(COLOR_GREEN, 24));
        searchButton.setOnClickListener(v -> startSearch());
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(dp(80), dp(48));
        sbp.leftMargin = dp(8);
        searchRow.addView(searchButton, sbp);

        controls.addView(searchRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));

        // Version input
        mVersion = new EditText(requireContext());
        mVersion.setHint("Minecraft s\u00fcr\u00fcm\u00fc (\u00f6rn. 1.20.1)");
        mVersion.setTextColor(Color.WHITE);
        mVersion.setHintTextColor(Color.parseColor(COLOR_MUTED));
        mVersion.setTextSize(15);
        mVersion.setSingleLine(true);
        mVersion.setBackground(rounded(COLOR_CARD, 24));
        mVersion.setPadding(dp(16), 0, dp(16), 0);
        controls.addView(mVersion, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));

        // Loader chips
        HorizontalScrollView chipScroll = new HorizontalScrollView(requireContext());
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(requireContext());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        mChips = new TextView[LOADERS.length];
        for (int i = 0; i < LOADERS.length; i++) {
            final int index = i;
            TextView chip = new TextView(requireContext());
            chip.setText(LOADER_LABELS[i]);
            chip.setTextSize(14);
            chip.setPadding(dp(16), dp(8), dp(16), dp(8));
            chip.setOnClickListener(v -> {
                mLoaderIndex = index;
                styleChips();
            });
            mChips[i] = chip;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = dp(8);
            chipRow.addView(chip, cp);
        }
        chipScroll.addView(chipRow);
        styleChips();
        controls.addView(chipScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        LinearLayout sourceRow = new LinearLayout(requireContext());
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        mSrcModrinth = chip("Modrinth", true);
        mSrcModrinth.setOnClickListener(v -> {
            mSource = "modrinth";
            styleSourceChips();
        });
        mSrcCurse = chip("CurseForge", false);
        mSrcCurse.setOnClickListener(v -> {
            mSource = "curseforge";
            styleSourceChips();
            if (curseForgeKey().isEmpty()) openKeySheet();
        });
        LinearLayout.LayoutParams srcParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srcParams.rightMargin = dp(8);
        sourceRow.addView(mSrcModrinth, srcParams);
        sourceRow.addView(mSrcCurse, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mSrcMods = chip("\uD83E\uDDF1 Modlar", false);
        mSrcMods.setOnClickListener(v -> {
            mContentType = "mod";
            styleSourceChips();
            startSearch();
        });
        LinearLayout.LayoutParams modsChipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modsChipParams.leftMargin = dp(8);
        sourceRow.addView(mSrcMods, modsChipParams);
        mSrcPack = chip("\uD83C\uDFA8 Doku paketi", false);
        mSrcPack.setOnClickListener(v -> {
            mContentType = "resourcepack";
            mSource = "modrinth";
            styleSourceChips();
            startSearch();
        });
        LinearLayout.LayoutParams packChipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        packChipParams.leftMargin = dp(8);
        sourceRow.addView(mSrcPack, packChipParams);
        mSrcShader = chip("\u2728 Shader", false);
        mSrcShader.setOnClickListener(v -> {
            mContentType = "shader";
            mSource = "modrinth";
            styleSourceChips();
            startSearch();
        });
        LinearLayout.LayoutParams shaderChipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shaderChipParams.leftMargin = dp(8);
        sourceRow.addView(mSrcShader, shaderChipParams);
        HorizontalScrollView sourceScroll = new HorizontalScrollView(requireContext());
        sourceScroll.setHorizontalScrollBarEnabled(false);
        sourceScroll.addView(sourceRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        controls.addView(sourceScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        // Action row: one-tap update + installed mods
        LinearLayout actionRow = new LinearLayout(requireContext());
        actionRow.setOrientation(LinearLayout.HORIZONTAL);

        Button updateButton = styledActionButton("G\u00dcNCELLE");
        updateButton.setOnClickListener(v -> startUpdate());
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        updateParams.rightMargin = dp(4);
        actionRow.addView(updateButton, updateParams);

        Button installedButton = styledActionButton("Y\u00dcKL\u00dc MODLAR");
        installedButton.setOnClickListener(v -> showInstalled());
        LinearLayout.LayoutParams installedParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        installedParams.leftMargin = dp(4);
        installedParams.rightMargin = dp(4);
        actionRow.addView(installedButton, installedParams);

        mQueueButton = styledActionButton("KUYRUK");
        mQueueButton.setOnClickListener(v -> showQueue());
        LinearLayout.LayoutParams queueParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        queueParams.leftMargin = dp(4);
        actionRow.addView(mQueueButton, queueParams);

        controls.addView(actionRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        mUpdateBanner = new TextView(requireContext());
        mUpdateBanner.setTextSize(13);
        mUpdateBanner.setBackground(rounded(COLOR_GREEN, 14));
        mUpdateBanner.setTextColor(Color.parseColor(COLOR_GREEN_DARK_TEXT));
        mUpdateBanner.setPadding(dp(14), dp(10), dp(14), dp(10));
        mUpdateBanner.setVisibility(View.GONE);
        controls.addView(mUpdateBanner, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        Button toolsButton = styledActionButton("ARA\u00c7LAR");
        toolsButton.setOnClickListener(v -> showToolsSheet());
        controls.addView(toolsButton, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));

        mIssueBanner = new TextView(requireContext());
        mIssueBanner.setTextSize(13);
        mIssueBanner.setTextColor(Color.WHITE);
        mIssueBanner.setBackground(rounded("#8C2F2F", 14));
        mIssueBanner.setPadding(dp(14), dp(10), dp(14), dp(10));
        mIssueBanner.setVisibility(View.GONE);
        mIssueBanner.setOnClickListener(v -> showCompatibilitySheet(mLastConflicts, mLastMissing,
                mLastTitles, mLastUnknown, mLastVersion, mLastLoader));
        controls.addView(mIssueBanner, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));


        // Results list (scrolls)
        ScrollView scroll = new ScrollView(requireContext());
        mResults = new LinearLayout(requireContext());
        mResults.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(mResults, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, landscape ? dp(260) : 0, landscape ? 0f : 1f);
        scrollParams.topMargin = dp(8);
        results.addView(scroll, scrollParams);

        LinearLayout pager = new LinearLayout(requireContext());
        pager.setOrientation(LinearLayout.HORIZONTAL);
        pager.setGravity(Gravity.CENTER_VERTICAL);
        mPrevButton = styledActionButton("‹ ÖNCEKİ");
        mPrevButton.setOnClickListener(v -> {
            if (!mBusy && mPage > 0) {
                mPage--;
                runSearch();
            }
        });
        pager.addView(mPrevButton, new LinearLayout.LayoutParams(0, dp(40), 1f));
        mPageLabel = new TextView(requireContext());
        mPageLabel.setTextColor(Color.WHITE);
        mPageLabel.setTextSize(14);
        mPageLabel.setGravity(Gravity.CENTER);
        pager.addView(mPageLabel, new LinearLayout.LayoutParams(dp(96),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        mNextButton = styledActionButton("SONRAKİ ›");
        mNextButton.setOnClickListener(v -> {
            if (!mBusy && mHasNext) {
                mPage++;
                runSearch();
            }
        });
        pager.addView(mNextButton, new LinearLayout.LayoutParams(0, dp(40), 1f));
        results.addView(pager, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6));
        updatePager(0);

        // Bottom status strip with progress
        LinearLayout strip = new LinearLayout(requireContext());
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setBackground(rounded(COLOR_CARD, 14));
        strip.setPadding(dp(16), dp(8), dp(16), dp(8));

        mProgress = new ProgressBar(requireContext(), null,
                android.R.attr.progressBarStyleHorizontal);
        mProgress.setIndeterminate(true);
        mProgress.setVisibility(View.GONE);
        strip.addView(mProgress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));

        mStatus = new TextView(requireContext());
        mStatus.setTextSize(13);
        mStatus.setTextColor(Color.parseColor(COLOR_MUTED));
        mStatus.setText("S\u00fcr\u00fcm\u00fc yaz, y\u00fckleyiciyi se\u00e7 ve ara.");
        strip.addView(mStatus, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4));

        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripParams.leftMargin = -dp(16);
        stripParams.rightMargin = -dp(16);
        results.addView(strip, stripParams);

        autoDetectProfile();
        checkForAppUpdate();

        if (landscape) {
            ScrollView page = new ScrollView(requireContext());
            page.setBackgroundColor(Color.parseColor(COLOR_BG));
            page.addView(root, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return page;
        }
        return root;
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    private void styleChips() {
        for (int i = 0; i < mChips.length; i++) {
            boolean selected = (i == mLoaderIndex);
            mChips[i].setBackground(rounded(selected ? COLOR_GREEN : COLOR_CHIP, 20));
            mChips[i].setTextColor(Color.parseColor(selected ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        }
    }

    // ---------- profile detection ----------

    private void setProfileInfo(String text) {
        if (mProfileInfo != null) mProfileInfo.setText(text);
    }

    /** Reads a (possibly non-public, possibly inherited) String field without needing its visibility. */
    private static String readStringField(Object obj, String fieldName) {
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                Object v = f.get(obj);
                return (v instanceof String) ? (String) v : null;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    /** Finds the Minecraft version inside a launcher version id like "1.20.1-forge-47.4.5". */
    private static String detectMinecraftVersion(String versionId) {
        if (versionId == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?<![0-9.])1\\.\\d{1,2}(?:\\.\\d{1,2})?(?![0-9.])")
                .matcher(versionId);
        if (m.find()) return m.group();
        // NeoForge ids look like neoforge-21.1.172 (21.1 means Minecraft 1.21.1)
        java.util.regex.Matcher n = java.util.regex.Pattern
                .compile("neoforge-(\\d{2})\\.(\\d{1,2})")
                .matcher(versionId.toLowerCase(java.util.Locale.US));
        if (n.find()) {
            String minor = n.group(2);
            return "0".equals(minor) ? "1." + n.group(1) : "1." + n.group(1) + "." + minor;
        }
        return "";
    }

    /** Returns the index into LOADERS, or -1 when no mod loader is recognised. */
    private static int detectLoaderIndex(String versionId) {
        if (versionId == null) return -1;
        String v = versionId.toLowerCase(java.util.Locale.US);
        if (v.contains("neoforge")) return 2;
        if (v.contains("quilt")) return 3;
        if (v.contains("fabric")) return 0;
        if (v.contains("forge")) return 1;
        return -1;
    }

    private void autoDetectProfile() {
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) {
                    ui(() -> setProfileInfo("Se\u00e7ili profil yok."));
                    return;
                }
                final String versionId = readStringField(instance, "versionId");
                final String profileName = readStringField(instance, "name");
                final String mc = detectMinecraftVersion(versionId);
                final int loaderIdx = detectLoaderIndex(versionId);
                ui(() -> {
                    if (!mc.isEmpty()) mVersion.setText(mc);
                    if (loaderIdx >= 0) {
                        mLoaderIndex = loaderIdx;
                        styleChips();
                    }
                    String info = "Profil: " + (profileName == null ? "?" : profileName)
                            + "  \u00b7  S\u00fcr\u00fcm: " + (mc.isEmpty() ? "okunamad\u0131" : mc)
                            + "  \u00b7  Y\u00fckleyici: "
                            + (loaderIdx >= 0 ? LOADER_LABELS[loaderIdx] : "bulunamad\u0131");
                    if (mc.isEmpty() || loaderIdx < 0) {
                        info += "\nEksik olan\u0131 a\u015fa\u011f\u0131dan elle ayarla.";
                    }
                    setProfileInfo(info);
                    runAutoCheck();
                    if ("modrinth".equals(mSource) && "mod".equals(mContentType)) startSearch();
                });
            } catch (Exception e) {
                ui(() -> setProfileInfo("Profil okunamad\u0131, s\u00fcr\u00fcm\u00fc elle yaz."));
            }
        }).start();
    }

    // ---------- search ----------

    private void startSearch() {
        mPage = 0;
        runSearch();
    }

    private void updatePager(int count) {
        mHasNext = count >= PAGE_SIZE;
        if (mPageLabel != null) mPageLabel.setText("Sayfa " + (mPage + 1));
        if (mPrevButton != null) mPrevButton.setEnabled(mPage > 0);
        if (mNextButton != null) mNextButton.setEnabled(mHasNext);
    }

    private void runSearch() {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        final String query = mQuery.getText().toString().trim();
        final String version = cleanVersion(mVersion.getText().toString().trim());
        final String loader = LOADERS[mLoaderIndex];
        if ("curseforge".equals(mSource)) {
            startCurseForgeSearch(query, version, loader, mPage);
            return;
        }
        final String contentType = mContentType;
        mBusy = true;
        setWorking(true);
        setStatus("Aran\u0131yor...");
        new Thread(() -> {
            try {
                StringBuilder facets = new StringBuilder();
                if (!"mod".equals(contentType)) {
                    facets.append("[[\"project_type:" + contentType + "\"]");
                } else {
                    facets.append("[[\"project_type:mod\"],[\"categories:").append(loader).append("\"]");
                }
                if (!version.isEmpty()) {
                    facets.append(",[\"versions:").append(version).append("\"]");
                }
                facets.append("]");
                String url = API + "/search?query=" + URLEncoder.encode(query, "UTF-8")
                        + "&facets=" + URLEncoder.encode(facets.toString(), "UTF-8")
                        + "&limit=" + PAGE_SIZE + "&offset=" + (mPage * PAGE_SIZE)
                        + (query.isEmpty() ? "&index=downloads" : "");
                JSONObject json = new JSONObject(httpGet(url));
                final JSONArray hits = json.getJSONArray("hits");
                ui(() -> showResults(hits, version, loader));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    private void showResults(JSONArray hits, String version, String loader) {
        mResults.removeAllViews();
        updatePager(hits.length());
        if (hits.length() == 0) {
            setStatus("Sonu\u00e7 bulunamad\u0131. S\u00fcr\u00fcm\u00fc ve y\u00fckleyiciyi kontrol et.");
            return;
        }
        setStatus(hits.length() + " sonu\u00e7. \u0130ND\u0130R'e dokununca ba\u011f\u0131ml\u0131l\u0131klarla birlikte iner.");
        for (int i = 0; i < hits.length(); i++) {
            JSONObject h = hits.optJSONObject(i);
            if (h != null) addCard(h, version, !"mod".equals(mContentType) ? "" : loader);
        }
    }

    private void addCard(JSONObject h, final String version, final String loader) {
        addCardTo(mResults, h, version, loader);
    }

    private void addCardTo(final LinearLayout target, JSONObject h,
                           final String version, final String loader) {
        final String id = h.optString("project_id");
        final String name = h.optString("title");
        String author = h.optString("author");
        String desc = h.optString("description");
        long downloads = h.optLong("downloads", 0L);
        String iconUrl = h.optString("icon_url", "");

        LinearLayout card = new LinearLayout(requireContext());
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(rounded(COLOR_CARD, 14));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));

        // Icon
        ImageView icon = new ImageView(requireContext());
        icon.setBackground(rounded(COLOR_CHIP, 10));
        icon.setClipToOutline(true);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        loadIcon(icon, iconUrl);

        // Text column
        LinearLayout textCol = new LinearLayout(requireContext());
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameView = new TextView(requireContext());
        nameView.setText(name);
        nameView.setTextSize(16);
        nameView.setTextColor(Color.WHITE);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(nameView);

        TextView authorView = new TextView(requireContext());
        authorView.setText(author + "  \u00b7  " + formatCount(downloads) + " indirme");
        authorView.setTextSize(12);
        authorView.setTextColor(Color.parseColor(COLOR_GREEN));
        authorView.setSingleLine(true);
        authorView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(authorView);

        TextView descView = new TextView(requireContext());
        descView.setText(desc);
        descView.setTextSize(13);
        descView.setTextColor(Color.parseColor(COLOR_MUTED));
        descView.setMaxLines(2);
        descView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(descView);

        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(12);
        tp.rightMargin = dp(8);
        card.addView(textCol, tp);

        // Download button
        Button download = new Button(requireContext());
        download.setText("\u0130ND\u0130R");
        download.setTextSize(13);
        download.setTextColor(Color.parseColor(COLOR_GREEN_DARK_TEXT));
        download.setBackground(rounded(COLOR_GREEN, 20));
        download.setOnClickListener(v -> install(id, name, version, loader));
        card.addView(download, new LinearLayout.LayoutParams(dp(84), dp(40)));

        target.addView(card, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
    }

    private void loadIcon(final ImageView view, final String url) {
        if (url == null || url.isEmpty() || !isAllowedDownload(url)) return;
        Bitmap cached = mIconCache.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestProperty("User-Agent", USER_AGENT);
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                if (c.getResponseCode() != 200) return;
                try (InputStream in = c.getInputStream()) {
                    final Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp != null) {
                        mIconCache.put(url, bmp);
                        ui(() -> view.setImageBitmap(bmp));
                    }
                }
            } catch (Exception ignored) {
                // Icons are optional, ignore failures
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    // ---------- install ----------

    private void install(final String projectId, final String name,
                         final String version, final String loader) {
        if ("curseforge".equals(mSource)) {
            installCurseForge(projectId, name, version, loader);
            return;
        }
        if (version.isEmpty()) {
            setStatus("\u00d6nce Minecraft s\u00fcr\u00fcm\u00fcn\u00fc yaz (\u00f6rn. 1.20.1).");
            return;
        }
        setStatus(name + " i\u00e7in s\u00fcr\u00fcmler al\u0131n\u0131yor...");
        new Thread(() -> {
            try {
                final JSONArray versions = fetchVersions(projectId, version, loader);
                final Set<String> installedNames = installedFileNames();
                ui(() -> {
                    if (versions.length() == 0) {
                        setStatus("Bu s\u00fcr\u00fcm ve y\u00fckleyici i\u00e7in dosya yok.");
                    } else {
                        showVersionPicker(projectId, name, versions, version, loader, installedNames, false);
                    }
                });
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    /** Version picker, drawn as an in-app sheet with the same card style as the menu. */
    private void showVersionPicker(final String projectId, final String title,
                                   final JSONArray versions, final String mc, final String loader,
                                   final Set<String> installedNames, final boolean onlyStable) {
        LinearLayout sheet = newSheet(title + "  \u00b7  s\u00fcr\u00fc se\u00e7");

        LinearLayout chipRow = new LinearLayout(requireContext());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView allChip = chip("T\u00fcm s\u00fcr\u00fcmler", !onlyStable);
        allChip.setOnClickListener(v -> {
            if (onlyStable) showVersionPicker(projectId, title, versions, mc, loader, installedNames, false);
        });
        TextView stableChip = chip("Sadece kararl\u0131", onlyStable);
        stableChip.setOnClickListener(v -> {
            if (!onlyStable) showVersionPicker(projectId, title, versions, mc, loader, installedNames, true);
        });
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipParams.rightMargin = dp(8);
        chipRow.addView(allChip, chipParams);
        chipRow.addView(stableChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(chipRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4));

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout list = new LinearLayout(requireContext());
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int shownCount = 0;
        for (int i = 0; i < versions.length(); i++) {
            JSONObject v = versions.optJSONObject(i);
            if (v == null) continue;
            if (onlyStable && !"release".equals(v.optString("version_type"))) continue;
            final JSONObject chosen = v;
            String number = v.optString("version_number", "?");
            String dateStr = v.optString("date_published", "");
            if (dateStr.length() >= 10) dateStr = dateStr.substring(0, 10);
            StringBuilder sub = new StringBuilder(typeLabel(v.optString("version_type")));
            if (!dateStr.isEmpty()) sub.append("  \u00b7  ").append(dateStr);
            if (shownCount == 0) sub.append("  \u00b7  en yeni");
            boolean installed = installedNames.contains(primaryFileName(v));
            if (installed) sub.append("  \u00b7  \u2713 y\u00fckl\u00fc");
            list.addView(row(number, sub.toString(),
                    installed ? "EKLE" : "SE\u00c7", COLOR_GREEN, COLOR_GREEN_DARK_TEXT, () -> {
                        enqueue(new QueueItem(projectId,
                                title + " " + chosen.optString("version_number", ""),
                                chosen.toString(), mc, loader, folderForContent()));
                        closeSheet();
                    }), lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8));
            shownCount++;
        }
        if (shownCount == 0) {
            list.addView(infoCard(onlyStable ? "Kararl\u0131 s\u00fcr\u00fcm yok."
                    : "Bu s\u00fcr\u00fcm i\u00e7in dosya yok."),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        }

        sheet.addView(sheetButton("GALERİ", COLOR_CHIP, "#FFFFFF",
                () -> showGallery(projectId, title)),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        sheet.addView(sheetButton("BENZER MODLAR", COLOR_CHIP, "#FFFFFF",
                () -> showSimilar(projectId, title, mc, loader)),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    private static String typeLabel(String type) {
        if ("release".equals(type)) return "Kararl\u0131";
        if ("beta".equals(type)) return "Beta";
        if ("alpha".equals(type)) return "Alfa";
        return (type == null || type.isEmpty()) ? "?" : type;
    }

    /** Same file choice as the installer: the primary file, or the first one. */
    private static String primaryFileName(JSONObject v) {
        JSONArray files = v.optJSONArray("files");
        if (files == null || files.length() == 0) return "";
        JSONObject file = files.optJSONObject(0);
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f != null && f.optBoolean("primary", false)) {
                file = f;
                break;
            }
        }
        if (file == null) return "";
        return file.optString("filename", "").replace("/", "_").replace("\\", "_");
    }

    /** File names currently in the selected profile's mods folder. */
    private static Set<String> installedFileNames() throws Exception {
        Set<String> names = new HashSet<>();
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null) return names;
        File[] files = new File(instance.getGameDirectory(), "mods").listFiles();
        if (files != null) {
            for (File f : files) {
                names.add(f.getName());
                names.add(f.getName().replace(".disabled", ""));
            }
        }
        return names;
    }

    // ---------- queue ----------

    private static final class QueueItem {
        final String projectId;
        final String title;
        final String versionJson;
        final String mc;
        final String loader;
        final String folder;

        QueueItem(String projectId, String title, String versionJson, String mc, String loader) {
            this(projectId, title, versionJson, mc, loader, "mods");
        }

        QueueItem(String projectId, String title, String versionJson, String mc, String loader,
                  String folder) {
            this.projectId = projectId;
            this.title = title;
            this.versionJson = versionJson;
            this.mc = mc;
            this.loader = loader;
            this.folder = folder;
        }
    }

    /** Where files of the current content type go, inside the game folder. */
    private String folderForContent() {
        if ("resourcepack".equals(mContentType)) return "resourcepacks";
        if ("shader".equals(mContentType)) return "shaderpacks";
        return "mods";
    }

    private void enqueue(QueueItem item) {
        int size;
        boolean replaced = false;
        synchronized (mQueue) {
            java.util.Iterator<QueueItem> it = mQueue.iterator();
            while (it.hasNext()) {
                if (it.next().projectId.equals(item.projectId)) {
                    it.remove();
                    replaced = true;
                }
            }
            mQueue.add(item);
            size = mQueue.size();
        }
        setStatus((replaced ? "S\u00fcr\u00fcm g\u00fcncellendi: " : "Kuyru\u011fa eklendi: ")
                + item.title + " (s\u0131rada " + size + ")");
        updateQueueButton();
        startWorkerIfIdle();
    }

    private void updateQueueButton() {
        int n;
        synchronized (mQueue) {
            n = mQueue.size();
        }
        final int count = n;
        ui(() -> {
            if (mQueueButton != null) mQueueButton.setText("KUYRUK (" + count + ")");
        });
    }

    private void logFinished(String line) {
        synchronized (mFinished) {
            mFinished.add(0, line);
            while (mFinished.size() > 50) mFinished.remove(mFinished.size() - 1);
        }
    }

    private void startWorkerIfIdle() {
        synchronized (mQueue) {
            if (mWorkerRunning || mQueue.isEmpty()) return;
            mWorkerRunning = true;
            mBusy = true;
        }
        ui(() -> setWorking(true));
        new Thread(this::runQueue).start();
    }

    /** Processes queued items one by one until the queue is empty. */
    private void runQueue() {
        int ok = 0;
        int failed = 0;
        try {
            Instance instance = Instances.loadSelectedInstance();
            if (instance == null) throw new Exception("Se\u00e7ili profil yok");
            File modsDir = new File(instance.getGameDirectory(), "mods");
            if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
                throw new Exception("mods klas\u00f6r\u00fc olu\u015fturulamad\u0131");
            }
            while (true) {
                QueueItem next;
                synchronized (mQueue) {
                    next = mQueue.poll();
                    if (next == null) {
                        mWorkerRunning = false;
                        break;
                    }
                }
                updateQueueButton();
                final QueueItem item = next;
                ui(() -> setStatus("\u0130ndiriliyor: " + item.title));
                try {
                    int count = installQueueItem(item, modsDir);
                    ok++;
                    logFinished("\u2713 " + item.title + " \u2014 " + count + " dosya");
                    final String doneMsg = "Bitti: " + item.title + " (" + count + " dosya)";
                    ui(() -> setStatus(doneMsg));
                } catch (Exception e) {
                    failed++;
                    logFinished("\u2717 " + item.title + " \u2014 " + e.getMessage());
                    final String msg = "Hata (" + item.title + "): " + e.getMessage();
                    ui(() -> setStatus(msg));
                }
                updateQueueButton();
            }
            final String summary = "Kuyruk bitti: " + ok + " ba\u015far\u0131l\u0131, "
                    + failed + " hatal\u0131.";
            ui(() -> setStatus(summary));
        } catch (Exception e) {
            synchronized (mQueue) {
                mWorkerRunning = false;
            }
            final String msg = "Hata: " + e.getMessage();
            ui(() -> setStatus(msg));
        } finally {
            synchronized (mQueue) {
                if (!mWorkerRunning) mBusy = false;
            }
            ui(() -> setWorking(false));
            updateQueueButton();
            runAutoCheck();
            autoSaveModSet();
        }
    }

    private int installQueueItem(QueueItem item, File modsDir) throws Exception {
        JSONObject chosen = new JSONObject(item.versionJson);
        File target = modsDir;
        if (!"mods".equals(item.folder)) {
            target = new File(modsDir.getParentFile(), item.folder);
            if (!target.isDirectory() && !target.mkdirs()) {
                throw new Exception(item.folder + " klas\u00f6r\u00fc olu\u015fturulamad\u0131");
            }
        }
        return installVersion(item.projectId, chosen, item.mc, item.loader,
                target, new HashSet<String>(), 0);
    }

    private void showQueue() {
        showQueueSheet(false);
    }

    private void showQueueSheet(final boolean historyTab) {
        LinearLayout sheet = newSheet(historyTab ? "Ge\u00e7mi\u015f" : "\u0130\u015f kuyru\u011fu");

        LinearLayout chipRow = new LinearLayout(requireContext());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView queueChip = chip("Kuyruk", !historyTab);
        queueChip.setOnClickListener(v -> {
            if (historyTab) showQueueSheet(false);
        });
        TextView historyChip = chip("Ge\u00e7mi\u015f", historyTab);
        historyChip.setOnClickListener(v -> {
            if (!historyTab) showQueueSheet(true);
        });
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipParams.rightMargin = dp(8);
        chipRow.addView(queueChip, chipParams);
        chipRow.addView(historyChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(chipRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4));

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout list = new LinearLayout(requireContext());
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final LinearLayout.LayoutParams cardParams = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8);

        if (!historyTab) {
            final List<QueueItem> snapshot = new ArrayList<>();
            synchronized (mQueue) {
                snapshot.addAll(mQueue);
            }
            if (snapshot.isEmpty()) {
                list.addView(infoCard("Kuyruk bo\u015f. Bir modun \u0130ND\u0130R'ine basarak s\u00fcr\u00fcm se\u00e7."),
                        cardParams);
            }
            for (int i = 0; i < snapshot.size(); i++) {
                final QueueItem item = snapshot.get(i);
                list.addView(row(item.title, "S\u0131rada " + (i + 1),
                        "S\u0130L", "#8C2F2F", "#FFFFFF", () -> {
                            boolean removed;
                            synchronized (mQueue) {
                                removed = mQueue.remove(item);
                            }
                            updateQueueButton();
                            setStatus(removed
                                    ? "Kuyruktan \u00e7\u0131kar\u0131ld\u0131: " + item.title
                                    : "Bu i\u015f zaten ba\u015flad\u0131.");
                            showQueueSheet(false);
                        }), cardParams);
            }
            if (!snapshot.isEmpty()) {
                sheet.addView(sheetButton("HEPS\u0130N\u0130 TEM\u0130ZLE", "#8C2F2F", "#FFFFFF", () -> {
                    synchronized (mQueue) {
                        mQueue.clear();
                    }
                    updateQueueButton();
                    setStatus("Bekleyen i\u015fler temizlendi. \u00c7al\u0131\u015fan i\u015f tamamlanacak.");
                    showQueueSheet(false);
                }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
            }
        } else {
            final List<String> lines = new ArrayList<>();
            synchronized (mFinished) {
                lines.addAll(mFinished);
            }
            if (lines.isEmpty()) {
                list.addView(infoCard("Hen\u00fcz bir \u015fey indirilmedi."), cardParams);
            }
            for (String line : lines) {
                list.addView(infoCard(line), cardParams);
            }
            if (!lines.isEmpty()) {
                sheet.addView(sheetButton("TEM\u0130ZLE", COLOR_CHIP, "#FFFFFF", () -> {
                    synchronized (mFinished) {
                        mFinished.clear();
                    }
                    setStatus("Ge\u00e7mi\u015f temizlendi.");
                    showQueueSheet(true);
                }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
            }
        }

        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    // ---------- sheet and card helpers (same look as the menu) ----------

    private LinearLayout newSheet(String titleText) {
        LinearLayout sheet = new LinearLayout(requireContext());
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        float r = dp(22);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(0xD9, 0x1E, 0x1E, 0x1E));
        bg.setStroke(dp(1), Color.argb(0x59, 255, 255, 255));
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(16));

        View handle = new View(requireContext());
        handle.setBackground(rounded("#4A4A4A", 3));
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(handle, handleParams);

        TextView heading = new TextView(requireContext());
        heading.setText(titleText);
        heading.setTextSize(18);
        heading.setTextColor(Color.WHITE);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        heading.setPadding(0, dp(12), 0, dp(8));
        sheet.addView(heading, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        return sheet;
    }

    private void showToolsSheet() {
        LinearLayout sheet = newSheet("Araçlar");
        sheet.addView(sheetButton("DOSYADAN MOD EKLE", COLOR_CHIP, COLOR_GREEN, () -> {
            closeSheet();
            mPickJar.launch(new String[]{"*/*"});
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        sheet.addView(sheetButton("PAKETTEN MOD AKTAR", COLOR_CHIP, COLOR_GREEN, () -> {
            closeSheet();
            importFromClipboardOrFile();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        sheet.addView(sheetButton("PAKETLE", COLOR_CHIP, COLOR_GREEN, () -> {
            closeSheet();
            exportModSet();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        sheet.addView(sheetButton("SON \u00c7\u00d6KME RAPORU", COLOR_CHIP, COLOR_GREEN, () -> {
            closeSheet();
            showCrashReport();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        openSheet(sheet);
    }

    /** Looks at the newest GitHub release (pre-releases included) and shows a banner if it differs. */
    private void checkForAppUpdate() {
        new Thread(() -> {
            try {
                JSONArray releases = new JSONArray(httpGet(RELEASES_API));
                if (releases.length() == 0) return;
                final String latest = releases.getJSONObject(0)
                        .optString("tag_name", "").replaceFirst("^v", "");
                if (latest.isEmpty() || latest.equals(APP_VERSION)) return;
                ui(() -> {
                    if (mUpdateBanner == null) return;
                    mUpdateBanner.setText("Yeni s\u00fcr\u00fcm var: " + latest
                            + " (sende " + APP_VERSION + ")\n\u0130ndirmek i\u00e7in dokun.");
                    mUpdateBanner.setOnClickListener(v -> startActivity(
                            new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE))));
                    mUpdateBanner.setVisibility(View.VISIBLE);
                });
            } catch (Exception ignored) {
                // no network or GitHub is down: just no banner
            }
        }).start();
    }

    /** Reads the newest crash report of the selected profile and explains it in plain words. */
    private void showCrashReport() {
        setStatus("\u00c7\u00f6kme raporu aran\u0131yor...");
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                File dir = new File(instance.getGameDirectory(), "crash-reports");
                File[] files = dir.listFiles((d, n) -> n.endsWith(".txt"));
                if (files == null || files.length == 0) {
                    ui(() -> setStatus("Hen\u00fcz bir \u00e7\u00f6kme raporu yok."));
                    return;
                }
                File newest = files[0];
                for (File f : files) {
                    if (f.lastModified() > newest.lastModified()) newest = f;
                }
                final File report = newest;
                final String text = readTextLimited(report, 300000);
                final String summary = summarizeCrash(text);
                ui(() -> showCrashSheet(report.getName(), summary, text));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    private static String readTextLimited(File f, int max) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while (total < max && (n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
            return out.toString("UTF-8");
        }
    }

    /** Pulls the description, the exception, suspected mods and a plain advice out of a crash report. */
    private static String summarizeCrash(String text) {
        String desc = "";
        String exc = "";
        StringBuilder mods = new StringBuilder();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (desc.isEmpty() && t.startsWith("Description:")) {
                desc = t.substring("Description:".length()).trim();
            }
            if (exc.isEmpty() && t.matches(".*[A-Za-z.$]+(Exception|Error)\\b.*")) {
                exc = t;
            }
            if ((t.contains("Suspected Mod") || t.contains("Mod File:")) && mods.length() < 600) {
                mods.append(t).append("\n");
            }
        }
        String all = desc + " " + exc;
        String advice;
        if (all.contains("OutOfMemoryError")) {
            advice = "Bellek yetersiz kalm\u0131\u015f. RAM ayar\u0131n\u0131 art\u0131r ya da a\u011f\u0131r modlar\u0131 kald\u0131r.";
        } else if (all.contains("Mixin")) {
            advice = "\u0130ki mod birbirine \u00e7ak\u0131\u015f\u0131yor olabilir. \u015e\u00fcpheli modu kapat\u0131p dene.";
        } else if (all.contains("NoSuchMethodError") || all.contains("NoClassDefFoundError")
                || all.contains("ClassNotFoundException")) {
            advice = "Mod s\u00fcr\u00fcmleri uyumsuz olabilir. Modlar\u0131 ayn\u0131 Minecraft s\u00fcr\u00fcm\u00fcne g\u00f6re g\u00fcncelle.";
        } else if (all.contains("Duplicate")) {
            advice = "Ayn\u0131 mod iki kez y\u00fcklenmi\u015f olabilir.";
        } else {
            advice = "A\u015fa\u011f\u0131daki hata bilgisine bak, sebebi genelde orada yaz\u0131yor.";
        }
        StringBuilder out = new StringBuilder();
        if (!desc.isEmpty()) out.append("Ne oldu: ").append(desc).append("\n\n");
        if (!exc.isEmpty()) out.append("Hata: ").append(exc).append("\n\n");
        out.append("\u00d6neri: ").append(advice).append("\n");
        if (mods.length() > 0) out.append("\n\u015e\u00fcpheli mod(lar):\n").append(mods);
        return out.toString();
    }

    private void showCrashSheet(String fileName, String summary, String raw) {
        LinearLayout sheet = newSheet("Son \u00e7\u00f6kme raporu");

        TextView info = new TextView(requireContext());
        info.setText(summary);
        info.setTextColor(Color.WHITE);
        info.setTextSize(14);
        sheet.addView(info, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        TextView file = new TextView(requireContext());
        file.setText("Dosya: " + fileName);
        file.setTextColor(Color.parseColor(COLOR_MUTED));
        file.setTextSize(12);
        sheet.addView(file, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        ScrollView rawScroll = new ScrollView(requireContext());
        TextView rawView = new TextView(requireContext());
        rawView.setText(raw.length() > 12000 ? raw.substring(0, 12000) + "\n..." : raw);
        rawView.setTextColor(Color.parseColor(COLOR_MUTED));
        rawView.setTextSize(11);
        rawView.setTypeface(android.graphics.Typeface.MONOSPACE);
        rawScroll.addView(rawView);
        sheet.addView(rawScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(260), 8));

        sheet.addView(sheetButton("PANOYA KOPYALA", COLOR_CHIP, COLOR_GREEN, () -> {
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("\u00c7\u00f6kme raporu", raw));
            setStatus("Rapor panoya kopyaland\u0131.");
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, COLOR_MUTED, () -> closeSheet()),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));

        openSheet(sheet);
    }

    private void openSheet(LinearLayout sheet) {
        closeSheet();
        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setBackgroundColor(Color.parseColor("#99000000"));
        overlay.setOnClickListener(v -> closeSheet());
        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
        overlay.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM));
        ViewGroup host = (ViewGroup) requireActivity().findViewById(android.R.id.content);
        host.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mOverlay = overlay;
    }

    private void closeSheet() {
        if (mOverlay != null) {
            ViewGroup parent = (ViewGroup) mOverlay.getParent();
            if (parent != null) parent.removeView(mOverlay);
            mOverlay = null;
        }
    }

    @Override
    public void onDestroyView() {
        closeSheet();
        super.onDestroyView();
    }

    private TextView chip(String text, boolean selected) {
        TextView c = new TextView(requireContext());
        c.setText(text);
        c.setTextSize(13);
        c.setPadding(dp(14), dp(7), dp(14), dp(7));
        c.setBackground(rounded(selected ? COLOR_GREEN : COLOR_CHIP, 20));
        c.setTextColor(Color.parseColor(selected ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        return c;
    }

    private TextView infoCard(String text) {
        TextView t = new TextView(requireContext());
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(Color.parseColor(COLOR_MUTED));
        t.setBackground(rounded(COLOR_CARD, 14));
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        return t;
    }

    private Button sheetButton(String text, String bg, String fg, Runnable onClick) {
        Button b = new Button(requireContext());
        b.setText(iconLabel(text));
        b.setTextSize(13);
        b.setTextColor(Color.parseColor(fg));
        b.setBackground(rounded(bg, 20));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** A menu-style card: title, subtitle, and one rounded action button on the right. */
    private LinearLayout row(String title, String subtitle, String actionText,
                             String actionBg, String actionFg, Runnable onAction) {
        LinearLayout card = new LinearLayout(requireContext());
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(rounded(COLOR_CARD, 14));
        card.setPadding(dp(14), dp(12), dp(12), dp(12));

        LinearLayout textCol = new LinearLayout(requireContext());
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(requireContext());
        titleView.setText(title);
        titleView.setTextSize(16);
        titleView.setTextColor(Color.WHITE);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(titleView);

        TextView subView = new TextView(requireContext());
        subView.setText(subtitle);
        subView.setTextSize(12);
        subView.setTextColor(Color.parseColor(COLOR_MUTED));
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(subView);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.rightMargin = dp(8);
        card.addView(textCol, textParams);

        Button action = sheetButton(actionText, actionBg, actionFg, onAction);
        action.setTextSize(12);
        card.addView(action, new LinearLayout.LayoutParams(dp(84), dp(40)));
        return card;
    }

    // ---------- version based install ----------

    private static JSONArray fetchVersions(String projectId, String version, String loader)
            throws Exception {
        String url = API + "/project/" + URLEncoder.encode(projectId, "UTF-8") + "/version"
                + (loader.isEmpty() ? "?" : "?loaders=" + URLEncoder.encode("[\"" + loader + "\"]", "UTF-8") + "&")
                + "game_versions=" + URLEncoder.encode("[\"" + version + "\"]", "UTF-8");
        return new JSONArray(httpGet(url));
    }

    /** Installs the newest compatible version of a project (used for required dependencies). */
    private int installProject(String projectId, String version, String loader, File modsDir,
                               Set<String> done, int depth) throws Exception {
        if (depth > 8 || done.contains(projectId)) return 0;
        JSONArray versions = fetchVersions(projectId, version, loader);
        if (versions.length() == 0) {
            if (depth == 0) throw new Exception("Bu s\u00fcr\u00fcm ve y\u00fckleyici i\u00e7in uygun dosya yok");
            return 0;
        }
        return installVersion(projectId, versions.getJSONObject(0), version, loader,
                modsDir, done, depth);
    }

    /** Downloads one specific version's file and then its required dependencies. */
    private int installVersion(String projectId, JSONObject chosen, String version, String loader,
                               File modsDir, Set<String> done, int depth) throws Exception {
        if (depth > 8 || !done.add(projectId)) return 0;

        JSONArray files = chosen.getJSONArray("files");
        if (files.length() == 0) return 0;
        JSONObject file = files.getJSONObject(0);
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            if (f.optBoolean("primary", false)) {
                file = f;
                break;
            }
        }

        final String fileName = file.getString("filename").replace("/", "_").replace("\\", "_");
        String fileUrl = file.getString("url");
        if (!isAllowedDownload(fileUrl)) throw new Exception("Beklenmeyen indirme adresi");

        File dest = new File(modsDir, fileName);
        if (!dest.getCanonicalPath().startsWith(modsDir.getCanonicalPath())) {
            throw new Exception("Ge\u00e7ersiz dosya ad\u0131");
        }

        int count = 0;
        if (!dest.exists()) {
            ui(() -> setStatus("\u0130ndiriliyor: " + fileName));
            download(fileUrl, dest);
            count++;
        }

        JSONArray deps = chosen.optJSONArray("dependencies");
        if (deps != null) {
            for (int i = 0; i < deps.length(); i++) {
                JSONObject d = deps.getJSONObject(i);
                if ("required".equals(d.optString("dependency_type")) && !d.isNull("project_id")) {
                    if ("curseforge".equals(chosen.optString("source"))) {
                        count += installCfProject(d.getString("project_id"), version, loader,
                                modsDir, done, depth + 1);
                    } else {
                        count += installProject(d.getString("project_id"), version, loader,
                                modsDir, done, depth + 1);
                    }
                }
            }
        }
        return count;
    }

    // ---------- installed mods ----------

    private void showInstalled() {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        mBusy = true;
        setWorking(true);
        setStatus("Y\u00fckl\u00fc modlar okunuyor...");
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                File modsDir = new File(instance.getGameDirectory(), "mods");
                File[] jars = modsDir.listFiles((dir, name) ->
                        name.endsWith(".jar") || name.endsWith(".jar.disabled"));
                final List<File> list = new ArrayList<>();
                if (jars != null) {
                    Arrays.sort(jars, (x, y) -> x.getName().compareToIgnoreCase(y.getName()));
                    list.addAll(Arrays.asList(jars));
                }
                ui(() -> renderInstalled(list));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    private void renderInstalled(List<File> list) {
        mResults.removeAllViews();
        if (list.isEmpty()) {
            setStatus("mods klas\u00f6r\u00fcnde mod yok.");
            return;
        }
        long total = 0L;
        for (File f : list) total += f.length();
        setStatus(list.size() + " y\u00fckl\u00fc mod, toplam " + formatSize(total)
                + ". Silmek i\u00e7in S\u0130L'e dokun.");
        for (File f : list) addInstalledRow(f);
    }

    private void addInstalledRow(final File file) {
        final boolean enabled = file.getName().endsWith(".jar");
        final LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rounded(COLOR_CARD, 14));
        row.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout textCol = new LinearLayout(requireContext());
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameView = new TextView(requireContext());
        nameView.setText(file.getName());
        nameView.setTextSize(14);
        nameView.setTextColor(enabled ? Color.WHITE : Color.parseColor(COLOR_MUTED));
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(nameView);

        TextView sizeView = new TextView(requireContext());
        sizeView.setText(formatSize(file.length()) + (enabled ? "" : "  \u00b7  kapal\u0131"));
        sizeView.setTextSize(12);
        sizeView.setTextColor(Color.parseColor(COLOR_MUTED));
        textCol.addView(sizeView);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.rightMargin = dp(8);
        row.addView(textCol, textParams);

        Button toggle = new Button(requireContext());
        toggle.setText(enabled ? "KAPAT" : "A\u00c7");
        toggle.setTextSize(12);
        toggle.setTextColor(Color.parseColor(enabled ? "#FFFFFF" : COLOR_GREEN_DARK_TEXT));
        toggle.setBackground(rounded(enabled ? COLOR_CHIP : COLOR_GREEN, 20));
        toggle.setOnClickListener(v -> toggleMod(file));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(72), dp(40));
        toggleParams.rightMargin = dp(6);
        row.addView(toggle, toggleParams);

        Button delete = new Button(requireContext());
        delete.setText("S\u0130L");
        delete.setTextSize(13);
        delete.setTextColor(Color.WHITE);
        delete.setBackground(rounded("#8C2F2F", 20));
        delete.setOnClickListener(v -> confirmDelete(file, row));
        row.addView(delete, new LinearLayout.LayoutParams(dp(72), dp(40)));

        mResults.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
    }

    /**
     * Turns a mod on or off by renaming it. A disabled mod gets a ".disabled" suffix,
     * and Minecraft only loads files ending in ".jar", so it is ignored.
     */
    private void toggleMod(final File file) {
        final boolean enabled = file.getName().endsWith(".jar");
        final String base = enabled
                ? file.getName()
                : file.getName().substring(0, file.getName().length() - ".disabled".length());
        final File target = enabled
                ? new File(file.getParentFile(), base + ".disabled")
                : new File(file.getParentFile(), base);
        if (target.exists()) {
            setStatus("Bu isimde bir dosya zaten var: " + target.getName());
            return;
        }
        if (file.renameTo(target)) {
            setStatus((enabled ? "Kapat\u0131ld\u0131: " : "A\u00e7\u0131ld\u0131: ") + base);
            runAutoCheck();
            autoSaveModSet();
            showInstalled();
        } else {
            setStatus("De\u011fi\u015ftirilemedi: " + file.getName());
        }
    }

    private void confirmDelete(final File file, final View row) {
        new android.app.AlertDialog.Builder(requireContext())
                .setTitle("Modu sil")
                .setMessage(file.getName() + " silinsin mi?\n\n"
                        + "Ba\u015fka modlar buna ba\u011fl\u0131 olabilir, silersen oyun a\u00e7\u0131lmayabilir.")
                .setPositiveButton("Sil", (d, w) -> {
                    if (file.delete()) {
                        mResults.removeView(row);
                        runAutoCheck();
                        autoSaveModSet();
                        setStatus(file.getName() + " silindi.");
                    } else {
                        setStatus("Silinemedi: " + file.getName());
                    }
                })
                .setNegativeButton("Vazge\u00e7", null)
                .show();
    }

    // ---------- import a jar from storage ----------

    private static String displayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {
            // fall through, caller handles null
        }
        return null;
    }

    private void importJar(final Uri uri) {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        final Context ctx = requireContext();
        mBusy = true;
        setWorking(true);
        setStatus("Mod i\u00e7e aktar\u0131l\u0131yor...");
        new Thread(() -> {
            try {
                String rawName = displayName(ctx, uri);
                if (rawName == null || !rawName.toLowerCase(java.util.Locale.US).endsWith(".jar")) {
                    throw new Exception("Sadece .jar dosyas\u0131 se\u00e7ebilirsin");
                }
                final String name = rawName.replace("/", "_").replace("\\", "_");

                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                File modsDir = new File(instance.getGameDirectory(), "mods");
                if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
                    throw new Exception("mods klas\u00f6r\u00fc olu\u015fturulamad\u0131");
                }
                File dest = new File(modsDir, name);
                if (dest.exists()) throw new Exception(name + " zaten mods klas\u00f6r\u00fcnde");

                File tmp = new File(modsDir, name + ".part");
                try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("Dosya a\u00e7\u0131lamad\u0131");
                    int b1 = in.read();
                    int b2 = in.read();
                    // a .jar is a zip archive, so it must start with "PK"
                    if (b1 != 'P' || b2 != 'K') throw new Exception("Ge\u00e7erli bir jar de\u011fil");
                    try (OutputStream out = new FileOutputStream(tmp)) {
                        out.write(b1);
                        out.write(b2);
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                } catch (Exception e) {
                    tmp.delete();
                    throw e;
                }
                if (!tmp.renameTo(dest)) {
                    tmp.delete();
                    throw new Exception("Dosya kaydedilemedi");
                }
                ui(() -> setStatus("\u0130\u00e7e aktar\u0131ld\u0131: " + name));
                runAutoCheck();
                autoSaveModSet();
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    // ---------- compatibility check ----------

    private void checkCompatibility() {
        runCompatibilityCheck(false);
    }

    /** Runs the check in the background without blocking anything, then refreshes the banner. */
    private void runAutoCheck() {
        ui(() -> runCompatibilityCheck(true));
    }

    /**
     * silent = true: automatic check, only updates the banner.
     * silent = false: manual check, shows status and opens the result sheet.
     * Must be called on the UI thread (it reads the version and loader fields).
     */
    private void runCompatibilityCheck(final boolean silent) {
        if (!silent) {
            if (mBusy) {
                setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
                return;
            }
            mBusy = true;
            setWorking(true);
            setStatus("Modlar kontrol ediliyor...");
        }
        final String version = cleanVersion(mVersion.getText().toString().trim());
        final String loader = LOADERS[mLoaderIndex];
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                File modsDir = new File(instance.getGameDirectory(), "mods");
                File[] jars = modsDir.listFiles((dir, fname) -> fname.endsWith(".jar"));
                if (jars == null || jars.length == 0) {
                    throw new Exception("mods klas\u00f6r\u00fcnde .jar yok");
                }

                // 1) identify installed jars on Modrinth by hash
                Map<String, File> byHash = new HashMap<>();
                JSONArray hashArray = new JSONArray();
                for (File jar : jars) {
                    String h = sha1(jar);
                    byHash.put(h, jar);
                    hashArray.put(h);
                }
                JSONObject body = new JSONObject();
                body.put("hashes", hashArray);
                body.put("algorithm", "sha1");
                JSONObject found = new JSONObject(httpPost(API + "/version_files", body.toString()));

                Map<String, String> installedProjects = new HashMap<>(); // project id -> file name
                List<JSONObject> versions = new ArrayList<>();
                int unknownCount = 0;
                for (Map.Entry<String, File> e : byHash.entrySet()) {
                    JSONObject v = found.optJSONObject(e.getKey());
                    if (v == null) {
                        unknownCount++;
                        continue;
                    }
                    installedProjects.put(v.optString("project_id"), e.getValue().getName());
                    versions.add(v);
                }

                // 2) look at what each installed mod says about the others
                Set<String> conflicts = new LinkedHashSet<>();
                Map<String, String> missing = new LinkedHashMap<>(); // missing project id -> asked by
                for (JSONObject v : versions) {
                    String owner = installedProjects.get(v.optString("project_id"));
                    JSONArray deps = v.optJSONArray("dependencies");
                    if (deps == null) continue;
                    for (int i = 0; i < deps.length(); i++) {
                        JSONObject d = deps.getJSONObject(i);
                        if (d.isNull("project_id")) continue;
                        String pid = d.getString("project_id");
                        String type = d.optString("dependency_type");
                        if ("incompatible".equals(type) && installedProjects.containsKey(pid)) {
                            conflicts.add(owner + "  \u2194  " + installedProjects.get(pid));
                        } else if ("required".equals(type) && !installedProjects.containsKey(pid)) {
                            missing.put(pid, owner);
                        }
                    }
                }

                // 3) readable names for the missing mods
                Map<String, String> titles = new HashMap<>();
                if (!missing.isEmpty()) {
                    JSONArray ids = new JSONArray(missing.keySet());
                    String url = API + "/projects?ids=" + URLEncoder.encode(ids.toString(), "UTF-8");
                    JSONArray projects = new JSONArray(httpGet(url));
                    for (int i = 0; i < projects.length(); i++) {
                        JSONObject p = projects.getJSONObject(i);
                        titles.put(p.optString("id"), p.optString("title", p.optString("id")));
                    }
                }

                final List<String> conflictList = new ArrayList<>(conflicts);
                final Map<String, String> missingList = missing;
                final Map<String, String> titleMap = titles;
                final int unknown = unknownCount;
                ui(() -> {
                    mLastConflicts = conflictList;
                    mLastMissing = missingList;
                    mLastTitles = titleMap;
                    mLastUnknown = unknown;
                    mLastVersion = version;
                    mLastLoader = loader;
                    updateBanner();
                    if (!silent) {
                        showCompatibilitySheet(conflictList, missingList, titleMap, unknown,
                                version, loader);
                    }
                });
            } catch (Exception e) {
                if (silent) {
                    ui(() -> {
                        mLastConflicts = new ArrayList<>();
                        mLastMissing = new LinkedHashMap<>();
                        updateBanner();
                    });
                } else {
                    final String msg = "Hata: " + e.getMessage();
                    ui(() -> setStatus(msg));
                }
            } finally {
                if (!silent) {
                    mBusy = false;
                    ui(() -> setWorking(false));
                }
            }
        }).start();
    }

    private void updateBanner() {
        if (mIssueBanner == null) return;
        int c = mLastConflicts.size();
        int m = mLastMissing.size();
        if (c + m == 0) {
            mIssueBanner.setVisibility(View.GONE);
            return;
        }
        mIssueBanner.setText("\u26a0  " + c + " \u00e7ak\u0131\u015fma, " + m
                + " eksik ba\u011f\u0131ml\u0131l\u0131k bulundu. G\u00f6rmek i\u00e7in dokun.");
        mIssueBanner.setVisibility(View.VISIBLE);
    }

    private void showCompatibilitySheet(final List<String> conflicts, final Map<String, String> missing,
                                        final Map<String, String> titles, final int unknownCount,
                                        final String version, final String loader) {
        LinearLayout sheet = newSheet("Uyumluluk kontrol\u00fc");
        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout list = new LinearLayout(requireContext());
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final LinearLayout.LayoutParams cardParams = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8);

        if (conflicts.isEmpty() && missing.isEmpty()) {
            setStatus("Kontrol bitti: sorun bulunmad\u0131.");
            list.addView(infoCard("\u2713 Sorun bulunmad\u0131. Kurulu modlar birbiriyle uyumlu g\u00f6r\u00fcn\u00fcyor."),
                    cardParams);
        } else {
            setStatus("Kontrol bitti: " + conflicts.size() + " \u00e7ak\u0131\u015fma, "
                    + missing.size() + " eksik ba\u011f\u0131ml\u0131l\u0131k.");
        }

        for (String c : conflicts) {
            list.addView(infoCard("\u2717 \u00c7ak\u0131\u015fma: " + c), cardParams);
        }

        for (Map.Entry<String, String> e : missing.entrySet()) {
            final String pid = e.getKey();
            final String asker = e.getValue();
            final String shownTitle = titles.containsKey(pid) ? titles.get(pid) : pid;
            list.addView(row(shownTitle, "Eksik ba\u011f\u0131ml\u0131l\u0131k, istendi\u011fi mod: " + asker,
                    "EKLE", COLOR_GREEN, COLOR_GREEN_DARK_TEXT, () -> {
                        addLatestToQueue(pid, shownTitle, version, loader);
                        closeSheet();
                    }), cardParams);
        }

        if (unknownCount > 0) {
            list.addView(infoCard(unknownCount + " mod Modrinth'te bulunamad\u0131, o y\u00fczden kontrol edilemedi."),
                    cardParams);
        }

        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    /** Queues the newest compatible version of a project that is missing. */
    private void addLatestToQueue(final String projectId, final String title,
                                  final String version, final String loader) {
        setStatus(title + " i\u00e7in en yeni s\u00fcr\u00fcm al\u0131n\u0131yor...");
        new Thread(() -> {
            try {
                JSONArray versions = fetchVersions(projectId, version, loader);
                if (versions.length() == 0) {
                    ui(() -> setStatus(title + " i\u00e7in bu s\u00fcr\u00fcm yok."));
                    return;
                }
                final JSONObject newest = versions.getJSONObject(0);
                final String number = newest.optString("version_number", "");
                ui(() -> enqueue(new QueueItem(projectId, title + " " + number,
                        newest.toString(), version, loader)));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    // ---------- weekly pick ----------

    private void loadWeekly() {
        final String version = cleanVersion(mVersion.getText().toString().trim());
        final String loader = LOADERS[mLoaderIndex];
        if (version.isEmpty()) return;
        new Thread(() -> {
            try {
                String facets = "[[\"project_type:mod\"],[\"categories:" + loader
                        + "\"],[\"versions:" + version + "\"]]";
                String url = API + "/search?index=downloads&limit=20&facets="
                        + URLEncoder.encode(facets, "UTF-8");
                JSONArray hits = new JSONObject(httpGet(url)).getJSONArray("hits");
                if (hits.length() == 0) return;
                // same pick for the whole week, changes next week
                java.util.Calendar cal = java.util.Calendar.getInstance();
                int week = cal.get(java.util.Calendar.YEAR) * 100
                        + cal.get(java.util.Calendar.WEEK_OF_YEAR);
                final JSONObject pick = hits.getJSONObject(Math.abs(week) % hits.length());
                ui(() -> renderWeekly(pick, version, loader));
            } catch (Exception ignored) {
                // the weekly pick is optional, silently skip
            }
        }).start();
    }

    private void renderWeekly(JSONObject pick, String version, String loader) {
        if (mWeeklyHolder == null) return;
        mWeeklyHolder.removeAllViews();
        TextView label = new TextView(requireContext());
        label.setText("BU HAFTANIN \u00d6NER\u0130S\u0130");
        label.setTextSize(11);
        label.setTextColor(Color.parseColor(COLOR_GREEN));
        mWeeklyHolder.addView(label, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        addCardTo(mWeeklyHolder, pick, version, loader);
    }

    // ---------- similar mods ----------

    private void showSimilar(final String projectId, final String title,
                             final String version, final String loader) {
        setStatus(title + " i\u00e7in benzer modlar aran\u0131yor...");
        new Thread(() -> {
            try {
                JSONObject project = new JSONObject(
                        httpGet(API + "/project/" + URLEncoder.encode(projectId, "UTF-8")));
                // categories hold loaders too, so skip those and keep the content tags
                JSONArray cats = project.optJSONArray("categories");
                List<String> tags = new ArrayList<>();
                List<String> loaderNames = Arrays.asList(LOADERS);
                if (cats != null) {
                    for (int i = 0; i < cats.length() && tags.size() < 2; i++) {
                        String c = cats.optString(i);
                        if (!c.isEmpty() && !loaderNames.contains(c)) tags.add(c);
                    }
                }
                if (tags.isEmpty()) {
                    ui(() -> setStatus("Bu mod i\u00e7in benzer kategori bulunamad\u0131."));
                    return;
                }
                StringBuilder facets = new StringBuilder("[[\"project_type:mod\"],[\"categories:")
                        .append(loader).append("\"],[\"versions:").append(version).append("\"]");
                for (String tag : tags) {
                    facets.append(",[\"categories:").append(tag).append("\"]");
                }
                facets.append("]");
                String url = API + "/search?index=downloads&limit=12&facets="
                        + URLEncoder.encode(facets.toString(), "UTF-8");
                JSONArray hits = new JSONObject(httpGet(url)).getJSONArray("hits");
                final List<JSONObject> similar = new ArrayList<>();
                for (int i = 0; i < hits.length(); i++) {
                    JSONObject h = hits.optJSONObject(i);
                    if (h != null && !projectId.equals(h.optString("project_id"))) similar.add(h);
                }
                ui(() -> renderSimilarSheet(title, similar, version, loader));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    private void renderSimilarSheet(String title, List<JSONObject> similar,
                                    String version, String loader) {
        LinearLayout sheet = newSheet("Benzer modlar  \u00b7  " + title);
        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final LinearLayout.LayoutParams cardParams = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8);
        if (similar.isEmpty()) {
            box.addView(infoCard("Benzer mod bulunamad\u0131."), cardParams);
        }
        for (JSONObject h : similar) {
            final String pid = h.optString("project_id");
            final String name = h.optString("title");
            String sub = h.optString("author") + "  \u00b7  "
                    + formatCount(h.optLong("downloads", 0L)) + " indirme";
            box.addView(row(name, sub, "EKLE", COLOR_GREEN, COLOR_GREEN_DARK_TEXT, () -> {
                addLatestToQueue(pid, name, version, loader);
                closeSheet();
            }), cardParams);
        }

        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    // ---------- gallery ----------

    private void showGallery(final String projectId, final String title) {
        setStatus(title + " i\u00e7in galeri y\u00fckleniyor...");
        new Thread(() -> {
            try {
                JSONObject project = new JSONObject(
                        httpGet(API + "/project/" + URLEncoder.encode(projectId, "UTF-8")));
                JSONArray gallery = project.optJSONArray("gallery");
                final List<String> urls = new ArrayList<>();
                if (gallery != null) {
                    for (int i = 0; i < gallery.length() && urls.size() < 10; i++) {
                        JSONObject g = gallery.optJSONObject(i);
                        if (g == null) continue;
                        String url = g.optString("url", "");
                        if (url.startsWith(CDN_PREFIX)) urls.add(url);
                    }
                }
                ui(() -> renderGallery(title, urls));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    private void renderGallery(String title, List<String> urls) {
        LinearLayout sheet = newSheet("Galeri  \u00b7  " + title);
        if (urls.isEmpty()) {
            sheet.addView(infoCard("Bu mod i\u00e7in galeri g\u00f6rseli yok."),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        } else {
            HorizontalScrollView strip = new HorizontalScrollView(requireContext());
            strip.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String url : urls) {
                ImageView img = new ImageView(requireContext());
                img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                img.setBackground(rounded(COLOR_CHIP, 14));
                img.setClipToOutline(true);
                LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(dp(260), dp(160));
                imgParams.rightMargin = dp(10);
                row.addView(img, imgParams);
                loadIcon(img, url);
            }
            strip.addView(row);
            sheet.addView(strip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    // ---------- mod sets (shareable mod lists) ----------

    /** Builds the mod set (enabled jars identified on Modrinth) for the selected profile. */
    private static JSONObject buildModSetPack(Instance instance, String version, String loader,
                                              int[] skippedOut) throws Exception {
        File modsDir = new File(instance.getGameDirectory(), "mods");
        File[] jars = modsDir.listFiles((dir, fname) -> fname.endsWith(".jar"));
        JSONArray mods = new JSONArray();
        int skipped = 0;
        if (jars != null && jars.length > 0) {
            Map<String, File> byHash = new HashMap<>();
            JSONArray hashArray = new JSONArray();
            for (File jar : jars) {
                String h = sha1(jar);
                byHash.put(h, jar);
                hashArray.put(h);
            }
            JSONObject body = new JSONObject();
            body.put("hashes", hashArray);
            body.put("algorithm", "sha1");
            JSONObject found = new JSONObject(httpPost(API + "/version_files", body.toString()));
            for (Map.Entry<String, File> entry : byHash.entrySet()) {
                JSONObject v = found.optJSONObject(entry.getKey());
                if (v == null) {
                    skipped++;
                    continue;
                }
                JSONObject item = new JSONObject();
                item.put("project_id", v.optString("project_id"));
                item.put("version_id", v.optString("id"));
                item.put("file", entry.getValue().getName());
                mods.put(item);
            }
        }
        JSONObject pack = new JSONObject();
        pack.put("format", "cubelaunch-modset");
        pack.put("format_version", 1);
        pack.put("minecraft", version);
        pack.put("loader", loader);
        pack.put("mods", mods);
        if (skippedOut != null && skippedOut.length > 0) skippedOut[0] = skipped;
        return pack;
    }

    /** Writes the mod set to modsets/modset-<version>-<loader>.json inside the game folder. */
    private static File writeModSetFile(Instance instance, JSONObject pack, String version, String loader)
            throws Exception {
        File outDir = new File(instance.getGameDirectory(), "modsets");
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new Exception("modsets klas\u00f6r\u00fc olu\u015fturulamad\u0131");
        }
        File out = new File(outDir, "modset-" + version + "-" + loader + ".json");
        try (OutputStream os = new FileOutputStream(out)) {
            os.write(pack.toString(2).getBytes("UTF-8"));
        }
        return out;
    }

    /** Silent: keeps modsets/ up to date after every change to the mods. No buttons, no messages. */
    private void autoSaveModSet() {
        ui(() -> {
            final String version = cleanVersion(mVersion.getText().toString().trim());
            final String loader = LOADERS[mLoaderIndex];
            if (version.isEmpty()) return;
            new Thread(() -> {
                try {
                    Instance instance = Instances.loadSelectedInstance();
                    if (instance == null) return;
                    JSONObject pack = buildModSetPack(instance, version, loader, null);
                    writeModSetFile(instance, pack, version, loader);
                } catch (Exception ignored) {
                    // automatic save is best effort
                }
            }).start();
        });
    }

    /** PAKETLE: saves the mod set, copies it to the clipboard and opens the share menu. */
    private void exportModSet() {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        final String version = cleanVersion(mVersion.getText().toString().trim());
        final String loader = LOADERS[mLoaderIndex];
        if (version.isEmpty()) {
            setStatus("\u00d6nce Minecraft s\u00fcr\u00fcm\u00fcn\u00fc yaz (\u00f6rn. 1.20.1).");
            return;
        }
        mBusy = true;
        setWorking(true);
        setStatus("Paket haz\u0131rlan\u0131yor...");
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                int[] skipped = new int[1];
                JSONObject pack = buildModSetPack(instance, version, loader, skipped);
                writeModSetFile(instance, pack, version, loader);
                final String json = pack.toString(2);
                final int count = pack.getJSONArray("mods").length();
                final int skip = skipped[0];
                ui(() -> {
                    ClipboardManager cm = (ClipboardManager) requireContext()
                            .getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("CubeLaunch mod seti", json));
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, "CubeLaunch mod seti");
                    share.putExtra(Intent.EXTRA_TEXT, json);
                    startActivity(Intent.createChooser(share, "Paketi payla\u015f"));
                    setStatus("Paket haz\u0131r: " + count + " mod. "
                            + (skip > 0 ? skip + " mod Modrinth'te olmad\u0131\u011f\u0131 i\u00e7in al\u0131nmad\u0131. " : "")
                            + "Panoya kopyaland\u0131.");
                });
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    /** PAKETTEN MOD AKTAR: uses a mod set on the clipboard if there is one, otherwise asks for a file. */
    private void importFromClipboardOrFile() {
        String clip = clipboardText();
        if (clip.contains("cubelaunch-modset")) {
            queueModSet(clip);
        } else {
            mPickModSet.launch(new String[]{"*/*"});
        }
    }

    private String clipboardText() {
        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null) return "";
        CharSequence text = cm.getPrimaryClip().getItemAt(0).coerceToText(requireContext());
        return text == null ? "" : text.toString();
    }

    /** Reads a mod set file and then queues it. */
    private void importModSet(final Uri uri) {
        final Context ctx = requireContext();
        setStatus("Mod seti okunuyor...");
        new Thread(() -> {
            try {
                String text;
                try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("Dosya a\u00e7\u0131lamad\u0131");
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bytes.write(buf, 0, n);
                    text = bytes.toString("UTF-8");
                }
                final String content = text;
                ui(() -> queueModSet(content));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    /** Queues every mod of a mod set, using the exact versions listed in it. */
    private void queueModSet(final String text) {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        mBusy = true;
        setWorking(true);
        setStatus("Mod seti kuyru\u011fa ekleniyor...");
        new Thread(() -> {
            try {
                JSONObject pack = new JSONObject(text);
                if (!"cubelaunch-modset".equals(pack.optString("format"))) {
                    throw new Exception("Bu bir CubeLaunch mod seti de\u011fil");
                }
                final String mc = pack.optString("minecraft", "");
                final String loader = pack.optString("loader", "");
                if (mc.isEmpty() || loader.isEmpty()) {
                    throw new Exception("Paketteki s\u00fcr\u00fcm ya da y\u00fckleyici eksik");
                }
                JSONArray mods = pack.optJSONArray("mods");
                if (mods == null || mods.length() == 0) throw new Exception("Pakette mod yok");

                int queued = 0;
                for (int i = 0; i < mods.length(); i++) {
                    JSONObject m = mods.getJSONObject(i);
                    final String projectId = m.optString("project_id");
                    final String versionId = m.optString("version_id");
                    final String fileName = m.optString("file", projectId);
                    if (projectId.isEmpty() || versionId.isEmpty()) continue;
                    try {
                        final String versionJson = httpGet(
                                API + "/version/" + URLEncoder.encode(versionId, "UTF-8"));
                        ui(() -> enqueue(new QueueItem(projectId, fileName, versionJson, mc, loader)));
                        queued++;
                    } catch (Exception ignored) {
                        // a mod that cannot be fetched is skipped
                    }
                }
                final int total = queued;
                ui(() -> {
                    mVersion.setText(mc);
                    setStatus(total + " mod kuyru\u011fa eklendi (" + mc + ", " + loader + ").");
                });
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    // ---------- CurseForge ----------

    private String curseForgeKey() {
        return requireContext().getSharedPreferences("cubelaunch", Context.MODE_PRIVATE)
                .getString("cf_key", "").trim();
    }

    private void styleSourceChips() {
        boolean mods = "mod".equals(mContentType);
        boolean pack = "resourcepack".equals(mContentType);
        boolean shader = "shader".equals(mContentType);
        boolean modrinth = "modrinth".equals(mSource);
        boolean curse = "curseforge".equals(mSource);
        mSrcModrinth.setBackground(rounded(modrinth ? COLOR_GREEN : COLOR_CHIP, 20));
        mSrcModrinth.setTextColor(Color.parseColor(modrinth ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        mSrcCurse.setBackground(rounded(curse ? COLOR_GREEN : COLOR_CHIP, 20));
        mSrcCurse.setTextColor(Color.parseColor(curse ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        mSrcMods.setBackground(rounded(mods ? COLOR_GREEN : COLOR_CHIP, 20));
        mSrcMods.setTextColor(Color.parseColor(mods ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        mSrcPack.setBackground(rounded(pack ? COLOR_GREEN : COLOR_CHIP, 20));
        mSrcPack.setTextColor(Color.parseColor(pack ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
        mSrcShader.setBackground(rounded(shader ? COLOR_GREEN : COLOR_CHIP, 20));
        mSrcShader.setTextColor(Color.parseColor(shader ? COLOR_GREEN_DARK_TEXT : "#FFFFFF"));
    }

    private static boolean isAllowedDownload(String url) {
        return url.startsWith(CDN_PREFIX)
                || url.startsWith("https://edge.forgecdn.net/")
                || url.startsWith("https://mediafilez.forgecdn.net/")
                || url.startsWith("https://media.forgecdn.net/");
    }

    /** CurseForge modLoaderType ids: Forge 1, Fabric 4, Quilt 5, NeoForge 6. */
    private static int cfLoaderId(String loader) {
        switch (loader) {
            case "forge": return 1;
            case "fabric": return 4;
            case "quilt": return 5;
            case "neoforge": return 6;
            default: return 0;
        }
    }

    private void openKeySheet() {
        LinearLayout sheet = newSheet("CurseForge API anahtar\u0131");
        sheet.addView(infoCard("console.curseforge.com adresinden kendi \u00fccretsiz anahtar\u0131n\u0131 al. "
                + "Anahtar yaln\u0131zca bu telefonda saklan\u0131r, GitHub'a yaz\u0131lmaz."),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        final EditText input = new EditText(requireContext());
        input.setHint("API anahtar\u0131");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.parseColor(COLOR_MUTED));
        input.setSingleLine(true);
        input.setBackground(rounded(COLOR_CARD, 24));
        input.setPadding(dp(16), 0, dp(16), 0);
        input.setText(curseForgeKey());
        sheet.addView(input, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 8));
        sheet.addView(sheetButton("ANAHTARI AL (SİTE)", COLOR_CHIP, "#FFFFFF", () -> {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.curseforge.com/")));
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        sheet.addView(sheetButton("PANODAN YAPİŞTIR", COLOR_CHIP, "#FFFFFF", () -> {
            String clip = clipboardText().trim();
            if (clip.isEmpty()) setStatus("Panoda metin yok.");
            else input.setText(clip);
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        sheet.addView(sheetButton("KAYDET", COLOR_GREEN, COLOR_GREEN_DARK_TEXT, () -> {
            requireContext().getSharedPreferences("cubelaunch", Context.MODE_PRIVATE).edit()
                    .putString("cf_key", input.getText().toString().trim()).apply();
            setStatus("CurseForge anahtar\u0131 kaydedildi.");
            closeSheet();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        sheet.addView(sheetButton("KAPAT", COLOR_CHIP, "#FFFFFF", this::closeSheet),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        openSheet(sheet);
    }

    private static String httpGetCf(String url, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("x-api-key", key);
            c.setRequestProperty("Accept", "application/json");
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            int code = c.getResponseCode();
            if (code == 401 || code == 403) throw new Exception("CurseForge anahtar\u0131 reddedildi (" + code + ")");
            if (code != 200) throw new Exception("CurseForge hatas\u0131: " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    /** Converts a CurseForge file into the same shape as a Modrinth version, so the rest of the code works unchanged. */
    private static JSONObject cfFileToVersion(JSONObject f, String modId, String downloadUrl) throws Exception {
        JSONObject v = new JSONObject();
        v.put("id", String.valueOf(f.optLong("id")));
        v.put("project_id", modId);
        v.put("version_number", f.optString("displayName", f.optString("fileName")));
        int releaseType = f.optInt("releaseType", 1);
        v.put("version_type", releaseType == 2 ? "beta" : (releaseType == 3 ? "alpha" : "release"));
        v.put("date_published", f.optString("fileDate"));
        v.put("source", "curseforge");

        JSONObject file = new JSONObject();
        file.put("url", downloadUrl);
        file.put("filename", f.optString("fileName"));
        file.put("primary", true);
        file.put("hashes", new JSONObject());
        JSONArray files = new JSONArray();
        files.put(file);
        v.put("files", files);

        JSONArray deps = new JSONArray();
        JSONArray cfDeps = f.optJSONArray("dependencies");
        if (cfDeps != null) {
            for (int i = 0; i < cfDeps.length(); i++) {
                JSONObject d = cfDeps.getJSONObject(i);
                if (d.optInt("relationType") != 3) continue; // 3 = required
                JSONObject md = new JSONObject();
                md.put("project_id", String.valueOf(d.optLong("modId")));
                md.put("dependency_type", "required");
                deps.put(md);
            }
        }
        v.put("dependencies", deps);
        return v;
    }

    /** Files of one CurseForge mod for a Minecraft version and loader, newest first. Files without a download link are skipped. */
    private static JSONArray fetchCfVersions(String modId, String version, String loader, String key)
            throws Exception {
        StringBuilder url = new StringBuilder(CF_API + "/mods/" + URLEncoder.encode(modId, "UTF-8")
                + "/files?pageSize=50&gameVersion=" + URLEncoder.encode(version, "UTF-8"));
        int loaderId = cfLoaderId(loader);
        if (loaderId > 0) url.append("&modLoaderType=").append(loaderId);
        JSONArray files = new JSONObject(httpGetCf(url.toString(), key)).getJSONArray("data");

        List<JSONObject> converted = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            if (f.isNull("downloadUrl")) continue; // author turned off third-party downloads
            String dl = f.optString("downloadUrl", "");
            if (dl.isEmpty()) continue;
            converted.add(cfFileToVersion(f, modId, dl));
        }
        Collections.sort(converted, (a, b) ->
                b.optString("date_published").compareTo(a.optString("date_published")));
        JSONArray out = new JSONArray();
        for (JSONObject v : converted) out.put(v);
        return out;
    }

    /** CurseForge class ids: mods 6, resource packs 12, shaders 6552. */
    private static int cfClassId(String contentType) {
        if ("resourcepack".equals(contentType)) return 12;
        if ("shader".equals(contentType)) return 6552;
        return 6;
    }

    private void startCurseForgeSearch(final String query, final String version, final String loader,
                                       final int page) {
        final String key = curseForgeKey();
        if (key.isEmpty()) {
            setStatus("\u00d6nce CurseForge anahtar\u0131n\u0131 gir.");
            openKeySheet();
            return;
        }
        mCfKeyCache = key;
        mBusy = true;
        setWorking(true);
        setStatus("CurseForge'ta aran\u0131yor...");
        final String contentType = mContentType;
        new Thread(() -> {
            try {
                StringBuilder url = new StringBuilder(CF_API
                        + "/mods/search?gameId=432&classId=" + cfClassId(contentType) + "&pageSize=" + PAGE_SIZE + "&index=" + (page * PAGE_SIZE) + "&sortOrder=desc&searchFilter="
                        + URLEncoder.encode(query, "UTF-8"));
                if (!version.isEmpty()) url.append("&gameVersion=").append(URLEncoder.encode(version, "UTF-8"));
                int loaderId = "mod".equals(contentType) ? cfLoaderId(loader) : 0;
                if (loaderId > 0) url.append("&modLoaderType=").append(loaderId);

                JSONArray data = new JSONObject(httpGetCf(url.toString(), key)).getJSONArray("data");
                JSONArray hits = new JSONArray();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject m = data.getJSONObject(i);
                    JSONObject h = new JSONObject();
                    h.put("project_id", String.valueOf(m.optLong("id")));
                    h.put("title", m.optString("name"));
                    JSONArray authors = m.optJSONArray("authors");
                    h.put("author", authors != null && authors.length() > 0
                            ? authors.getJSONObject(0).optString("name") : "");
                    h.put("description", m.optString("summary"));
                    h.put("downloads", m.optLong("downloadCount"));
                    JSONObject logo = m.optJSONObject("logo");
                    h.put("icon_url", logo != null ? logo.optString("url") : "");
                    hits.put(h);
                }
                ui(() -> showResults(hits, version, loader));
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    private void installCurseForge(final String modId, final String name,
                                   final String version, final String loader) {
        final String key = curseForgeKey();
        if (key.isEmpty()) {
            setStatus("\u00d6nce CurseForge anahtar\u0131n\u0131 gir.");
            openKeySheet();
            return;
        }
        if (version.isEmpty()) {
            setStatus("\u00d6nce Minecraft s\u00fcr\u00fcm\u00fcn\u00fc yaz (\u00f6rn. 1.20.1).");
            return;
        }
        mCfKeyCache = key;
        setStatus(name + " i\u00e7in s\u00fcr\u00fcmler al\u0131n\u0131yor...");
        new Thread(() -> {
            try {
                final JSONArray versions = fetchCfVersions(modId, version, loader, key);
                final Set<String> installedNames = installedFileNames();
                ui(() -> {
                    if (versions.length() == 0) {
                        setStatus("Bu s\u00fcr\u00fcm ve y\u00fckleyici i\u00e7in CurseForge'ta dosya yok.");
                    } else {
                        showVersionPicker(modId, name, versions, version, loader, installedNames, false);
                    }
                });
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            }
        }).start();
    }

    private int installCfProject(String modId, String version, String loader, File modsDir,
                                 Set<String> done, int depth) throws Exception {
        if (depth > 8 || done.contains(modId)) return 0;
        JSONArray versions = fetchCfVersions(modId, version, loader, mCfKeyCache);
        if (versions.length() == 0) return 0;
        return installVersion(modId, versions.getJSONObject(0), version, loader, modsDir, done, depth);
    }

    // ---------- update ----------

    private void startUpdate() {
        if (mBusy) {
            setStatus("Bir i\u015flem s\u00fcr\u00fcyor, l\u00fctfen bekle.");
            return;
        }
        final String version = cleanVersion(mVersion.getText().toString().trim());
        if (version.isEmpty()) {
            setStatus("\u00d6nce Minecraft s\u00fcr\u00fcm\u00fcn\u00fc yaz (\u00f6rn. 1.20.1).");
            return;
        }
        final String loader = LOADERS[mLoaderIndex];
        mBusy = true;
        setWorking(true);
        setStatus("Modlar taran\u0131yor...");
        new Thread(() -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) throw new Exception("Se\u00e7ili profil yok");
                File modsDir = new File(instance.getGameDirectory(), "mods");
                File[] jars = modsDir.listFiles((dir, name) -> name.endsWith(".jar"));
                File backupDir = new File(instance.getGameDirectory(), "mod_backups/"
                        + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                        .format(new java.util.Date()));
                if (jars == null || jars.length == 0) {
                    throw new Exception("mods klas\u00f6r\u00fcnde .jar dosyas\u0131 yok");
                }

                Map<String, File> byHash = new HashMap<>();
                JSONArray hashArray = new JSONArray();
                for (File jar : jars) {
                    String h = sha1(jar);
                    byHash.put(h, jar);
                    hashArray.put(h);
                }

                JSONObject body = new JSONObject();
                body.put("hashes", hashArray);
                body.put("algorithm", "sha1");
                body.put("loaders", new JSONArray().put(loader));
                body.put("game_versions", new JSONArray().put(version));
                JSONObject result = new JSONObject(
                        httpPost(API + "/version_files/update", body.toString()));

                int updated = 0;
                int upToDate = 0;
                int unknown = 0;
                int failed = 0;
                int newDeps = 0;
                Set<String> done = new HashSet<>();

                for (Map.Entry<String, File> entry : byHash.entrySet()) {
                    final String oldHash = entry.getKey();
                    final File oldFile = entry.getValue();
                    JSONObject latest = result.optJSONObject(oldHash);
                    if (latest == null) {
                        unknown++;
                        continue;
                    }
                    try {
                        JSONArray files = latest.getJSONArray("files");
                        if (files.length() == 0) {
                            unknown++;
                            continue;
                        }
                        JSONObject file = files.getJSONObject(0);
                        for (int i = 0; i < files.length(); i++) {
                            JSONObject f = files.getJSONObject(i);
                            if (f.optBoolean("primary", false)) {
                                file = f;
                                break;
                            }
                        }
                        JSONObject hashes = file.optJSONObject("hashes");
                        String newHash = hashes == null ? "" : hashes.optString("sha1", "");
                        if (newHash.equalsIgnoreCase(oldHash)) {
                            upToDate++;
                            continue;
                        }

                        String fileName = file.getString("filename")
                                .replace("/", "_").replace("\\", "_");
                        String fileUrl = file.getString("url");
                        if (!fileUrl.startsWith(CDN_PREFIX)) {
                            throw new Exception("Beklenmeyen indirme adresi");
                        }
                        File dest = new File(modsDir, fileName);
                        if (!dest.getCanonicalPath().startsWith(modsDir.getCanonicalPath())) {
                            throw new Exception("Ge\u00e7ersiz dosya ad\u0131");
                        }

                        if (!dest.equals(oldFile)) {
                            backupFile(oldFile, backupDir);
                        }
                        final String shownName = oldFile.getName();
                        ui(() -> setStatus("G\u00fcncelleniyor: " + shownName));
                        if (!dest.exists() || dest.equals(oldFile)) {
                            download(fileUrl, dest);
                        }
                        if (!dest.equals(oldFile)) {
                            oldFile.delete();
                        }
                        updated++;

                        JSONArray deps = latest.optJSONArray("dependencies");
                        if (deps != null) {
                            for (int i = 0; i < deps.length(); i++) {
                                JSONObject d = deps.getJSONObject(i);
                                if ("required".equals(d.optString("dependency_type"))
                                        && !d.isNull("project_id")) {
                                    newDeps += installProject(d.getString("project_id"),
                                            version, loader, modsDir, done, 1);
                                }
                            }
                        }
                    } catch (Exception e) {
                        failed++;
                    }
                }

                String summary = "G\u00fcncelleme bitti: " + updated + " g\u00fcncellendi, "
                        + upToDate + " zaten g\u00fcncel, "
                        + unknown + " Modrinth'te bulunamad\u0131 (elle eklenmi\u015f olabilir), "
                        + failed + " hata.";
                if (updated > 0) {
                    summary += " Eski dosyalar yedeğe alındı: mod_backups/" + backupDir.getName() + ".";
                }
                if (newDeps > 0) {
                    summary += " " + newDeps + " yeni ba\u011f\u0131ml\u0131l\u0131k indirildi.";
                }
                final String finalSummary = summary;
                ui(() -> setStatus(finalSummary));
                runAutoCheck();
                autoSaveModSet();
            } catch (Exception e) {
                final String msg = "Hata: " + e.getMessage();
                ui(() -> setStatus(msg));
            } finally {
                mBusy = false;
                ui(() -> setWorking(false));
            }
        }).start();
    }

    /** Copies a file into the backup folder and verifies the copy before anything is deleted. */
    private static void backupFile(File source, File backupDir) throws Exception {
        if (!backupDir.isDirectory() && !backupDir.mkdirs()) {
            throw new Exception("Yedek klasörü oluşturulamadı");
        }
        File target = new File(backupDir, source.getName());
        try (InputStream in = new java.io.FileInputStream(source);
             OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (target.length() != source.length()) {
            throw new Exception("Yedek tam kopyalanamadı");
        }
    }

    private static String sha1(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static String httpPost(String url, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            try (OutputStream out = c.getOutputStream()) {
                out.write(json.getBytes("UTF-8"));
            }
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("Sunucu hatas\u0131: " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    // ---------- network ----------

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("Sunucu hatas\u0131: " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private static void download(String url, File dest) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        try {
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("\u0130ndirme hatas\u0131: " + code);
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(dest)) throw new Exception("Dosya kaydedilemedi");
        } finally {
            c.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }
}
