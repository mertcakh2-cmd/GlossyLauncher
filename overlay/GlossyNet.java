package com.glossy.launcher;

import android.content.Context;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class GlossyNet {
    static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return s; }
    }

    private static HttpURLConnection open(String url, String apiKey) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "GlossyLauncher/1.0");
        if (apiKey != null && !apiKey.isEmpty()) c.setRequestProperty("x-api-key", apiKey);
        int code = c.getResponseCode();
        if (code >= 400) throw new IOException("HTTP " + code);
        return c;
    }

    static String get(String url, String apiKey) throws IOException {
        HttpURLConnection c = open(url, apiKey);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    static void download(String url, File dest) throws IOException {
        if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
        HttpURLConnection c = open(url, null);
        File tmp = new File(dest.getPath() + ".part");
        InputStream in = c.getInputStream();
        OutputStream out = new FileOutputStream(tmp);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.close();
        in.close();
        if (dest.exists()) dest.delete();
        tmp.renameTo(dest);
    }

    static String read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    static void write(File f, String s) throws IOException {
        OutputStream out = new FileOutputStream(f);
        out.write(s.getBytes("UTF-8"));
        out.close();
    }
}

final class ModItem {
    final String id, title, desc, source;
    final long downloads;
    ModItem(String id, String title, String desc, long downloads, String source) {
        this.id = id; this.title = title; this.desc = desc; this.downloads = downloads; this.source = source;
    }
}

/** Modrinth + CurseForge. */
final class GlossyMods {
    private static int loaderType(String l) {
        if ("forge".equals(l)) return 1;
        if ("fabric".equals(l)) return 4;
        if ("quilt".equals(l)) return 5;
        if ("neoforge".equals(l)) return 6;
        return 0;
    }

    static List<ModItem> modrinth(String q, String type, String mc, String loader) throws Exception {
        List<String> facets = new ArrayList<>();
        facets.add("[\"project_type:" + type + "\"]");
        if (!mc.isEmpty()) facets.add("[\"versions:" + mc + "\"]");
        if (type.equals("mod") && !loader.isEmpty()) facets.add("[\"categories:" + loader + "\"]");
        String url = "https://api.modrinth.com/v2/search?query=" + GlossyNet.enc(q) + "&limit=40&index="
                + (q.isEmpty() ? "downloads" : "relevance")
                + "&facets=" + GlossyNet.enc("[" + TextUtils.join(",", facets) + "]");
        JSONArray hits = new JSONObject(GlossyNet.get(url, null)).getJSONArray("hits");
        List<ModItem> out = new ArrayList<>();
        for (int i = 0; i < hits.length(); i++) {
            JSONObject o = hits.getJSONObject(i);
            out.add(new ModItem(o.getString("project_id"), o.optString("title", "?"), o.optString("description", ""),
                    o.optLong("downloads", 0), "modrinth"));
        }
        return out;
    }

    static String installModrinth(String id, String mc, String loader, String type, File dir, Set<String> seen, int depth) throws Exception {
        if (!seen.add(id)) return "";
        String url = "https://api.modrinth.com/v2/project/" + id + "/version?game_versions=" + GlossyNet.enc("[\"" + mc + "\"]")
                + (type.equals("mod") ? "&loaders=" + GlossyNet.enc("[\"" + loader + "\"]") : "");
        JSONArray arr = new JSONArray(GlossyNet.get(url, null));
        if (arr.length() == 0) throw new IOException("No compatible version for " + mc);
        JSONObject v = arr.getJSONObject(0);
        JSONArray files = v.getJSONArray("files");
        JSONObject f = files.getJSONObject(0);
        for (int i = 0; i < files.length(); i++) {
            if (files.getJSONObject(i).optBoolean("primary")) f = files.getJSONObject(i);
        }
        String name = f.getString("filename");
        GlossyNet.download(f.getString("url"), new File(dir, name));
        if (depth < 2) {
            JSONArray deps = v.optJSONArray("dependencies");
            if (deps != null) {
                for (int i = 0; i < deps.length(); i++) {
                    JSONObject d = deps.getJSONObject(i);
                    if ("required".equals(d.optString("dependency_type")) && !d.isNull("project_id")) {
                        try { installModrinth(d.getString("project_id"), mc, loader, type, dir, seen, depth + 1); }
                        catch (Exception ignored) { }
                    }
                }
            }
        }
        return name;
    }

