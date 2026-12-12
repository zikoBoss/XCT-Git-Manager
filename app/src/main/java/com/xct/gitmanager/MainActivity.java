package com.xct.gitmanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.database.Cursor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final int PICK_FOLDER = 71;
    private static final int PICK_RELEASE_FILE = 72;
    private static final int TAB_UPLOAD = 0, TAB_RELEASE = 1, TAB_REPOS = 2, TAB_ACCOUNT = 3;

    interface Task { void run() throws Exception; }

    private Ui ui;
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final AtomicBoolean cancel = new AtomicBoolean(false);

    
    private GitHub gh;
    private JSONObject user;
    private final ArrayList<Repo> repos = new ArrayList<>();
    private final ArrayList<String> branches = new ArrayList<>();
    private Repo selectedRepo;
    private String selectedBranch = "";
    private Uri folderUri;
    private Scanner.Result scanned;
    private Uploader.Plan plan;
    private boolean replaceMode = false, smartIgnore = true, includeSensitive = false, busy = false;
    private String repoFilter = "all", repoQuery = "";

    
    private final View[] pages = new View[4];
    private final TextView[] tabLabels = new TextView[4];
    private final View[] tabBars = new View[4];
    private TextView statusText, connChip;

    
    private Button repoButton, branchButton, folderButton, rescanButton;
    private TextView folderLabel, modeHint, segUpdate, segReplace;
    private EditText commitInput;
    private LinearLayout previewBox, progressBox, resultBox;
    private ProgressBar bar;
    private TextView progressText;
    private Button cancelButton;

    
    private LinearLayout repoList;
    private TextView repoCount;
    private final TextView[] filterChips = new TextView[3];

    
    private EditText releaseRepoInput, releaseTagInput;
    private Button releaseFileButton, releaseUploadButton, releaseCancelButton;
    private TextView releaseFileLabel, releaseProgressText;
    private LinearLayout releaseProgressBox, releaseResultBox;
    private ProgressBar releaseBar;
    private Uri releaseFileUri;
    private String releaseFileName = "";
    private long releaseFileSize = 0;

    private EditText tokenInput;
    private TextView accountInfo;
    private Button connectButton, forgetButton;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildShell();
        setStatus("Ready.", Ui.MUTED);
        String saved = TokenVault.load(this);
        if (!saved.isEmpty()) { tokenInput.setText(saved); selectTab(TAB_UPLOAD); connect(); }
        else selectTab(TAB_ACCOUNT);
    }

    

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(false);
        root.setBackground(ui.grad(new int[]{Ui.BG1, Ui.BG2, Ui.BG3}, GradientDrawable.Orientation.TOP_BOTTOM, 0, 0, 0));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
            }
            int navBarHeightId = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            int safeBottom = ui.dp(28);
            if (navBarHeightId != 0) safeBottom = Math.max(safeBottom, getResources().getDimensionPixelSize(navBarHeightId));
            bottom = Math.max(bottom, safeBottom);
            view.setPadding(0, top, 0, bottom);
            return insets;
        });

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ui.dp(20), ui.dp(14), ui.dp(20), ui.dp(4));
        TextView brand = ui.text("XCT", 18, Ui.RED, true);
        brand.setLetterSpacing(.14f);
        TextView brand2 = ui.text("  GIT MANAGER", 12, Ui.TEXT, true);
        brand2.setLetterSpacing(.2f);
        header.addView(brand);
        header.addView(brand2, new LinearLayout.LayoutParams(0, -2, 1));
        connChip = ui.text("● OFFLINE", 10, Ui.DIM, true);
        connChip.setLetterSpacing(.1f);
        connChip.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4));
        connChip.setBackground(ui.solid(0x00000000, 20, Ui.STROKE, 1));
        header.addView(connChip);
        root.addView(header);

        statusText = ui.text("", 12, Ui.MUTED, false);
        statusText.setPadding(ui.dp(22), ui.dp(2), ui.dp(22), ui.dp(6));
        statusText.setMaxLines(2);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(statusText);

        FrameLayout frame = new FrameLayout(this);
        pages[TAB_UPLOAD] = buildUploadPage();
        pages[TAB_RELEASE] = buildReleasePage();
        pages[TAB_REPOS] = buildReposPage();
        pages[TAB_ACCOUNT] = buildAccountPage();
        for (View p : pages) frame.addView(p, new FrameLayout.LayoutParams(-1, -1));
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER);
        nav.setElevation(ui.dp(4));
        nav.setBackground(ui.solid(0xFF10090C, 24, Ui.STROKE, 1));
        String[] names = {"UPLOAD", "RELEASE", "REPOS", "ACCOUNT"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            TextView t = ui.text(names[i], 11, Ui.DIM, true);
            t.setLetterSpacing(.08f);
            t.setPadding(0, 0, 0, ui.dp(4));
            View barView = new View(this);
            tab.addView(t);
            tab.addView(barView, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(3)));
            tab.setOnClickListener(v -> selectTab(idx));
            tabLabels[i] = t; tabBars[i] = barView;
            nav.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(-1, ui.dp(48));
        navParams.setMargins(ui.dp(28), 0, ui.dp(28), ui.dp(18));
        root.addView(nav, navParams);
        setContentView(root);
    }

    private void selectTab(int i) {
        for (int k = 0; k < 4; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            tabLabels[k].setTextColor(k == i ? Ui.TEXT : Ui.DIM);
            tabBars[k].setBackground(k == i ? ui.grad(new int[]{Ui.RED, Ui.RED2}, GradientDrawable.Orientation.LEFT_RIGHT, 2, 0, 0) : null);
        }
    }

    private ScrollView page(LinearLayout content) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        content.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(24));
        s.addView(content, new FrameLayout.LayoutParams(-1, -2));
        return s;
    }

    

    private View buildUploadPage() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(ui.text("Upload a whole project", 24, Ui.TEXT, true));
        TextView sub = ui.text("Pick a folder. Every nested file goes up in one commit — unchanged files are skipped.", 13, Ui.MUTED, false);
        sub.setPadding(0, ui.dp(6), 0, ui.dp(14));
        c.addView(sub);

        
        LinearLayout target = ui.card();
        target.addView(ui.heading("1 · TARGET"));
        repoButton = ui.button("Choose repository  ▾", Ui.GHOST);
        repoButton.setOnClickListener(v -> pickRepo());
        target.addView(repoButton, new LinearLayout.LayoutParams(-1, -2));
        branchButton = ui.button("Branch  ▾", Ui.GHOST);
        branchButton.setOnClickListener(v -> pickBranch());
        target.addView(branchButton, ui.lp(-1, -2, 10));
        c.addView(target);

        
        LinearLayout source = ui.card();
        source.addView(ui.heading("2 · PROJECT FOLDER"));
        folderLabel = ui.text("No folder selected", 13, Ui.MUTED, false);
        folderLabel.setPadding(0, 0, 0, ui.dp(10));
        source.addView(folderLabel);
        folderButton = ui.button("Choose project folder", Ui.PRIMARY);
        folderButton.setOnClickListener(v -> chooseFolder());
        source.addView(folderButton, new LinearLayout.LayoutParams(-1, -2));
        rescanButton = ui.button("Rescan folder", Ui.GHOST);
        rescanButton.setOnClickListener(v -> scanFolder());
        source.addView(rescanButton, ui.lp(-1, -2, 8));
        rescanButton.setVisibility(View.GONE);
        c.addView(source, ui.lp(-1, -2, 14));

        
        LinearLayout opts = ui.card();
        opts.addView(ui.heading("3 · OPTIONS"));
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(ui.solid(Ui.FIELD, 12, Ui.STROKE, 1));
        seg.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        segUpdate = ui.text("Update files", 13, Ui.TEXT, true);
        segReplace = ui.text("Replace everything", 13, Ui.TEXT, true);
        for (TextView t : new TextView[]{segUpdate, segReplace}) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, ui.dp(11), 0, ui.dp(11));
            seg.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        segUpdate.setOnClickListener(v -> setReplace(false));
        segReplace.setOnClickListener(v -> setReplace(true));
        opts.addView(seg);
        modeHint = ui.text("", 12, Ui.MUTED, false);
        modeHint.setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(10));
        opts.addView(modeHint);
        Switch smart = ui.toggle("Smart ignore (.gitignore, node_modules, build…)", true);
        smart.setOnCheckedChangeListener((b, on) -> { smartIgnore = on; if (folderUri != null && !busy) scanFolder(); });
        opts.addView(smart);
        Switch sens = ui.toggle("Include sensitive files (.env, keys…)", false);
        sens.setOnCheckedChangeListener((b, on) -> { includeSensitive = on; if (folderUri != null && !busy) scanFolder(); });
        opts.addView(sens, ui.lp(-1, -2, 8));
        commitInput = ui.field("Commit message", false);
        commitInput.setText("Upload project via XCT Git Manager");
        opts.addView(commitInput, ui.lp(-1, -2, 12));
        c.addView(opts, ui.lp(-1, -2, 14));
        setReplace(false);

        previewBox = ui.card();
        previewBox.setVisibility(View.GONE);
        c.addView(previewBox, ui.lp(-1, -2, 14));

        progressBox = ui.card();
        progressBox.addView(ui.heading("UPLOADING"));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.RED));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.STROKE));
        progressBox.addView(bar, new LinearLayout.LayoutParams(-1, ui.dp(8)));
        progressText = ui.text("", 12, Ui.MUTED, false);
        progressText.setPadding(0, ui.dp(10), 0, ui.dp(10));
        progressBox.addView(progressText);
        cancelButton = ui.button("Cancel", Ui.DANGER);
        cancelButton.setOnClickListener(v -> { cancel.set(true); setStatus("Cancelling…", Ui.MUTED); });
        progressBox.addView(cancelButton, new LinearLayout.LayoutParams(-1, -2));
        progressBox.setVisibility(View.GONE);
        c.addView(progressBox, ui.lp(-1, -2, 14));

        resultBox = ui.card();
        resultBox.setVisibility(View.GONE);
        c.addView(resultBox, ui.lp(-1, -2, 14));
        return page(c);
    }

    private void setReplace(boolean replace) {
        replaceMode = replace;
        segUpdate.setBackground(replace ? null : ui.grad(new int[]{Ui.RED, Ui.RED2}, GradientDrawable.Orientation.LEFT_RIGHT, 10, 0, 0));
        segReplace.setBackground(replace ? ui.grad(new int[]{Ui.MAROON, Ui.RED2}, GradientDrawable.Orientation.LEFT_RIGHT, 10, 0, 0) : null);
        segUpdate.setTextColor(replace ? Ui.MUTED : Color.WHITE);
        segReplace.setTextColor(replace ? Color.WHITE : Ui.MUTED);
        modeHint.setText(replace
                ? "Replace: the repository will contain exactly your folder. Remote files that are not in it are deleted."
                : "Update: adds new files and overwrites changed ones. Files already in the repo that are not in your folder stay untouched.");
        modeHint.setTextColor(replace ? Ui.EMBER : Ui.MUTED);
        if (plan != null) showPreview();
    }

    private void updateTargetLabels() {
        repoButton.setText(selectedRepo == null ? "Choose repository  ▾"
                : (selectedRepo.isPrivate ? "🔒  " : "◉  ") + selectedRepo.fullName + "  ▾");
        branchButton.setText(selectedBranch.isEmpty() ? "Branch  ▾" : "Branch:  " + selectedBranch + "  ▾");
    }

    private void chooseFolder() {
        if (gh == null) { alert("Connect with a token first (Account tab)."); selectTab(TAB_ACCOUNT); return; }
        if (selectedRepo == null) { alert("Choose a repository first."); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_FOLDER);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FOLDER && result == RESULT_OK && data != null && data.getData() != null) {
            folderUri = data.getData();
            try { getContentResolver().takePersistableUriPermission(folderUri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
            String name = folderUri.getLastPathSegment() == null ? "Selected folder" : folderUri.getLastPathSegment();
            int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf(':'));
            folderLabel.setText("📁  " + (cut >= 0 ? name.substring(cut + 1) : name));
            folderLabel.setTextColor(Ui.TEXT);
            rescanButton.setVisibility(View.VISIBLE);
            scanFolder();
        }
        if (request == PICK_RELEASE_FILE && result == RESULT_OK && data != null && data.getData() != null) {
            releaseFileUri = data.getData();
            try { getContentResolver().takePersistableUriPermission(releaseFileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
            releaseFileName = "resource.bin";
            releaseFileSize = 0;
            try (Cursor cursor = getContentResolver().query(releaseFileUri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) releaseFileName = cursor.getString(nameIndex);
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) releaseFileSize = cursor.getLong(sizeIndex);
                }
            } catch (Exception ignored) { }
            releaseFileLabel.setText("📦  " + releaseFileName + "\n" + human(releaseFileSize));
            releaseFileLabel.setTextColor(Ui.TEXT);
            releaseResultBox.setVisibility(View.GONE);
            if (releaseTagInput.getText().toString().trim().isEmpty()) {
                String base = releaseFileName.replaceAll("\\.[^.]+$", "")
                        .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                        .replaceAll("^-+|-+$", "");
                if (base.isEmpty()) base = "resource";
                releaseTagInput.setText(base + "-" + System.currentTimeMillis() / 1000);
            }
        }
    }

    

    private void scanFolder() {
        if (folderUri == null || selectedRepo == null) return;
        run("Scanning folder…", false, this::doScan);
    }

    
    private void doScan() throws Exception {
        final Uri tree = folderUri;
        final Repo repo = selectedRepo;
        final String br = selectedBranch;
        Scanner s = new Scanner(getContentResolver(), smartIgnore, includeSensitive,
                n -> main(() -> setStatus("Scanning… " + n + " files", Ui.MUTED)), cancel);
        Scanner.Result r = s.scan(tree);
        if (r.files.isEmpty()) throw new Exception("No files found in this folder.");
        main(() -> setStatus("Comparing with " + repo.fullName + "…", Ui.MUTED));
        Uploader.Plan p = Uploader.plan(gh, repo, br, r.files);
        main(() -> { scanned = r; plan = p; showPreview(); setStatus("Scan complete.", Ui.GREEN); });
    }

    private void showPreview() {
        previewBox.removeAllViews();
        resultBox.setVisibility(View.GONE);
        if (plan == null || scanned == null) { previewBox.setVisibility(View.GONE); return; }
        previewBox.setVisibility(View.VISIBLE);
        previewBox.addView(ui.heading("4 · PREVIEW"));
        previewBox.addView(statRow(new String[]{"FILES", "SIZE", "NEW"},
                new String[]{String.valueOf(plan.files.size()), human(scanned.bytes), String.valueOf(plan.added)}));
        LinearLayout second = statRow(new String[]{"CHANGED", "UNCHANGED", "IGNORED"},
                new String[]{String.valueOf(plan.changed), String.valueOf(plan.unchanged), String.valueOf(scanned.ignored)});
        previewBox.addView(second, ui.lp(-1, -2, 12));

        ArrayList<String> warn = new ArrayList<>();
        if (!plan.oversize.isEmpty()) warn.add("⚠ " + plan.oversize.size() + " file(s) over 100 MB skipped (GitHub limit): " + sample(plan.oversize));
        if (!scanned.sensitiveSkipped.isEmpty()) warn.add("🔐 " + scanned.sensitiveSkipped.size() + " sensitive file(s) skipped: " + sample(scanned.sensitiveSkipped));
        if (includeSensitive) warn.add("🔐 Sensitive files are included — make sure the repository is private.");
        if (plan.emptyRepo) warn.add("ℹ Empty repository — an initial commit will be created first.");
        if (plan.truncated) warn.add("ℹ Very large repository: every file will be re-checked.");
        for (String w : warn) {
            TextView t = ui.text(w, 12, Ui.EMBER, false);
            t.setPadding(0, ui.dp(10), 0, 0);
            previewBox.addView(t);
        }

        int toSend = plan.added + plan.changed;
        if (toSend == 0 && !replaceMode) {
            TextView ok = ui.text("✓ Everything is already up to date.", 14, Ui.GREEN, true);
            ok.setPadding(0, ui.dp(14), 0, 0);
            previewBox.addView(ok);
            return;
        }
        Button go = replaceMode
                ? ui.button("Replace repository with " + plan.files.size() + " files", Ui.DANGER)
                : ui.button("Upload " + toSend + " file" + (toSend == 1 ? "" : "s") + "  (" + human(plan.uploadBytes) + ")", Ui.PRIMARY);
        go.setOnClickListener(v -> confirmUpload());
        previewBox.addView(go, ui.lp(-1, -2, 16));
    }

    private LinearLayout statRow(String[] labels, String[] values) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.addView(ui.text(values[i], 20, Ui.TEXT, true));
            TextView l = ui.text(labels[i], 9.5f, Ui.DIM, true);
            l.setLetterSpacing(.12f);
            cell.addView(l);
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return row;
    }

    private void confirmUpload() {
        if (busy || plan == null || selectedRepo == null) return;
        if (replaceMode) {
            dlg().setTitle("Replace everything?")
                    .setMessage("Every file in " + selectedRepo.fullName + " (" + selectedBranch + ") that is not in your folder will be deleted. A new commit is created, so history keeps the old version.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Replace", (d, w) -> startUpload()).show();
        } else {
            startUpload();
        }
    }

    private void startUpload() {
        final Repo repo = selectedRepo;
        final String br = selectedBranch;
        final Uploader.Plan p = plan;
        final boolean replace = replaceMode;
        final String msg = commitInput.getText().toString().trim().isEmpty() ? "Upload project via XCT Git Manager" : commitInput.getText().toString().trim();
        run("Uploading…", true, () -> {
            String url = Uploader.execute(getContentResolver(), gh, repo, br, p, replace, msg, new Uploader.Listener() {
                @Override public void stage(String s) { main(() -> progressText.setText(s)); }
                @Override public void progress(int d, int t) {
                    main(() -> { bar.setMax(t); bar.setProgress(d); progressText.setText("Files  " + d + " / " + t); });
                }
            });
            main(() -> onUploadDone(url, repo));
        });
    }

    private void onUploadDone(final String url, Repo repo) {
        previewBox.setVisibility(View.GONE);
        plan = null;
        resultBox.removeAllViews();
        resultBox.setVisibility(View.VISIBLE);
        if (url == null) {
            resultBox.addView(ui.heading("UP TO DATE"));
            resultBox.addView(ui.text("Nothing needed uploading.", 14, Ui.TEXT, false));
            setStatus("Already up to date.", Ui.GREEN);
            return;
        }
        resultBox.addView(ui.heading("DONE"));
        resultBox.addView(ui.text("✓ Project published in one commit.", 15, Ui.GREEN, true));
        Button open = ui.button("Open commit on GitHub", Ui.PRIMARY);
        open.setOnClickListener(v -> openUrl(url));
        resultBox.addView(open, ui.lp(-1, -2, 14));
        Button openRepo = ui.button("Open repository", Ui.GHOST);
        openRepo.setOnClickListener(v -> openUrl(repo.htmlUrl));
        resultBox.addView(openRepo, ui.lp(-1, -2, 8));
        setStatus("Published to " + repo.fullName + ".", Ui.GREEN);
    }

    


    private View buildReleasePage() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(ui.text("Release asset", 24, Ui.TEXT, true));
        TextView sub = ui.text("Upload one large XCT Patch package directly from this phone to GitHub. The small VPS does not carry the file.", 13, Ui.MUTED, false);
        sub.setPadding(0, ui.dp(6), 0, ui.dp(14));
        c.addView(sub);

        LinearLayout target = ui.card();
        target.addView(ui.heading("1 · STORAGE REPOSITORY"));
        releaseRepoInput = ui.field("owner/repository", false);
        releaseRepoInput.setText("zikoBoss/xct-patch-resources");
        target.addView(releaseRepoInput);
        TextView repoHint = ui.text("Keep this repository private. Use a fine-grained token limited to it with Contents: Read and write.", 12, Ui.MUTED, false);
        repoHint.setPadding(0, ui.dp(8), 0, 0);
        target.addView(repoHint);
        c.addView(target);

        LinearLayout source = ui.card();
        source.addView(ui.heading("2 · LARGE FILE"));
        releaseFileLabel = ui.text("No file selected", 13, Ui.MUTED, false);
        releaseFileLabel.setPadding(0, 0, 0, ui.dp(10));
        source.addView(releaseFileLabel);
        releaseFileButton = ui.button("Choose large file", Ui.PRIMARY);
        releaseFileButton.setOnClickListener(v -> chooseReleaseFile());
        source.addView(releaseFileButton, new LinearLayout.LayoutParams(-1, -2));
        c.addView(source, ui.lp(-1, -2, 14));

        LinearLayout release = ui.card();
        release.addView(ui.heading("3 · RELEASE TAG"));
        releaseTagInput = ui.field("feature-v1", false);
        release.addView(releaseTagInput);
        TextView tagHint = ui.text("A new tag is suggested from the file name. Reusing a tag adds the file to that release; the same file name is replaced.", 12, Ui.MUTED, false);
        tagHint.setPadding(0, ui.dp(8), 0, ui.dp(12));
        release.addView(tagHint);
        releaseUploadButton = ui.button("Upload directly to GitHub", Ui.CREATE);
        releaseUploadButton.setOnClickListener(v -> startReleaseUpload());
        release.addView(releaseUploadButton, new LinearLayout.LayoutParams(-1, -2));
        c.addView(release, ui.lp(-1, -2, 14));

        releaseProgressBox = ui.card();
        releaseProgressBox.addView(ui.heading("UPLOADING TO GITHUB"));
        releaseBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        releaseBar.setMax(1000);
        releaseBar.setProgressTintList(ColorStateList.valueOf(Ui.RED));
        releaseBar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.STROKE));
        releaseProgressBox.addView(releaseBar, new LinearLayout.LayoutParams(-1, ui.dp(8)));
        releaseProgressText = ui.text("", 12, Ui.MUTED, false);
        releaseProgressText.setPadding(0, ui.dp(10), 0, ui.dp(10));
        releaseProgressBox.addView(releaseProgressText);
        releaseCancelButton = ui.button("Cancel", Ui.DANGER);
        releaseCancelButton.setOnClickListener(v -> { cancel.set(true); setStatus("Cancelling…", Ui.MUTED); });
        releaseProgressBox.addView(releaseCancelButton, new LinearLayout.LayoutParams(-1, -2));
        releaseProgressBox.setVisibility(View.GONE);
        c.addView(releaseProgressBox, ui.lp(-1, -2, 14));

        releaseResultBox = ui.card();
        releaseResultBox.setVisibility(View.GONE);
        c.addView(releaseResultBox, ui.lp(-1, -2, 14));
        return page(c);
    }

    private void chooseReleaseFile() {
        if (gh == null) { alert("Connect with a token first (Account tab)."); selectTab(TAB_ACCOUNT); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_RELEASE_FILE);
    }

    private void startReleaseUpload() {
        if (busy) return;
        if (gh == null) { alert("Connect with a token first (Account tab)."); selectTab(TAB_ACCOUNT); return; }
        final String repo = releaseRepoInput.getText().toString().trim();
        final String tag = releaseTagInput.getText().toString().trim();
        if (!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) { alert("Enter the storage repository as owner/repository."); return; }
        if (!tag.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) { alert("Enter a valid release tag using letters, numbers, dot, dash or underscore."); return; }
        if (releaseFileUri == null || releaseFileSize <= 0) { alert("Choose a file with a known size first."); return; }
        if (releaseFileSize > 500L * 1024L * 1024L) { alert("XCT Patch resources are limited to 500 MB."); return; }
        final Uri uri = releaseFileUri;
        final String name = releaseFileName;
        final long size = releaseFileSize;
        releaseProgressBox.setVisibility(View.VISIBLE);
        releaseResultBox.setVisibility(View.GONE);
        releaseBar.setProgress(0);
        releaseProgressText.setText("Starting…");
        run("Uploading release asset…", false, () -> {
            try {
                ReleaseUploader.Result result = ReleaseUploader.upload(
                        getContentResolver(), gh, repo, tag, uri, name, size,
                        new ReleaseUploader.Listener() {
                            @Override public void stage(String text) {
                                main(() -> releaseProgressText.setText(text));
                            }
                            @Override public void progress(long sent, long total) {
                                main(() -> {
                                    releaseBar.setProgress((int) Math.min(1000, sent * 1000 / Math.max(1, total)));
                                    releaseProgressText.setText(human(sent) + " / " + human(total)
                                            + "  (" + (sent * 100 / Math.max(1, total)) + "%)");
                                });
                            }
                        });
                main(() -> onReleaseUploadDone(result));
            } finally {
                main(() -> releaseProgressBox.setVisibility(View.GONE));
            }
        });
    }

    private void onReleaseUploadDone(ReleaseUploader.Result result) {
        releaseResultBox.removeAllViews();
        releaseResultBox.setVisibility(View.VISIBLE);
        releaseResultBox.addView(ui.heading("DONE"));
        releaseResultBox.addView(ui.text("✓ Uploaded directly to GitHub.", 15, Ui.GREEN, true));
        TextView details = ui.text(
                result.fileName + "\n" + human(result.size)
                        + "\nAsset ID: " + result.assetId
                        + "\nSHA-256: " + result.sha256
                        + "\n\nSend the direct link to the XCT Patch bot when it asks for the resource source.",
                12, Ui.MUTED, false);
        details.setPadding(0, ui.dp(10), 0, ui.dp(12));
        details.setTextIsSelectable(true);
        releaseResultBox.addView(details);
        Button copyLink = ui.button("Copy direct link for the bot", Ui.PRIMARY);
        copyLink.setOnClickListener(v -> copy(result.directUrl));
        releaseResultBox.addView(copyLink, new LinearLayout.LayoutParams(-1, -2));
        Button copyId = ui.button("Copy github:" + result.assetId, Ui.GHOST);
        copyId.setOnClickListener(v -> copy("github:" + result.assetId));
        releaseResultBox.addView(copyId, ui.lp(-1, -2, 8));
        Button share = ui.button("Share direct link", Ui.GHOST);
        share.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, result.directUrl);
            startActivity(Intent.createChooser(send, "Share direct link"));
        });
        releaseResultBox.addView(share, ui.lp(-1, -2, 8));
        setStatus("Release asset uploaded. Copy its direct link to the XCT Patch bot.", Ui.GREEN);
    }

    private View buildReposPage() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(ui.text("Repositories", 24, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button create = ui.button("＋ New", Ui.CREATE);
        create.setOnClickListener(v -> createRepoDialog());
        top.addView(create);
        c.addView(top);
        repoCount = ui.text("", 12, Ui.MUTED, false);
        repoCount.setPadding(0, ui.dp(4), 0, ui.dp(12));
        c.addView(repoCount);

        EditText search = ui.field("Search repositories…", false);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void afterTextChanged(Editable e) { repoQuery = e.toString().trim().toLowerCase(Locale.ROOT); renderRepos(); }
        });
        c.addView(search);

        LinearLayout chips = new LinearLayout(this);
        String[] keys = {"all", "public", "private"};
        String[] labels = {"ALL", "PUBLIC", "PRIVATE"};
        for (int i = 0; i < 3; i++) {
            final String key = keys[i];
            TextView chip = ui.text(labels[i], 11, Ui.MUTED, true);
            chip.setLetterSpacing(.1f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
            chip.setOnClickListener(v -> { repoFilter = key; renderRepos(); });
            filterChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = ui.dp(i < 2 ? 8 : 0);
            chips.addView(chip, lp);
        }
        c.addView(chips, ui.lp(-1, -2, 10));

        repoList = new LinearLayout(this);
        repoList.setOrientation(LinearLayout.VERTICAL);
        c.addView(repoList, ui.lp(-1, -2, 12));
        return page(c);
    }

    private void renderRepos() {
        String[] keys = {"all", "public", "private"};
        for (int i = 0; i < 3; i++) {
            boolean on = keys[i].equals(repoFilter);
            filterChips[i].setTextColor(on ? Color.WHITE : Ui.MUTED);
            filterChips[i].setBackground(on ? ui.grad(new int[]{Ui.RED, Ui.RED2}, GradientDrawable.Orientation.LEFT_RIGHT, 12, 0, 0)
                    : ui.solid(Ui.FIELD, 12, Ui.STROKE, 1));
        }
        repoList.removeAllViews();
        int shown = 0;
        for (final Repo r : repos) {
            if (repoFilter.equals("public") && r.isPrivate) continue;
            if (repoFilter.equals("private") && !r.isPrivate) continue;
            if (!repoQuery.isEmpty() && !r.fullName.toLowerCase(Locale.ROOT).contains(repoQuery)) continue;
            repoList.addView(repoRow(r), ui.lp(-1, -2, shown == 0 ? 0 : 10));
            shown++;
        }
        repoCount.setText(repos.isEmpty() ? "Connect with a token to see your repositories." : shown + " of " + repos.size() + " repositories");
    }

    private View repoRow(final Repo r) {
        LinearLayout row = ui.card();
        row.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = ui.text(r.fullName, 15, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ui.badge(r.isPrivate ? "PRIVATE" : "PUBLIC", r.isPrivate));
        row.addView(top);
        if (!r.description.isEmpty()) {
            TextView d = ui.text(r.description, 12, Ui.MUTED, false);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setPadding(0, ui.dp(4), 0, 0);
            row.addView(d);
        }
        StringBuilder meta = new StringBuilder();
        if (!r.language.isEmpty()) meta.append(r.language).append("  •  ");
        if (r.stars > 0) meta.append("★ ").append(r.stars).append("  •  ");
        meta.append(r.updated);
        if (!r.canPush) meta.append("  •  read-only");
        TextView m = ui.text(meta.toString(), 11, Ui.DIM, false);
        m.setPadding(0, ui.dp(6), 0, 0);
        row.addView(m);
        row.setBackground(ui.rippled(row.getBackground(), 18));
        row.setOnClickListener(v -> repoActions(r));
        return row;
    }

    private void repoActions(final Repo r) {
        String[] items = {"Use for upload", "Open on GitHub", "Copy clone URL",
                r.isPrivate ? "Make public…" : "Make private…", "Delete repository…"};
        dlg().setTitle(r.fullName).setItems(items, (d, which) -> {
            switch (which) {
                case 0: selectRepo(r); selectTab(TAB_UPLOAD); break;
                case 1: openUrl(r.htmlUrl); break;
                case 2: copy(r.cloneUrl); break;
                case 3: confirmVisibility(r); break;
                default: confirmDelete(r);
            }
        }).show();
    }

    private void confirmVisibility(final Repo r) {
        final boolean toPrivate = !r.isPrivate;
        dlg().setTitle(toPrivate ? "Make private?" : "Make public?")
                .setMessage(toPrivate ? r.fullName + " will only be visible to you and collaborators."
                        : "Anyone on the internet will be able to see " + r.fullName + " and all of its history.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(toPrivate ? "Make private" : "Make public", (d, w) ->
                        run("Updating visibility…", false, () -> {
                            JSONObject b = new JSONObject();
                            b.put("private", toPrivate);
                            gh.object("PATCH", "/repos/" + r.fullName, b);
                            reloadRepos("Visibility updated.");
                        })).show();
    }

    private void confirmDelete(final Repo r) {
        final EditText confirm = ui.field("Type " + r.name + " to confirm", false);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        box.addView(confirm, new LinearLayout.LayoutParams(-1, -2));
        dlg().setTitle("Delete " + r.fullName + "?")
                .setMessage("This permanently deletes the repository, its issues and history. It cannot be undone. Your token needs the delete_repo permission.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    if (!confirm.getText().toString().trim().equals(r.name)) { toast("Name did not match — nothing deleted."); return; }
                    run("Deleting repository…", false, () -> {
                        gh.object("DELETE", "/repos/" + r.fullName, null);
                        main(() -> { if (selectedRepo != null && selectedRepo.fullName.equals(r.fullName)) { selectedRepo = null; selectedBranch = ""; updateTargetLabels(); } });
                        reloadRepos("Repository deleted.");
                    });
                }).show();
    }

    private void createRepoDialog() {
        if (gh == null) { alert("Connect with a token first."); selectTab(TAB_ACCOUNT); return; }
        final EditText name = ui.field("repository-name", false);
        final EditText desc = ui.field("Description (optional)", false);
        final Switch priv = ui.toggle("Private repository", true);
        final Switch readme = ui.toggle("Add a README", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        box.addView(name);
        box.addView(desc, ui.lp(-1, -2, 8));
        box.addView(priv, ui.lp(-1, -2, 12));
        box.addView(readme, ui.lp(-1, -2, 8));
        dlg().setTitle("New repository").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", (d, w) -> {
                    final String n = name.getText().toString().trim();
                    if (n.isEmpty()) return;
                    run("Creating repository…", false, () -> {
                        JSONObject b = new JSONObject();
                        b.put("name", n);
                        b.put("description", desc.getText().toString().trim());
                        b.put("private", priv.isChecked());
                        b.put("auto_init", readme.isChecked());
                        JSONObject created = gh.object("POST", "/user/repos", b);
                        final Repo nr = Repo.from(created);
                        reloadRepos("Created " + nr.fullName + ".");
                        main(() -> selectRepoQuiet(nr));
                    });
                }).show();
    }

    

    private void pickRepo() {
        if (gh == null) { alert("Connect with a token first."); selectTab(TAB_ACCOUNT); return; }
        if (repos.isEmpty()) { alert("No repositories yet. Create one in the Repos tab."); return; }
        final ArrayList<Repo> shown = new ArrayList<>(repos);
        final ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
        final Runnable fill = () -> { ad.clear(); for (Repo r : shown) ad.add((r.isPrivate ? "🔒  " : "◉  ") + r.fullName); ad.notifyDataSetChanged(); };
        fill.run();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        EditText search = ui.field("Search…", false);
        box.addView(search);
        ListView list = new ListView(this);
        list.setAdapter(ad);
        box.addView(list, new LinearLayout.LayoutParams(-1, ui.dp(340)));
        final AlertDialog dialog = dlg().setTitle("Choose repository").setView(box).setNegativeButton("Close", null).create();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                String q = e.toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (Repo r : repos) if (q.isEmpty() || r.fullName.toLowerCase(Locale.ROOT).contains(q)) shown.add(r);
                fill.run();
            }
        });
        list.setOnItemClickListener((p, v, pos, id) -> { dialog.dismiss(); selectRepo(shown.get(pos)); });
        dialog.show();
    }

    private void selectRepo(Repo r) {
        if (!r.canPush) { alert("Your token has read-only access to " + r.fullName + "."); return; }
        selectRepoQuiet(r);
    }

    private void selectRepoQuiet(final Repo r) {
        selectedRepo = r;
        selectedBranch = r.branch;
        branches.clear();
        branches.add(r.branch);
        plan = null;
        previewBox.setVisibility(View.GONE);
        resultBox.setVisibility(View.GONE);
        updateTargetLabels();
        run("Loading branches…", false, () -> {
            ArrayList<String> found = new ArrayList<>();
            try {
                for (JSONObject o : gh.paged("/repos/" + r.fullName + "/branches", 5)) found.add(o.optString("name"));
            } catch (GitHub.ApiException e) {
                if (e.code != 409 && e.code != 404) throw e;
            }
            if (found.remove(r.branch) || found.isEmpty()) found.add(0, r.branch);
            final ArrayList<String> list = found;
            main(() -> { branches.clear(); branches.addAll(list); });
            if (folderUri != null) doScan();
        });
    }

    private void pickBranch() {
        if (selectedRepo == null) { alert("Choose a repository first."); return; }
        final String[] items = new String[branches.size() + 1];
        for (int i = 0; i < branches.size(); i++) items[i] = branches.get(i);
        items[branches.size()] = "＋  New branch…";
        dlg().setTitle("Branch").setItems(items, (d, i) -> {
            if (i < branches.size()) {
                selectedBranch = branches.get(i);
                updateTargetLabels();
                if (folderUri != null) scanFolder();
            } else newBranchDialog();
        }).show();
    }

    private void newBranchDialog() {
        final EditText name = ui.field("new-branch-name", false);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));
        final Repo repo = selectedRepo;
        final String from = selectedBranch;
        dlg().setTitle("New branch from " + from).setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Create", (d, w) -> {
                    final String n = name.getText().toString().trim();
                    if (n.isEmpty()) return;
                    run("Creating branch…", false, () -> {
                        JSONObject ref = gh.object("GET", "/repos/" + repo.fullName + "/git/ref/heads/" + GitHub.refPath(from), null);
                        JSONObject b = new JSONObject();
                        b.put("ref", "refs/heads/" + n);
                        b.put("sha", ref.getJSONObject("object").getString("sha"));
                        gh.object("POST", "/repos/" + repo.fullName + "/git/refs", b);
                        main(() -> { branches.add(n); selectedBranch = n; updateTargetLabels(); });
                        if (folderUri != null) doScan();
                    });
                }).show();
    }

    

    private View buildAccountPage() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(ui.text("Account", 24, Ui.TEXT, true));
        TextView sub = ui.text("Your token is encrypted with the Android Keystore and only ever sent to api.github.com.", 13, Ui.MUTED, false);
        sub.setPadding(0, ui.dp(6), 0, ui.dp(14));
        c.addView(sub);

        LinearLayout auth = ui.card();
        auth.addView(ui.heading("GITHUB TOKEN"));
        tokenInput = ui.field("ghp_…  /  github_pat_…", true);
        auth.addView(tokenInput);
        connectButton = ui.button("Connect", Ui.PRIMARY);
        connectButton.setOnClickListener(v -> connect());
        auth.addView(connectButton, ui.lp(-1, -2, 12));
        forgetButton = ui.button("Forget token on this device", Ui.DANGER);
        forgetButton.setOnClickListener(v -> dlg().setMessage("Remove the saved token from this device?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> {
                    TokenVault.clear(this);
                    gh = null; user = null; repos.clear(); selectedRepo = null; selectedBranch = "";
                    tokenInput.setText("");
                    updateTargetLabels(); renderRepos(); updateConn(); accountInfo.setText("");
                    setStatus("Token removed.", Ui.MUTED);
                }).show());
        auth.addView(forgetButton, ui.lp(-1, -2, 8));
        c.addView(auth);

        LinearLayout info = ui.card();
        info.addView(ui.heading("CONNECTION"));
        accountInfo = ui.text("Not connected.", 13, Ui.MUTED, false);
        accountInfo.setLineSpacing(ui.dp(3), 1f);
        info.addView(accountInfo);
        c.addView(info, ui.lp(-1, -2, 14));

        LinearLayout help = ui.card();
        help.addView(ui.heading("TOKEN PERMISSIONS"));
        String[] lines = {
                "Classic token: tick  repo  (add  delete_repo  to delete repositories).",
                "Fine-grained token: Contents → Read & write, Metadata → Read.",
                "Add Administration → Read & write to change visibility or delete.",
                "Creating repositories on a personal account usually needs a classic token."};
        for (String s : lines) {
            TextView t = ui.text("•  " + s, 12, Ui.MUTED, false);
            t.setPadding(0, ui.dp(4), 0, ui.dp(4));
            help.addView(t);
        }
        c.addView(help, ui.lp(-1, -2, 14));
        return page(c);
    }

    private void connect() {
        final String t = tokenInput.getText().toString().trim();
        if (t.isEmpty()) { alert("Enter a GitHub token first."); return; }
        run("Connecting to GitHub…", false, () -> {
            final GitHub g = new GitHub(t, cancel);
            g.notice = s -> main(() -> setStatus(s, Ui.EMBER));
            final JSONObject u = g.object("GET", "/user", null);
            try { TokenVault.save(this, t); } catch (Exception ignored) { }
            final ArrayList<Repo> found = fetchRepos(g);
            final JSONObject rate = safeRate(g);
            main(() -> {
                gh = g; user = u;
                repos.clear(); repos.addAll(found);
                renderRepos(); updateConn(); updateAccount(rate);
                setStatus("Connected as @" + u.optString("login") + " — " + found.size() + " repositories.", Ui.GREEN);
            });
        });
    }

    private JSONObject safeRate(GitHub g) {
        try { return g.object("GET", "/rate_limit", null); } catch (Exception e) { return null; }
    }

    private ArrayList<Repo> fetchRepos(GitHub g) throws Exception {
        ArrayList<Repo> found = new ArrayList<>();
        for (JSONObject o : g.paged("/user/repos?sort=updated&affiliation=owner,collaborator,organization_member", 10)) found.add(Repo.from(o));
        return found;
    }

    private void reloadRepos(String doneMessage) throws Exception {
        final ArrayList<Repo> found = fetchRepos(gh);
        main(() -> { repos.clear(); repos.addAll(found); renderRepos(); setStatus(doneMessage, Ui.GREEN); });
    }

    private void updateConn() {
        boolean on = gh != null && user != null;
        connChip.setText(on ? "● @" + user.optString("login").toUpperCase(Locale.ROOT) : "● OFFLINE");
        connChip.setTextColor(on ? Ui.GREEN : Ui.DIM);
        connChip.setBackground(ui.solid(0x00000000, 20, on ? 0xFF1F5E48 : Ui.STROKE, 1));
    }

    private void updateAccount(JSONObject rate) {
        if (user == null) return;
        int pub = 0, priv = 0;
        for (Repo r : repos) { if (r.isPrivate) priv++; else pub++; }
        StringBuilder b = new StringBuilder();
        b.append("Signed in as  @").append(user.optString("login")).append('\n');
        b.append("Token type:  ").append(gh.isFineGrained() ? "fine-grained" : "classic").append('\n');
        if (!gh.scopes.isEmpty()) b.append("Scopes:  ").append(gh.scopes).append('\n');
        b.append("Repositories:  ").append(pub).append(" public  •  ").append(priv).append(" private");
        if (rate != null) {
            JSONObject core = rate.optJSONObject("resources") == null ? null : rate.optJSONObject("resources").optJSONObject("core");
            if (core != null) b.append('\n').append("API quota:  ").append(core.optInt("remaining")).append(" / ").append(core.optInt("limit")).append(" per hour");
        }
        accountInfo.setText(b.toString());
        accountInfo.setTextColor(Ui.TEXT);
    }

    

    private void run(String label, boolean showProgress, final Task t) {
        if (busy) return;
        busy = true;
        cancel.set(false);
        setStatus(label, Ui.MUTED);
        if (showProgress) {
            bar.setProgress(0);
            progressText.setText("Starting…");
            progressBox.setVisibility(View.VISIBLE);
            resultBox.setVisibility(View.GONE);
        }
        updateEnabled();
        worker.execute(() -> {
            try {
                t.run();
            } catch (GitHub.CancelledException e) {
                main(() -> setStatus("Cancelled.", Ui.MUTED));
            } catch (Exception e) {
                final String m = friendly(e);
                main(() -> setStatus(m, Ui.RED));
            } finally {
                main(() -> { busy = false; progressBox.setVisibility(View.GONE); updateEnabled(); });
            }
        });
    }

    private void updateEnabled() {
        ui.enable(connectButton, !busy);
        ui.enable(folderButton, !busy);
        ui.enable(rescanButton, !busy);
        ui.enable(repoButton, !busy);
        ui.enable(branchButton, !busy);
        if (releaseFileButton != null) ui.enable(releaseFileButton, !busy);
        if (releaseUploadButton != null) ui.enable(releaseUploadButton, !busy);
    }

    private static String friendly(Exception e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        String low = m.toLowerCase(Locale.ROOT);
        if (low.contains("bad credentials") || low.contains("invalid or expired")) return "Error: the token is invalid or expired.";
        if (low.contains("resource not accessible")) return "Error: " + m + " — check the token permissions (Account tab).";
        if (low.contains("not a fast forward") || low.contains("fast forward")) return "Error: the branch changed on GitHub meanwhile — rescan and try again.";
        if (low.contains("unable to resolve host") || low.contains("failed to connect")) return "Error: no internet connection.";
        return "Error: " + m;
    }

    private void main(Runnable r) { runOnUiThread(r); }

    private void setStatus(String s, int color) { statusText.setText(s); statusText.setTextColor(color); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void alert(String s) { dlg().setMessage(s).setPositiveButton("OK", null).show(); }

    private AlertDialog.Builder dlg() { return new AlertDialog.Builder(this, R.style.XctDialog); }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { toast("Cannot open link."); }
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) { cm.setPrimaryClip(ClipData.newPlainText("clone url", text)); toast("Copied."); }
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }

    private static String sample(List<String> items) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(3, items.size()); i++) { if (i > 0) b.append(", "); b.append(items.get(i)); }
        if (items.size() > 3) b.append(" …");
        return b.toString();
    }

    @Override protected void onDestroy() { super.onDestroy(); cancel.set(true); worker.shutdownNow(); }
}
