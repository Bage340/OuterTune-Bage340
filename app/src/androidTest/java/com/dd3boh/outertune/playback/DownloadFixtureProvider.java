package com.dd3boh.outertune.playback;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

public class DownloadFixtureProvider extends ContentProvider {
    private volatile boolean unavailable;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!"available".equals(method) && !"unavailable".equals(method)) {
            throw new IllegalArgumentException("Unknown fixture mode");
        }
        unavailable = "unavailable".equals(method);
        Uri tree = DocumentsContract.buildTreeDocumentUri("com.dd3boh.outertune.b3.acceptance.fixture", "root");
        getContext().grantUriPermission("com.dd3boh.outertune.preview.debug", tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        return Bundle.EMPTY;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (unavailable) throw new IllegalStateException("Synthetic fixture provider is unavailable");
        boolean child = "children".equals(uri.getLastPathSegment()) || "song".equals(DocumentsContract.getDocumentId(uri));
        MatrixCursor cursor = new MatrixCursor(projection);
        Object[] row = new Object[projection.length];
        for (int index = 0; index < projection.length; index++) {
            switch (projection[index]) {
                case DocumentsContract.Document.COLUMN_DOCUMENT_ID:
                    row[index] = child ? "song" : "root";
                    break;
                case DocumentsContract.Document.COLUMN_DISPLAY_NAME:
                    row[index] = child ? "Fixture [otpreview-song].mka" : "fixture";
                    break;
                case DocumentsContract.Document.COLUMN_MIME_TYPE:
                    row[index] = child ? "audio/mka" : DocumentsContract.Document.MIME_TYPE_DIR;
                    break;
                case DocumentsContract.Document.COLUMN_SIZE:
                    row[index] = child ? 6L : 0L;
                    break;
                default:
                    row[index] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
