package com.xct.gitmanager;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;


final class Scanner {
    static final class FileEntry {
        String path; Uri uri; long size; String sha; boolean sensitive;
    }

    static final class Result {
        final ArrayList<FileEntry> files = new ArrayList<>();
        final ArrayList<String> sensitiveSkipped = new ArrayList<>();
        int ignored;
        long bytes;
    }

    interface Progress { void files(int count); }

    private static final class Child { String id, name, mime; long size; }

    private static final Set<String> JUNK_DIRS = new HashSet<>(Arrays.asList(
            "node_modules", ".gradle", ".idea", "__pycache__", ".venv", "venv", ".cxx",
            ".externalNativeBuild", "captures", "Pods", "DerivedData", ".dart_tool",
            ".pytest_cache", ".mypy_cache", ".next", ".parcel-cache"));

    private final ContentResolver cr;
    private final boolean smart, includeSensitive;
    private final Progress progress;
    private final AtomicBoolean cancel;
    private final Result res = new Result();

    Scanner(ContentResolver cr, boolean smart, boolean includeSensitive, Progress progress, AtomicBoolean cancel) {
        this.cr = cr; this.smart = smart; this.includeSensitive = includeSensitive; this.progress = progress; this.cancel = cancel;
    }

    Result scan(Uri tree) throws Exception {
        walk(tree, DocumentsContract.getTreeDocumentId(tree), "", new ArrayList<IgnoreRules>());
        return res;
    }

    private void walk(Uri tree, String docId, String path, ArrayList<IgnoreRules> stack) throws Exception {
        if (cancel.get()) throw new GitHub.CancelledException();
        ArrayList<Child> kids = list(tree, docId);
        int pushed = 0;
        boolean gradle = false;
        for (Child k : kids) {
            if (k.name.equals("build.gradle") || k.name.equals("build.gradle.kts")) gradle = true;
            if (smart && k.name.equals(".gitignore") && !isDir(k)) {
                stack.add(new IgnoreRules(path.isEmpty() ? "" : path + "/", readText(tree, k)));
                pushed++;
            }
        }
        for (Child k : kids) {
            String name = k.name;
            if (name.equals(".git") || name.equals(".DS_Store") || name.equals("Thumbs.db")) continue;
            boolean dir = isDir(k);
            String rel = path.isEmpty() ? name : path + "/" + name;
            if (smart && shouldIgnore(stack, rel, name, dir, gradle)) { res.ignored++; continue; }
            if (dir) {
                walk(tree, k.id, rel, stack);
            } else {
                boolean sens = isSensitive(name);
                if (sens && !includeSensitive) { res.sensitiveSkipped.add(rel); continue; }
                FileEntry f = new FileEntry();
                f.path = rel;
                f.uri = DocumentsContract.buildDocumentUriUsingTree(tree, k.id);
                f.sensitive = sens;
                hash(f, k.size);
                res.files.add(f);
                res.bytes += f.size;
                progress.files(res.files.size());
            }
        }
        for (int i = 0; i < pushed; i++) stack.remove(stack.size() - 1);
    }

    private boolean shouldIgnore(ArrayList<IgnoreRules> stack, String rel, String name, boolean dir, boolean gradle) {
        if (dir) {
            if (JUNK_DIRS.contains(name)) return true;
            if (gradle && name.equals("build")) return true;
        } else if (name.equals("local.properties") || name.endsWith(".iml") || name.endsWith(".pyc")) {
            return true;
        }
        int decision = 0;
        for (IgnoreRules r : stack) {
            int m = r.match(rel, dir);
            if (m != 0) decision = m;
        }
        return decision == 1;
    }

    static boolean isSensitive(String name) {
        String n = name.toLowerCase();
        return n.equals(".env") || n.startsWith(".env.") || n.endsWith(".pem") || n.endsWith(".key")
                || n.endsWith(".keystore") || n.endsWith(".jks") || n.endsWith(".p12") || n.endsWith(".pfx")
                || n.equals("id_rsa") || n.equals("id_ed25519");
    }

    private static boolean isDir(Child k) { return DocumentsContract.Document.MIME_TYPE_DIR.equals(k.mime); }

    private ArrayList<Child> list(Uri tree, String docId) throws Exception {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        String[] proj = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE};
        ArrayList<Child> out = new ArrayList<>();
        try (Cursor c = cr.query(children, proj, null, null, null)) {
            if (c == null) throw new IOException("Cannot read the selected folder.");
            while (c.moveToNext()) {
                Child k = new Child();
                k.id = c.getString(0); k.name = c.getString(1); k.mime = c.getString(2);
                k.size = c.isNull(3) ? -1 : c.getLong(3);
                if (k.name != null) out.add(k);
            }
        }
        Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    private String readText(Uri tree, Child k) {
        try (InputStream in = cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, k.id))) {
            if (in == null) return "";
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1 && bo.size() < 512 * 1024) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    
    private void hash(FileEntry f, long declared) throws Exception {
        long size = declared >= 0 ? declared : countBytes(f.uri);
        for (int attempt = 0; attempt < 2; attempt++) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(("blob " + size + "\0").getBytes(StandardCharsets.US_ASCII));
            long n = 0;
            try (InputStream in = cr.openInputStream(f.uri)) {
                if (in == null) throw new IOException("Cannot open " + f.path);
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) != -1) { md.update(buf, 0, r); n += r; }
            }
            if (n == size) {
                StringBuilder sb = new StringBuilder();
                for (byte b : md.digest()) sb.append(String.format("%02x", b));
                f.size = size; f.sha = sb.toString();
                return;
            }
            size = n;
        }
        throw new IOException("File changed while reading: " + f.path);
    }

    private long countBytes(Uri uri) throws IOException {
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IOException("Cannot open file");
            byte[] buf = new byte[64 * 1024];
            long n = 0;
            int r;
            while ((r = in.read(buf)) != -1) n += r;
            return n;
        }
    }
}
