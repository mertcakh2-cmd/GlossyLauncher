package com.glossy.launcher;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

/** Starts the Glossy look when the app process starts. */
public final class GlossyInit extends ContentProvider {
    @Override public boolean onCreate() {
        if (getContext() != null && getContext().getApplicationContext() instanceof Application) {
            GlossyLook.install((Application) getContext().getApplicationContext());
        }
        return true;
    }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
