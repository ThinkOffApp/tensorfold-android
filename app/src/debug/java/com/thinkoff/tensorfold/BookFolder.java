package com.thinkoff.tensorfold;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Resolve only the immediate children of the picked folder. Never interpret a book field as a URI. */
final class BookFolder {
    static String importBook(android.content.Context context, Uri tree) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree)) {
            throw new IOException("Choose a book folder.");
        }
        ContentResolver resolver = context.getContentResolver();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME};
        Map<String, Uri> files = new HashMap<>();
        try (Cursor rows = resolver.query(children, columns, null, null, null)) {
            if (rows == null) throw new IOException("Couldn’t open the folder.");
            while (rows.moveToNext()) {
                if (rows.isNull(0) || rows.isNull(1)) continue;
                if (files.size() >= 256) throw new IOException("Choose the folder for a single book.");
                Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, rows.getString(0));
                if (files.put(rows.getString(1), file) != null) throw new IOException("Duplicate names in the book folder.");
            }
        }
        StoryBook.Source source = name -> {
            Uri file = files.get(name);
            if (file == null) throw new IOException("Missing " + name);
            return resolver.openInputStream(file);
        };
        return StoryBook.load(source).save(context.getFilesDir(), source);
    }
}
