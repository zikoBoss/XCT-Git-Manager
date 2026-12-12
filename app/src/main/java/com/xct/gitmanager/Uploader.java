package com.xct.gitmanager;

import android.content.ContentResolver;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;







final class Uploader {
    static final int INLINE_MAX = 64 * 1024, WAVE = 40, THREADS = 3;
    static final long MAX_FILE = 100L * 1024 * 1024;

    interface Listener { void stage(String s); void progress(int done, int total); }

    static final class Plan {
        String parentSha = "", baseTree = "";
        boolean emptyRepo, truncated;
        final HashMap<String, String> remoteSha = new HashMap<>(), remoteMode = new HashMap<>();
        final ArrayList<Scanner.FileEntry> files = new ArrayList<>();
        final ArrayList<String> oversize = new ArrayList<>();
        int added, changed, unchanged;
        long uploadBytes;
    }

    static Plan plan(GitHub gh, Repo repo, String branch, List<Scanner.FileEntry> files) throws Exception {
        Plan p = new Plan();
        String base = "/repos/" + repo.fullName;
        try {
            loadHead(gh, base, branch, p);
            JSONObject tree = gh.object("GET", base + "/git/trees/" + p.baseTree + "?recursive=1", null);
            p.truncated = tree.optBoolean("truncated");
            JSONArray arr = tree.optJSONArray("tree");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    if ("blob".equals(e.optString("type"))) {
                        p.remoteSha.put(e.getString("path"), e.getString("sha"));
                        p.remoteMode.put(e.getString("path"), e.optString("mode", "100644"));
                    }
                }
            }
        } catch (GitHub.ApiException e) {
            if (e.code == 409) p.emptyRepo = true;
            else if (e.code == 404) throw new Exception("Branch \"" + branch + "\" was not found in " + repo.fullName + ".");
            else throw e;
        }
        for (Scanner.FileEntry f : files) {
            if (f.size > MAX_FILE) { p.oversize.add(f.path); continue; }
            String old = p.remoteSha.get(f.path);
            if (old == null) p.added++;
            else if (old.equals(f.sha)) p.unchanged++;
            else p.changed++;
            if (old == null || !old.equals(f.sha)) p.uploadBytes += f.size;
            p.files.add(f);
        }
        return p;
    }

    private static void loadHead(GitHub gh, String base, String branch, Plan p) throws Exception {
        JSONObject ref = gh.object("GET", base + "/git/ref/heads/" + GitHub.refPath(branch), null);
        p.parentSha = ref.getJSONObject("object").getString("sha");
        p.baseTree = gh.object("GET", base + "/git/commits/" + p.parentSha, null).getJSONObject("tree").getString("sha");
    }

    
    static String execute(ContentResolver cr, GitHub gh, Repo repo, String branch, Plan p, boolean replace,
                          String message, Listener l) throws Exception {
        String base = "/repos/" + repo.fullName;
        String initFile = null;
        if (p.emptyRepo) {
            l.stage("Initializing empty repository…");
            JSONObject b = new JSONObject();
            b.put("message", "Initialize repository");
            b.put("content", java.util.Base64.getEncoder().encodeToString("XCT\n".getBytes(StandardCharsets.UTF_8)));
            gh.object("PUT", base + "/contents/.xct-init", b);
            initFile = ".xct-init";
            loadHead(gh, base, branch, p);
        }

        ArrayList<Scanner.FileEntry> todo = new ArrayList<>();
        for (Scanner.FileEntry f : p.files) {
            boolean same = f.sha.equals(p.remoteSha.get(f.path));
            if (same && !replace) continue;
            todo.add(f);
        }
        if (todo.isEmpty()) return null;

        String current = replace ? null : p.baseTree;
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        int done = 0;
        try {
            l.stage("Uploading files…");
            for (int start = 0; start < todo.size(); start += WAVE) {
                gh.checkCancel();
                List<Scanner.FileEntry> wave = todo.subList(start, Math.min(todo.size(), start + WAVE));
                ArrayList<Future<JSONObject>> futures = new ArrayList<>();
                for (final Scanner.FileEntry f : wave) {
                    final boolean reuse = f.sha.equals(p.remoteSha.get(f.path));
                    futures.add(pool.submit(() -> entry(cr, gh, repo, f, p, reuse)));
                }
                JSONArray entries = new JSONArray();
                if (start == 0 && initFile != null && !replace && !hasPath(todo, initFile)) {
                    JSONObject del = new JSONObject();
                    del.put("path", initFile); del.put("mode", "100644"); del.put("type", "blob"); del.put("sha", JSONObject.NULL);
                    entries.put(del);
                }
                for (Future<JSONObject> fu : futures) {
                    try { entries.put(fu.get()); }
                    catch (ExecutionException e) { throw unwrap(e); }
                    done++;
                    l.progress(done, todo.size());
                }
                JSONObject tb = new JSONObject();
                if (current != null) tb.put("base_tree", current);
                tb.put("tree", entries);
                current = gh.object("POST", base + "/git/trees", tb).getString("sha");
            }
        } finally {
            pool.shutdownNow();
        }

        l.stage("Creating commit…");
        JSONObject cb = new JSONObject();
        cb.put("message", message);
        cb.put("tree", current);
        cb.put("parents", new JSONArray().put(p.parentSha));
        JSONObject commit = gh.object("POST", base + "/git/commits", cb);
        String sha = commit.getString("sha");
        JSONObject ub = new JSONObject();
        ub.put("sha", sha);
        ub.put("force", false);
        l.stage("Updating branch…");
        gh.object("PATCH", base + "/git/refs/heads/" + GitHub.refPath(branch), ub);
        return commit.optString("html_url", "https://github.com/" + repo.fullName + "/commit/" + sha);
    }

    private static JSONObject entry(ContentResolver cr, GitHub gh, Repo repo, Scanner.FileEntry f, Plan p, boolean reuse) throws Exception {
        String mode = p.remoteMode.get(f.path);
        if (!"100755".equals(mode)) mode = "100644";
        JSONObject e = new JSONObject();
        e.put("path", f.path); e.put("mode", mode); e.put("type", "blob");
        if (reuse) { e.put("sha", f.sha); return e; }
        BlobBody.Source src = source(cr, f.uri);
        if (f.size > 0 && f.size <= INLINE_MAX) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) f.size);
            try (InputStream in = src.open()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) bo.write(buf, 0, n);
            }
            byte[] data = bo.toByteArray();
            String text = data.length == f.size ? strictUtf8(data) : null;
            if (text != null) { e.put("content", text); return e; }
        }
        e.put("sha", gh.blob(repo.fullName, src, f.size));
        return e;
    }

    private static BlobBody.Source source(ContentResolver cr, Uri uri) {
        return () -> {
            InputStream in = cr.openInputStream(uri);
            if (in == null) throw new IOException("Cannot open file");
            return in;
        };
    }

    private static String strictUtf8(byte[] b) {
        try {
            String s = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b)).toString();
            return s.indexOf('\0') >= 0 ? null : s;
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static boolean hasPath(List<Scanner.FileEntry> files, String path) {
        for (Scanner.FileEntry f : files) if (f.path.equals(path)) return true;
        return false;
    }

    private static Exception unwrap(ExecutionException e) {
        Throwable t = e.getCause();
        return t instanceof Exception ? (Exception) t : new Exception(t);
    }
}
