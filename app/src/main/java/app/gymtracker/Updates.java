package app.gymtracker;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

final class Updates {
    static final String APK = "GymTracker.apk";
    private static final int MAX_APK = 25 * 1024 * 1024;

    static final class Release {
        final String version, notes, apkUrl, hash;
        Release(String version, String notes, String apkUrl, String hash) {
            this.version = version; this.notes = notes; this.apkUrl = apkUrl; this.hash = hash;
        }
    }

    static boolean validRepo(String repo) {
        return repo.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}")
            && !repo.endsWith("/.") && !repo.endsWith("/..");
    }

    static Release latest(String repo, String installed) throws Exception {
        if (!validRepo(repo)) throw new IllegalArgumentException("Invalid repository");
        HttpsURLConnection connection = connect("https://api.github.com/repos/" + repo + "/releases/latest");
        JSONObject json;
        try (InputStream stream = connection.getInputStream()) {
            json = new JSONObject(WorkoutFiles.read(stream, 1024 * 1024));
        } finally { connection.disconnect(); }
        String version = json.getString("tag_name");
        if (compareVersions(version, installed) <= 0) return null;
        JSONArray assets = json.getJSONArray("assets");
        JSONObject apk = null, sha = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (APK.equals(asset.optString("name"))) apk = asset;
            if ((APK + ".sha256").equals(asset.optString("name"))) sha = asset;
        }
        if (apk == null) throw new IllegalStateException("The release does not contain " + APK);
        String digest = apk.optString("digest");
        String hash;
        if (digest.matches("sha256:[0-9a-fA-F]{64}")) hash = digest.substring(7);
        else {
            if (sha == null) throw new IllegalStateException("The release is missing a SHA-256 checksum");
            HttpsURLConnection checksum = connect(assetUrl(repo, sha));
            try (InputStream stream = checksum.getInputStream()) {
                hash = WorkoutFiles.read(stream, 1024).trim().split("\\s+")[0];
            } finally { checksum.disconnect(); }
            if (!hash.matches("[0-9a-fA-F]{64}")) throw new IllegalStateException("Invalid release checksum");
        }
        String notes = json.optString("body", "").trim();
        if (notes.length() > 1200) notes = notes.substring(0, 1200) + "…";
        return new Release(version, notes, assetUrl(repo, apk), hash);
    }

    static int compareVersions(String a, String b) {
        String[] left = components(a), right = components(b);
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int x = i < left.length ? Integer.parseInt(left[i]) : 0;
            int y = i < right.length ? Integer.parseInt(right[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private static String[] components(String version) {
        if (!version.matches("v?[0-9]{1,8}(\\.[0-9]{1,8}){0,2}")) throw new IllegalArgumentException("Invalid release version");
        return version.replaceFirst("^v", "").split("\\.");
    }

    private static String assetUrl(String repo, JSONObject asset) throws Exception {
        String url = asset.getString("browser_download_url");
        if (!url.startsWith("https://github.com/" + repo + "/releases/download/")) {
            throw new IllegalStateException("Unexpected download link");
        }
        return url;
    }

    private static HttpsURLConnection connect(String destination) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(destination).openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("User-Agent", "GymTracker-Android");
        return connection;
    }

    static void download(Context context, Release release) throws Exception {
        File output = new File(context.getCacheDir(), APK);
        File pending = File.createTempFile("update-", ".apk", context.getCacheDir());
        try {
            HttpsURLConnection connection = connect(release.apkUrl);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = connection.getInputStream(); FileOutputStream stream = new FileOutputStream(pending)) {
                byte[] buffer = new byte[8192];
                int count, total = 0;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_APK) throw new IllegalStateException("Download too large");
                    digest.update(buffer, 0, count);
                    stream.write(buffer, 0, count);
                }
            } finally { connection.disconnect(); }
            StringBuilder hex = new StringBuilder();
            for (byte value : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            if (!release.hash.equalsIgnoreCase(hex.toString())) throw new IllegalStateException("APK checksum did not match");
            verifyPackage(context, pending, release.version);
            if (!pending.renameTo(output)) throw new IllegalStateException("Could not save the update");
        } finally { if (pending.exists()) pending.delete(); }
    }

    @SuppressWarnings("deprecation")
    private static void verifyPackage(Context context, File apk, String releaseVersion) throws Exception {
        PackageManager manager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo candidate = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
        if (candidate == null || !installed.packageName.equals(candidate.packageName)
                || candidate.versionName == null || compareVersions(candidate.versionName, releaseVersion) != 0
                || versionCode(candidate) <= versionCode(installed)) throw new IllegalStateException("APK package or version did not match");
        if (!Arrays.equals(signers(installed), signers(candidate)) || signers(candidate) == null) {
            throw new IllegalStateException("APK signature did not match the installed app");
        }
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return info.signatures;
        return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
    }
}
