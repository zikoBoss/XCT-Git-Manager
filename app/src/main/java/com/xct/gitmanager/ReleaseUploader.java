package com.xct.gitmanager;

import android.content.ContentResolver;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Uploads one large file directly from the phone to a GitHub Release.
 * The XCT Patch VPS is not involved in the transfer at all.
 */
final class ReleaseUploader {
    interface Listener {
        void stage(String text);
        void progress(long sent, long total);
    }

    static final class Result {
        final long assetId;
        final long releaseId;
        final String fileName;
        final long size;
        final String sha256;
        final String directUrl;
        final String browserUrl;

        Result(long assetId, long releaseId, String fileName, long size,
               String sha256, String directUrl, String browserUrl) {
            this.assetId = assetId;
            this.releaseId = releaseId;
            this.fileName = fileName;
            this.size = size;
            this.sha256 = sha256;
            this.directUrl = directUrl;
            this.browserUrl = browserUrl;
        }
    }

    static Result upload(ContentResolver resolver, GitHub gh, String repoFullName,
                         String tag, Uri fileUri, String fileName, long fileSize,
                         Listener listener) throws Exception {
        listener.stage("Preparing GitHub Release " + tag + "…");
        JSONObject release = getOrCreateRelease(gh, repoFullName, tag);
        long releaseId = release.getLong("id");

        JSONArray assets = release.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject old = assets.getJSONObject(i);
                if (fileName.equals(old.optString("name"))) {
                    listener.stage("Replacing the existing file with the same name…");
                    gh.object("DELETE", "/repos/" + repoFullName + "/releases/assets/" + old.getLong("id"), null);
                }
            }
        }

        String uploadUrl = release.getString("upload_url").split("\\{", 2)[0]
                + "?name=" + GitHub.enc(fileName);
        listener.stage("Uploading directly to GitHub…");
        Uploaded uploaded = streamUpload(resolver, gh, uploadUrl, fileUri, fileSize, listener);
        JSONObject asset = uploaded.asset;
        String digest = asset.optString("digest", "");
        String sha = digest.toLowerCase().startsWith("sha256:")
                ? digest.substring("sha256:".length()).toLowerCase()
                : uploaded.sha256;
        String direct = "https://github.com/" + repoFullName + "/releases/download/"
                + GitHub.enc(tag) + "/" + GitHub.enc(fileName);
        return new Result(
                asset.getLong("id"), releaseId, fileName, fileSize, sha,
                direct, asset.optString("browser_download_url", direct));
    }

    private static JSONObject getOrCreateRelease(GitHub gh, String repo, String tag) throws Exception {
        try {
            return gh.object("GET", "/repos/" + repo + "/releases/tags/" + GitHub.enc(tag), null);
        } catch (GitHub.ApiException e) {
            if (e.code != 404) throw e;
        }
        JSONObject body = new JSONObject();
        body.put("tag_name", tag);
        body.put("name", tag);
        body.put("body", "XCT Patch resource storage. Download only through patch.xct.codes.");
        body.put("draft", false);
        body.put("prerelease", false);
        try {
            return gh.object("POST", "/repos/" + repo + "/releases", body);
        } catch (GitHub.ApiException e) {
            if (e.code != 422) throw e;
            // Empty repositories cannot have release tags until they contain
            // an initial commit. Create a README once, then retry.
            JSONObject readme = new JSONObject();
            readme.put("message", "Initialize XCT Patch resource storage");
            readme.put("content", java.util.Base64.getEncoder().encodeToString(
                    "# XCT Patch Resources\n\nPrivate release-asset storage for XCT Patch.\n"
                            .getBytes(StandardCharsets.UTF_8)));
            try {
                gh.object("PUT", "/repos/" + repo + "/contents/README.md", readme);
            } catch (GitHub.ApiException initError) {
                if (initError.code != 422) throw initError;
            }
            return gh.object("POST", "/repos/" + repo + "/releases", body);
        }
    }

    private static final class Uploaded {
        final JSONObject asset;
        final String sha256;
        Uploaded(JSONObject asset, String sha256) { this.asset = asset; this.sha256 = sha256; }
    }

    private static Uploaded streamUpload(ContentResolver resolver, GitHub gh, String uploadUrl,
                                         Uri fileUri, long fileSize, Listener listener) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(uploadUrl).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(30000);
        c.setReadTimeout(120000);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(fileSize);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("Authorization", "Bearer " + gh.token());
        c.setRequestProperty("User-Agent", "XCT-Git-Manager");
        c.setRequestProperty("Content-Type", "application/octet-stream");

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long sent = 0;
        InputStream raw = resolver.openInputStream(fileUri);
        if (raw == null) throw new Exception("Cannot open the selected file.");
        try (InputStream in = new BufferedInputStream(raw, 1024 * 1024);
             OutputStream out = c.getOutputStream()) {
            byte[] buffer = new byte[1024 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                gh.checkCancel();
                digest.update(buffer, 0, n);
                out.write(buffer, 0, n);
                sent += n;
                listener.progress(sent, fileSize);
            }
            out.flush();
        }
        if (sent != fileSize) {
            c.disconnect();
            throw new Exception("File size changed during upload.");
        }
        int code = c.getResponseCode();
        String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        if (code < 200 || code >= 300) {
            String message = text;
            try { message = new JSONObject(text).optString("message", text); } catch (Exception ignored) { }
            throw new GitHub.ApiException(code, "GitHub upload failed (" + code + "): " + message);
        }
        StringBuilder sha = new StringBuilder();
        for (byte b : digest.digest()) sha.append(String.format("%02x", b));
        return new Uploaded(new JSONObject(text), sha.toString());
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int n;
            while ((n = r.read(buffer)) != -1) b.append(buffer, 0, n);
        }
        return b.toString();
    }
}