    static List<ModItem> curse(String key, String q, int classId, String mc, String loader) throws Exception {
        int lt = loaderType(loader);
        String url = "https://api.curseforge.com/v1/mods/search?gameId=432&classId=" + classId
                + "&pageSize=40&sortField=2&sortOrder=desc&searchFilter=" + GlossyNet.enc(q)
                + (mc.isEmpty() ? "" : "&gameVersion=" + GlossyNet.enc(mc))
                + (classId == 6 && lt > 0 ? "&modLoaderType=" + lt : "");
        JSONArray data = new JSONObject(GlossyNet.get(url, key)).getJSONArray("data");
        List<ModItem> out = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject o = data.getJSONObject(i);
            out.add(new ModItem(String.valueOf(o.getLong("id")), o.optString("name", "?"), o.optString("summary", ""),
                    (long) o.optDouble("downloadCount", 0), "curse"));
        }
        return out;
    }

    static String installCurse(String key, String id, String mc, String loader, int classId, File dir) throws Exception {
        int lt = loaderType(loader);
        String url = "https://api.curseforge.com/v1/mods/" + id + "/files?gameVersion=" + GlossyNet.enc(mc) + "&pageSize=1"
                + (classId == 6 && lt > 0 ? "&modLoaderType=" + lt : "");
        JSONArray data = new JSONObject(GlossyNet.get(url, key)).getJSONArray("data");
        if (data.length() == 0) throw new IOException("No compatible file for " + mc);
        JSONObject d = data.getJSONObject(0);
        long fid = d.getLong("id");
        String name = d.getString("fileName");
        String link = d.isNull("downloadUrl") ? null : d.optString("downloadUrl", null);
        if (link == null || link.isEmpty() || "null".equals(link)) {
            link = "https://edge.forgecdn.net/files/" + (fid / 1000) + "/" + (fid % 1000) + "/" + name;
        }
        GlossyNet.download(link, new File(dir, name));
        return name;
    }
}

/** Talks to the Amethyst engine through reflection, so a missing/renamed method never breaks the build. */
final class GlossyEngine {
    static String gameDir() {
        try {
            Class<?> t = Class.forName("net.kdt.pojavlaunch.Tools");
            Object v = t.getField("DIR_GAME_NEW").get(null);
            return v == null ? null : v.toString();
        } catch (Throwable e) { return null; }
    }

    private static void reloadProfiles() {
        try {
            Class<?> c = Class.forName("net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles");
            c.getMethod("load").invoke(null);
        } catch (Throwable ignored) { }
    }

    static boolean writeProfile(String key, String mc) {
        String dir = gameDir();
        if (dir == null) return false;
        try {
            File f = new File(dir, "launcher_profiles.json");
            JSONObject root = f.exists() ? new JSONObject(GlossyNet.read(f)) : new JSONObject();
            JSONObject profiles = root.optJSONObject("profiles");
            if (profiles == null) { profiles = new JSONObject(); root.put("profiles", profiles); }
            JSONObject p = new JSONObject();
            p.put("name", key);
            p.put("lastVersionId", mc);
            profiles.put(key, p);
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            GlossyNet.write(f, root.toString());
            reloadProfiles();
            return true;
        } catch (Throwable e) { return false; }
    }

    static boolean launch(Context c, String key) {
        try {
            c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE)
                    .edit().putString("currentProfile", key).commit();
            reloadProfiles();
            Class<?> ec = Class.forName("net.kdt.pojavlaunch.extra.ExtraCore");
            ec.getMethod("setValue", String.class, Object.class).invoke(null, "launch_game", Boolean.TRUE);
            return true;
        } catch (Throwable e) { return false; }
    }
}
