package com.glossy.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The Glossy launcher UI (sidebar, Play, Versions, Mods, Customize) drawn over the engine's launcher screen. */
final class GlossyUi {
    static final String TAG = "glossy_overlay";
    static final String TAG_FAB = "glossy_fab";

    interface Str { void on(String s); }

    private final Activity act;
    private final ViewGroup decor;
    private final SharedPreferences sp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(4);

    private FrameLayout overlay;
    private View dimView;
    private View shell;
    private FrameLayout pageHolder;
    private View fab;
    private TextView statusView;
    private LinearLayout versionList, modList;
    private Bitmap iconBmp;

    private int tab = 0;
    private String status = "";
    private final List<String[]> versions = new ArrayList<>();
    private String versionsErr;
    private String vq = "";
    private final Set<String> vtypes = new HashSet<>();
    private String mSource = "modrinth", mType = "mod", mLoader = "fabric", mQuery = "", mMsg = "";
    private final List<ModItem> mResults = new ArrayList<>();
    private final Set<String> installing = new HashSet<>();
    private boolean mLoading = false;

    private GlossyUi(Activity a, ViewGroup d) {
        act = a;
        decor = d;
        sp = a.getSharedPreferences("glossy_ui", Context.MODE_PRIVATE);
        vtypes.add("release");
    }

    static void attach(Activity a, ViewGroup d) {
        if (d.findViewWithTag(TAG) != null) return;
        new GlossyUi(a, d).build();
    }

