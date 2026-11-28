package com.qingcheng.mask;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Serves the downloaded APK as a content:// URI. Needed because minSdk is 24 and
 * file:// URIs are blocked by FileUriExposedException from Android 7 onwards.
 */
public class ApkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.qingcheng.mask.apkprovider";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || !name.endsWith(".apk") || name.contains("/")
                || name.contains("\\") || name.contains("..")) {
            throw new FileNotFoundException("invalid update file name");
        }
        File dir = getContext().getExternalFilesDir("update");
        if (dir == null) dir = new File(getContext().getCacheDir(), "update");
        File file = new File(dir, name);
        if (!file.isFile()) throw new FileNotFoundException(name);
        try {
            String canonicalDir = dir.getCanonicalPath() + File.separator;
            if (!file.getCanonicalPath().startsWith(canonicalDir)) {
                throw new FileNotFoundException("outside update directory");
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        // The file may have been swapped after download; serve only the verified bytes.
        if (!UpdateManager.trusted(getContext(), file)) {
            throw new FileNotFoundException("update file failed integrity check");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
