package com.bukit.manager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Penyedia file sederhana (tanpa AndroidX) untuk hasil kamera dari tombol
 * + di percakapan slot. File disimpan di cacheDir/camera dan dibagikan
 * sebagai content://com.bukit.manager.fileprovider/camera/<nama> dengan
 * grantUriPermissions, agar aplikasi kamera bisa menulis hasil foto/video
 * dan WebView bisa membacanya untuk diunggah ke halaman platform.
 */
public class FileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.bukit.manager.fileprovider";

    /** Folder file hasil kamera (di cache, boleh dibersihkan sistem). */
    public static File cameraDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "camera");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Uri uriForFile(Context ctx, File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("camera")
                .appendPath(file.getName())
                .build();
    }

    private File fileForUri(Uri uri) {
        if (getContext() == null) return null;
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) return null;
        return new File(cameraDir(getContext()), name);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        File file = fileForUri(uri);
        if (file == null) throw new FileNotFoundException("URI tidak dikenal: " + uri);
        int flags;
        if ("w".equals(mode) || "wt".equals(mode) || "wa".equals(mode)) {
            flags = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        } else if ("rw".equals(mode) || "rwt".equals(mode)) {
            flags = ParcelFileDescriptor.MODE_READ_WRITE
                    | ParcelFileDescriptor.MODE_CREATE;
        } else {
            flags = ParcelFileDescriptor.MODE_READ_ONLY;
        }
        return ParcelFileDescriptor.open(file, flags);
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String mime = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
                if (mime != null) return mime;
            }
        }
        return "application/octet-stream";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = fileForUri(uri);
        MatrixCursor cursor = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if (file != null) {
            cursor.addRow(new Object[]{file.getName(),
                    file.exists() ? file.length() : 0L});
        }
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        File file = fileForUri(uri);
        return (file != null && file.exists() && file.delete()) ? 1 : 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }
}