    // ------------------------------------------------------------ helpers
    private int dp(float v) { return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f); }
    private int widthDp() { return (int) (act.getResources().getDisplayMetrics().widthPixels / act.getResources().getDisplayMetrics().density); }
    private int white(float a) { return Color.argb(Math.max(0, Math.min(255, (int) (a * 255))), 255, 255, 255); }
    private int withAlpha(int c, int a) { return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c)); }
    private float f(String k, float d) { return sp.getFloat(k, d); }
    private int accent() { return sp.getInt("accent", 0xFF9AD4FF); }
    private float radius() { return f("radius", 26f); }
    private void toast(String s) { Toast.makeText(act, s, Toast.LENGTH_SHORT).show(); }

    private int statusBar() {
        int id = act.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? act.getResources().getDimensionPixelSize(id) : dp(24);
    }

    private int navHeight() {
        int id = act.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? act.getResources().getDimensionPixelSize(id) : 0;
    }

    private GradientDrawable glass(float alpha) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{white(alpha + 0.10f), white(alpha * 0.55f)});
        g.setCornerRadius(dp(radius()));
        g.setStroke(dp(1), white(0.45f));
        return g;
    }

    private TextView tv(String s, float size, boolean bold, int color) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView btn(String s, boolean primary, View.OnClickListener l) {
        TextView t = tv(s, 15, true, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(11), dp(18), dp(11));
        int[] cols = primary ? new int[]{withAlpha(accent(), 0xCC), withAlpha(accent(), 0x70)}
                : new int[]{white(0.28f), white(0.12f)};
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, cols);
        g.setCornerRadius(dp(Math.min(radius(), 30f)));
        g.setStroke(dp(1), white(0.6f));
        t.setBackground(g);
        t.setOnClickListener(l);
        return t;
    }

    private TextView chip(String s, boolean on, View.OnClickListener l) {
        TextView t = tv(s, 13, on, Color.WHITE);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? withAlpha(accent(), 0x99) : white(0.10f));
        g.setCornerRadius(dp(40));
        g.setStroke(dp(1), on ? white(0.8f) : white(0.28f));
        t.setBackground(g);
        t.setOnClickListener(l);
        return t;
    }

    private HorizontalScrollView chipRow() {
        HorizontalScrollView h = new HorizontalScrollView(act);
        h.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        h.addView(row);
        return h;
    }

    private void chipAdd(HorizontalScrollView h, View c) {
        LinearLayout row = (LinearLayout) h.getChildAt(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        row.addView(c, lp);
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout panel() {
        LinearLayout l = vbox();
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setBackground(glass(f("glass", 0.16f)));
        return l;
    }

    private void add(LinearLayout col, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        col.addView(v, lp);
    }

    private void addTop(LinearLayout col, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        col.addView(v, lp);
    }

    private ScrollView scroll(View child) {
        ScrollView s = new ScrollView(act);
        s.setVerticalScrollBarEnabled(false);
        s.addView(child, new FrameLayout.LayoutParams(-1, -2));
        return s;
    }

    private EditText field(String hint, String value, final Str onChange, final Runnable onGo) {
        EditText e = new EditText(act);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(white(0.55f));
        e.setTextSize(15);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(white(0.08f));
        g.setCornerRadius(dp(Math.min(radius(), 24f)));
        g.setStroke(dp(1), white(0.35f));
        e.setBackground(g);
        if (onChange != null) {
            e.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { onChange.on(s.toString()); }
            });
        }
        if (onGo != null) {
            e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            e.setOnEditorActionListener((v, id, ev) -> { onGo.run(); return true; });
        }
        return e;
    }

    private ImageView logo(int sizeDp) {
        ImageView iv = new ImageView(act);
        try {
            if (iconBmp == null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 4;
                InputStream in = act.getAssets().open("glossy_icon.png");
                iconBmp = BitmapFactory.decodeStream(in, null, o);
                in.close();
            }
            iv.setImageBitmap(iconBmp);
        } catch (Throwable ignored) { }
        final int r = dp(sizeDp * 0.22f);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        iv.setClipToOutline(true);
        return iv;
    }

    private View gif() {
        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(0xFF0B1A2B);
        try {
            Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(act.getAssets(), "glossy_bg.gif"), (dec, info, src) -> { if (info.getSize().getWidth() > 720) dec.setTargetSampleSize(2); });
            iv.setImageDrawable(d);
            if (d instanceof AnimatedImageDrawable) {
                AnimatedImageDrawable ad = (AnimatedImageDrawable) d;
                ad.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                ad.start();
            }
        } catch (Throwable ignored) { }
        return iv;
    }

    private void applyDim() {
        dimView.setBackgroundColor(Color.argb((int) (255 * f("dim", 0.25f)), 0, 0, 0));
    }

    // ------------------------------------------------------------ build
    private void build() {
        overlay = new FrameLayout(act);
        overlay.setTag(TAG);
        overlay.setClickable(true);
        overlay.addView(gif(), new FrameLayout.LayoutParams(-1, -1));
        dimView = new View(act);
        overlay.addView(dimView, new FrameLayout.LayoutParams(-1, -1));
        applyDim();
        decor.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

        final ImageView fb = logo(52);
        fb.setTag(TAG_FAB);
        fb.setVisibility(View.GONE);
        fb.setOnClickListener(v -> { overlay.setVisibility(View.VISIBLE); fb.setVisibility(View.GONE); });
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP | Gravity.END);
        flp.topMargin = statusBar() + dp(10);
        flp.rightMargin = dp(10);
        decor.addView(fb, flp);
        fab = fb;

        renderShell();
        loadVersions();
    }

    private void toEngine() {
        overlay.setVisibility(View.GONE);
        fab.setVisibility(View.VISIBLE);
        toast("Engine view – tap the G icon to come back");
    }

    private void renderShell() {
        if (shell != null) overlay.removeView(shell);
        boolean wide = widthDp() >= 640;
        LinearLayout s = new LinearLayout(act);
        s.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        s.setPadding(dp(12), statusBar() + dp(12), dp(12), navHeight() + dp(12));
        LinearLayout nav = buildNav(wide);
        pageHolder = new FrameLayout(act);
        if (wide) {
            s.addView(nav, new LinearLayout.LayoutParams(dp(96), -1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            lp.leftMargin = dp(12);
            s.addView(pageHolder, lp);
        } else {
            s.addView(pageHolder, new LinearLayout.LayoutParams(-1, 0, 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(10);
            s.addView(nav, lp);
        }
        overlay.addView(s, new FrameLayout.LayoutParams(-1, -1));
        shell = s;
        showPage();
    }

    private LinearLayout buildNav(boolean wide) {
        LinearLayout n = new LinearLayout(act);
        n.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        n.setGravity(Gravity.CENTER_HORIZONTAL);
        n.setPadding(dp(8), dp(10), dp(8), dp(10));
        n.setBackground(glass(f("glass", 0.16f)));
        if (wide) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
            lp.bottomMargin = dp(14);
            n.addView(logo(56), lp);
        }
        String[] names = {"Play", "Versions", "Mods", "Customize", "Engine"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = tv(names[i], 12, i == tab, Color.WHITE);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(4), dp(12), dp(4), dp(12));
            if (i == tab) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(withAlpha(accent(), 0x66));
                g.setCornerRadius(dp(18));
                t.setBackground(g);
            }
            t.setOnClickListener(v -> { if (idx == 4) toEngine(); else { tab = idx; renderShell(); } });
            LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1f);
            if (wide) lp.bottomMargin = dp(6);
            n.addView(t, lp);
        }
        return n;
    }

    private void showPage() {
        pageHolder.removeAllViews();
        View v = tab == 0 ? playPage() : tab == 1 ? versionsPage() : tab == 2 ? modsPage() : settingsPage();
        pageHolder.addView(v, new FrameLayout.LayoutParams(-1, -1));
        if (tab == 1) renderVersionList();
        if (tab == 2) { if (mResults.isEmpty() && !mLoading) searchMods(); else renderModList(); }
    }

    // ------------------------------------------------------------ profiles
    private JSONArray profiles() {
        try { return new JSONArray(sp.getString("profiles", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private boolean hasProfile(JSONArray a, String name) {
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && name.equals(o.optString("name"))) return true;
        }
        return false;
    }

    private JSONObject selectedProfile() {
        JSONArray a = profiles();
        String sel = sp.getString("sel", "");
        JSONObject first = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (first == null) first = o;
            if (sel.equals(o.optString("name"))) return o;
        }
        return first;
    }

    private void createProfile(String mc) {
        try {
            JSONArray a = profiles();
            String name = mc;
            int n = 1;
            while (hasProfile(a, name)) name = mc + "-" + (++n);
            a.put(new JSONObject().put("name", name).put("mc", mc));
            sp.edit().putString("profiles", a.toString()).putString("sel", name).apply();
            toast("Profile " + name + " created");
            tab = 0;
            renderShell();
        } catch (Exception e) { toast("Failed: " + e.getMessage()); }
    }

    private void removeProfile(String name) {
        try {
            JSONArray a = profiles();
            JSONArray b = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !name.equals(o.optString("name"))) b.put(o);
            }
            sp.edit().putString("profiles", b.toString()).apply();
            renderShell();
        } catch (Exception e) { toast("Failed: " + e.getMessage()); }
    }

    private void play() {
        JSONObject p = selectedProfile();
        if (p == null) { toast("Create a profile in Versions first"); tab = 1; renderShell(); return; }
        String name = p.optString("name"), mc = p.optString("mc");
        if (!GlossyEngine.writeProfile(name, mc)) {
            status = "Engine isn't ready yet. Tap Engine once (it sets itself up), then come back and press Play.";
        } else if (GlossyEngine.launch(act, name)) {
            status = "Launching " + mc + "… The first run unpacks Java and downloads the game; tap Engine to watch progress or sign in.";
        } else {
            status = "Couldn't trigger the launch. Tap Engine and press Play there.";
        }
        if (statusView != null) statusView.setText(status);
    }

    // ------------------------------------------------------------ pages
    private View playPage() {
        LinearLayout col = vbox();

        LinearLayout head = panel();
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(logo(84), new LinearLayout.LayoutParams(dp(84), dp(84)));
        LinearLayout t = vbox();
        t.setPadding(dp(16), 0, 0, 0);
        t.addView(tv("Glossy Launcher", 26, true, Color.WHITE));
        t.addView(tv("Every Minecraft version · CurseForge · Modrinth", 13, false, white(0.75f)));
        head.addView(t);
        add(col, head);

        LinearLayout card = panel();
        card.addView(tv("Profile", 19, true, Color.WHITE));
        JSONArray ps = profiles();
        JSONObject sel = selectedProfile();
        if (ps.length() == 0) {
            addTop(card, tv("No profiles yet – open Versions and tap Create.", 14, false, white(0.75f)));
        } else {
            HorizontalScrollView chips = chipRow();
            for (int i = 0; i < ps.length(); i++) {
                final JSONObject o = ps.optJSONObject(i);
                if (o == null) continue;
                boolean on = sel != null && o.optString("name").equals(sel.optString("name"));
                chipAdd(chips, chip(o.optString("name"), on, v -> {
                    sp.edit().putString("sel", o.optString("name")).apply();
                    showPage();
                }));
            }
            addTop(card, chips);
        }
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1f);
        l1.rightMargin = dp(10);
        row.addView(btn("▶  Play", true, v -> play()), l1);
        if (sel != null) {
            final String selName = sel.optString("name");
            row.addView(btn("Remove", false, v -> removeProfile(selName)), new LinearLayout.LayoutParams(-2, -2));
        }
        addTop(card, row);
        statusView = tv(status, 13, false, white(0.8f));
        addTop(card, statusView);
        add(col, card);

        LinearLayout tip = panel();
        tip.addView(tv("Tip", 15, true, Color.WHITE));
        tip.addView(tv("Sign in with your Microsoft account, install Fabric/Forge, and change controls from the Engine tab. Versions and mods are managed here.", 13, false, white(0.75f)));
        add(col, tip);
        return scroll(col);
    }

    private View versionsPage() {
        LinearLayout col = vbox();
        LinearLayout top = panel();
        top.addView(field("Search versions", vq, s -> { vq = s; renderVersionList(); }, null));
        HorizontalScrollView chips = chipRow();
        String[][] types = {{"release", "Release"}, {"snapshot", "Snapshot"}, {"old_beta", "Beta"}, {"old_alpha", "Alpha"}};
        for (final String[] t : types) {
            chipAdd(chips, chip(t[1], vtypes.contains(t[0]), v -> {
                if (!vtypes.remove(t[0])) vtypes.add(t[0]);
                showPage();
            }));
        }
        addTop(top, chips);
        add(col, top);
        versionList = vbox();
        col.addView(versionList);
        return scroll(col);
    }

    private void renderVersionList() {
        if (versionList == null || tab != 1) return;
        versionList.removeAllViews();
        if (versions.isEmpty()) {
            versionList.addView(tv(versionsErr != null ? "Couldn't load versions: " + versionsErr : "Loading versions…", 14, false, Color.WHITE));
            return;
        }
        int shown = 0;
        String q = vq.toLowerCase();
        for (final String[] v : versions) {
            if (!vtypes.contains(v[1]) || !v[0].toLowerCase().contains(q)) continue;
            if (++shown > 150) break;
            LinearLayout row = panel();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout info = vbox();
            info.addView(tv(v[0], 17, true, Color.WHITE));
            info.addView(tv(v[1].replace('_', ' ') + " · " + v[2], 12, false, white(0.7f)));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(btn("Create", false, x -> createProfile(v[0])));
            add(versionList, row);
        }
    }

    private void loadVersions() {
        io.execute(() -> {
            try {
                JSONArray a = new JSONObject(GlossyNet.get(GlossyNet.MANIFEST, null)).getJSONArray("versions");
                final List<String[]> l = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String t = o.optString("releaseTime");
                    l.add(new String[]{o.getString("id"), o.getString("type"), t.length() >= 10 ? t.substring(0, 10) : ""});
                }
                main.post(() -> { versions.clear(); versions.addAll(l); versionsErr = null; renderVersionList(); });
            } catch (Exception e) {
                final String m = String.valueOf(e.getMessage());
                main.post(() -> { versionsErr = m; renderVersionList(); });
            }
        });
    }

    private int classId(String type) { return type.equals("resourcepack") ? 12 : type.equals("shader") ? 6552 : 6; }
    private String folder(String type) { return type.equals("resourcepack") ? "resourcepacks" : type.equals("shader") ? "shaderpacks" : "mods"; }

    private View modsPage() {
        LinearLayout col = vbox();
        LinearLayout top = panel();
        JSONObject p = selectedProfile();
        top.addView(tv(p == null ? "Create a profile first (Versions tab)" : "Profile: " + p.optString("name") + " · " + p.optString("mc"), 13, false, white(0.75f)));

        HorizontalScrollView r1 = chipRow();
        chipAdd(r1, chip("Modrinth", mSource.equals("modrinth"), v -> { mSource = "modrinth"; mResults.clear(); showPage(); }));
        chipAdd(r1, chip("CurseForge", mSource.equals("curse"), v -> { mSource = "curse"; mResults.clear(); showPage(); }));
        String[][] types = {{"mod", "Mods"}, {"resourcepack", "Resource packs"}, {"shader", "Shaders"}};
        for (final String[] t : types) {
            chipAdd(r1, chip(t[1], mType.equals(t[0]), v -> { mType = t[0]; mResults.clear(); showPage(); }));
        }
        addTop(top, r1);

        if (mType.equals("mod")) {
            HorizontalScrollView r2 = chipRow();
            for (final String l : new String[]{"fabric", "forge", "neoforge", "quilt"}) {
                chipAdd(r2, chip(l, mLoader.equals(l), v -> { mLoader = l; mResults.clear(); showPage(); }));
            }
            addTop(top, r2);
        }
        addTop(top, field("Search", mQuery, s -> mQuery = s, () -> searchMods()));
        addTop(top, btn("Search", true, v -> searchMods()));
        add(col, top);
        modList = vbox();
        col.addView(modList);
        return scroll(col);
    }

    private void searchMods() {
        JSONObject p = selectedProfile();
        final String mc = p == null ? "" : p.optString("mc");
        mLoading = true;
        mMsg = "Searching…";
        renderModList();
        final String src = mSource, type = mType, loader = mLoader, q = mQuery;
        io.execute(() -> {
            List<ModItem> out = new ArrayList<>();
            String err = null;
            try {
                if (src.equals("modrinth")) {
                    out = GlossyMods.modrinth(q, type, mc, loader);
                } else {
                    String key = sp.getString("cfKey", "");
                    if (key.isEmpty()) throw new Exception("Add your CurseForge API key in Customize");
                    out = GlossyMods.curse(key, q, classId(type), mc, loader);
                }
            } catch (Exception e) { err = String.valueOf(e.getMessage()); }
            final List<ModItem> fo = out;
            final String fe = err;
            main.post(() -> {
                mResults.clear();
                mResults.addAll(fo);
                mLoading = false;
                mMsg = fe != null ? fe : (fo.isEmpty() ? "No results" : "");
                renderModList();
            });
        });
    }

    private void renderModList() {
        if (modList == null || tab != 2) return;
        modList.removeAllViews();
        if (!mMsg.isEmpty()) modList.addView(tv(mMsg, 14, false, Color.WHITE));
        for (final ModItem m : mResults) {
            LinearLayout row = panel();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout info = vbox();
            info.addView(tv(m.title, 16, true, Color.WHITE));
            TextView d = tv(m.desc, 12, false, white(0.72f));
            d.setMaxLines(2);
            d.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(d);
            info.addView(tv("⬇ " + fmt(m.downloads), 12, false, white(0.6f)));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
            boolean busy = installing.contains(m.id);
            TextView b = btn(busy ? "…" : "Install", false, v -> { if (!installing.contains(m.id)) installMod(m); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(10);
            row.addView(b, lp);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(8);
            modList.addView(row, rl);
        }
    }

    private String fmt(long n) {
        if (n >= 1000000) return String.format("%.1fM", n / 1e6);
        if (n >= 1000) return String.format("%.1fK", n / 1e3);
        return String.valueOf(n);
    }

    private void installMod(final ModItem m) {
        final JSONObject p = selectedProfile();
        if (p == null) { toast("Create a profile first"); return; }
        final String base = GlossyEngine.gameDir();
        if (base == null) { toast("Engine folder not ready – tap Engine once, then retry"); return; }
        final String mc = p.optString("mc");
        final String type = mType, loader = mLoader;
        final File dir = new File(base, folder(type));
        installing.add(m.id);
        renderModList();
        io.execute(() -> {
            String msg;
            try {
                String name = m.source.equals("modrinth")
                        ? GlossyMods.installModrinth(m.id, mc, loader, type, dir, new HashSet<String>(), 0)
                        : GlossyMods.installCurse(sp.getString("cfKey", ""), m.id, mc, loader, classId(type), dir);
                msg = "Installed " + name;
            } catch (Exception e) { msg = "Failed: " + e.getMessage(); }
            final String fm = msg;
            main.post(() -> { installing.remove(m.id); toast(fm); renderModList(); });
        });
    }

    private View slider(final String label, final String key, final float min, final float max, float def) {
        LinearLayout l = vbox();
        final TextView t = tv(label + ": " + String.format("%.2f", f(key, def)), 14, false, Color.WHITE);
        l.addView(t);
        SeekBar sb = new SeekBar(act);
        sb.setMax(1000);
        sb.setProgress((int) ((f(key, def) - min) / (max - min) * 1000));
        sb.getProgressDrawable().setTint(accent());
        sb.getThumb().setTint(accent());
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                t.setText(label + ": " + String.format("%.2f", min + (max - min) * p / 1000f));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                sp.edit().putFloat(key, min + (max - min) * s.getProgress() / 1000f).apply();
                applyDim();
                renderShell();
            }
        });
        l.addView(sb);
        return l;
    }

    private View settingsPage() {
        LinearLayout col = vbox();

        LinearLayout look = panel();
        look.addView(tv("Appearance", 19, true, Color.WHITE));
        addTop(look, tv("Accent", 13, false, white(0.75f)));
        LinearLayout sw = new LinearLayout(act);
        sw.setOrientation(LinearLayout.HORIZONTAL);
        int[] colors = {0xFF9AD4FF, 0xFFB8F5E0, 0xFFFFC2D4, 0xFFFFDE8A, 0xFFD2C2FF, 0xFFFFFFFF};
        for (final int c : colors) {
            View v = new View(act);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            g.setStroke(dp(c == accent() ? 3 : 1), white(c == accent() ? 1f : 0.4f));
            v.setBackground(g);
            v.setOnClickListener(x -> { sp.edit().putInt("accent", c).apply(); renderShell(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
            lp.rightMargin = dp(12);
            sw.addView(v, lp);
        }
        addTop(look, sw);
        addTop(look, slider("Glass opacity", "glass", 0.04f, 0.40f, 0.16f));
        addTop(look, slider("Corner radius", "radius", 8f, 44f, 26f));
        addTop(look, slider("Background dim", "dim", 0f, 0.7f, 0.25f));
        addTop(look, btn("Reset look", false, v -> {
            sp.edit().remove("glass").remove("radius").remove("dim").remove("accent").apply();
            applyDim();
            renderShell();
        }));
        add(col, look);

        LinearLayout cf = panel();
        cf.addView(tv("CurseForge", 19, true, Color.WHITE));
        cf.addView(tv("Free API key from console.curseforge.com – Modrinth needs no key.", 13, false, white(0.75f)));
        addTop(cf, field("CurseForge API key", sp.getString("cfKey", ""), s -> sp.edit().putString("cfKey", s.trim()).apply(), null));
        add(col, cf);

        LinearLayout about = panel();
        about.addView(tv("About", 19, true, Color.WHITE));
        about.addView(tv("Glossy Launcher runs on the open-source Amethyst engine (LGPL-3.0). The Engine tab shows its own screens: account sign-in, Fabric/Forge install, controls and renderer settings.", 13, false, white(0.75f)));
        add(col, about);
        return scroll(col);
    }
}
