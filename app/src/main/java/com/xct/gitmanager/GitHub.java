package com.xct.gitmanager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;


final class GitHub {
    static final String API = "https://api.github.com";

    static class ApiException extends Exception {
        final int code;
        ApiException(int code, String msg) { super(msg); this.code = code; }
    }

    static class CancelledException extends Exception {
        CancelledException() { super("Cancelled"); }
    }

    interface Notice { void say(String s); }

    static final class Response {
        final int code; final String text;
        Response(int code, String text) { this.code = code; this.text = text; }
    }

    private static final class Bytes implements HttpBody {
        private final byte[] b;
        Bytes(byte[] b) { this.b = b; }
        @Override public long length() { return b.length; }
        @Override public void write(OutputStream o) throws IOException { o.write(b); }
    }

    private final String token;
    private final AtomicBoolean cancel;
    volatile Notice notice;
    volatile String scopes = "";
    volatile int rateRemaining = -1, rateLimit = -1;

    GitHub(String token, AtomicBoolean cancel) { this.token = token; this.cancel = cancel; }

    String token() { return token; }

    boolean isFineGrained() { return token.startsWith("github_pat_"); }

    void checkCancel() throws CancelledException { if (cancel.get()) throw new CancelledException(); }

    JSONObject object(String method, String path, JSONObject json) throws Exception {
        Response r = call(method, path, json == null ? null : new Bytes(json.toString().getBytes(StandardCharsets.UTF_8)));
        return r.text.isEmpty() ? new JSONObject() : new JSONObject(r.text);
    }

    List<JSONObject> paged(String path, int maxPages) throws Exception {
        ArrayList<JSONObject> out = new ArrayList<>();
        for (int page = 1; page <= maxPages; page++) {
            Response r = call("GET", path + (path.contains("?") ? "&" : "?") + "per_page=100&page=" + page, null);
            JSONArray a = new JSONArray(r.text);
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
            if (a.length() < 100) break;
        }
        return out;
    }

    
    String blob(String repoFullName, BlobBody.Source src, long size) throws Exception {
        Response r = call("POST", "/repos/" + repoFullName + "/git/blobs", new BlobBody(src, size));
        return new JSONObject(r.text).getString("sha");
    }

    Response call(String method, String path, HttpBody body) throws Exception {
        int attempt = 0;
        while (true) {
            checkCancel();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(API + path).openConnection();
                c.setRequestMethod(method);
                c.setConnectTimeout(20000);
                c.setReadTimeout(120000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                c.setRequestProperty("Authorization", "Bearer " + token);
                c.setRequestProperty("User-Agent", "XCT-Git-Manager");
                if (body != null) {
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(body.length());
                    try (OutputStream o = c.getOutputStream()) { body.write(o); }
                }
                int code = c.getResponseCode();
                String sc = c.getHeaderField("X-OAuth-Scopes");
                if (sc != null) scopes = sc;
                String rem = c.getHeaderField("X-RateLimit-Remaining"), lim = c.getHeaderField("X-RateLimit-Limit");
                try { if (rem != null) rateRemaining = Integer.parseInt(rem.trim()); if (lim != null) rateLimit = Integer.parseInt(lim.trim()); } catch (NumberFormatException ignored) { }
                String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
                if (code >= 200 && code < 300) return new Response(code, text);
                long wait = retryDelay(code, text, c, attempt);
                if (wait > 0) { attempt++; pause(wait, "GitHub asked us to slow down"); continue; }
                throw new ApiException(code, errorMessage(code, text));
            } catch (IOException e) {
                String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
                if (m.contains("authentication challenge")) throw new ApiException(401, "Invalid or expired token (401).");
                if (attempt >= 4) throw e;
                attempt++;
                pause(Math.min(20000, 1500L << attempt), "Connection problem, retrying");
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    private long retryDelay(int code, String text, HttpURLConnection c, int attempt) {
        if (attempt >= 5) return 0;
        if (code >= 500) return Math.min(30000, 1000L << attempt);
        if (code == 429 || code == 403) {
            String ra = c.getHeaderField("Retry-After");
            if (ra != null) {
                try { return Math.min(120000, Long.parseLong(ra.trim()) * 1000 + 500); } catch (NumberFormatException ignored) { }
            }
            String rem = c.getHeaderField("X-RateLimit-Remaining"), reset = c.getHeaderField("X-RateLimit-Reset");
            if ("0".equals(rem) && reset != null) {
                try {
                    long ms = Long.parseLong(reset.trim()) * 1000 - System.currentTimeMillis() + 1000;
                    return ms > 0 && ms <= 10 * 60 * 1000L ? ms : 0;
                } catch (NumberFormatException ignored) { }
            }
            String t = text.toLowerCase();
            if (t.contains("secondary rate limit") || t.contains("abuse")) return 60000;
        }
        return 0;
    }

    private void pause(long ms, String why) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            Notice n = notice;
            if (n != null) n.say(why + " — waiting " + (left / 1000 + 1) + "s");
            checkCancel();
            Thread.sleep(Math.min(left, 1000));
        }
    }

    private static String errorMessage(int code, String text) {
        String msg = "GitHub API error (" + code + ")";
        try {
            JSONObject o = new JSONObject(text);
            msg = o.optString("message", msg);
            JSONArray errs = o.optJSONArray("errors");
            if (errs != null && errs.length() > 0) {
                Object first = errs.get(0);
                String d = first instanceof JSONObject ? ((JSONObject) first).optString("message", "") : String.valueOf(first);
                if (!d.isEmpty()) msg += " (" + d + ")";
            }
        } catch (Exception ignored) { }
        return msg;
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder b = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) b.append(buf, 0, n);
            return b.toString();
        }
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    
    static String refPath(String branch) {
        String[] parts = branch.split("/");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append('/');
            b.append(enc(parts[i]));
        }
        return b.toString();
    }
}
