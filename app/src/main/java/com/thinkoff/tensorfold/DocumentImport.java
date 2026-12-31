package com.thinkoff.tensorfold;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Handles only the content URIs picked in the system file picker. Copy extracted text once, then let the grant expire. */
final class DocumentImport {
    static DocumentStore read(Context context, String title, List<Uri> uris) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        List<String> names = new ArrayList<>(), texts = new ArrayList<>();
        int left = DocumentStore.MAX_CHARS;
        for (Uri uri : uris) {
            if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) throw new IOException("Choose a local document.");
            String name = "File " + (names.size() + 1);
            try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
            }
            name = name.replaceAll("\\p{Cntrl}", " ").trim();
            names.add(name.substring(0, Math.min(140, name.length())));
            boolean pdf = "application/pdf".equals(resolver.getType(uri)) || name.toLowerCase(Locale.ROOT).endsWith(".pdf");
            try (InputStream input = resolver.openInputStream(uri)) {
                if (input == null) throw new IOException("Couldn’t open " + name);
                String text;
                if (pdf) {
                    if (Build.VERSION.SDK_INT < 35) throw new IOException("PDF text needs Android 15. Choose text or Markdown instead.");
                    text = pdf(context, input, left);
                } else {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    copy(input, bytes, 4L * left);
                    try {
                        text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
                    } catch (java.nio.charset.CharacterCodingException invalid) {
                        throw new IOException("Choose UTF-8 text, Markdown or a text PDF.");
                    }
                    if (text.indexOf('\0') >= 0) throw new IOException("Choose a text file.");
                }
                left -= text.length();
                if (left < 0) throw new IOException("Too much text. Choose fewer files.");
                texts.add(text);
            }
        }
        return DocumentStore.create(context.getFilesDir(), title, names, texts);
    }

    private static void copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) != -1; ) {
            if ((limit -= n) < 0) throw new IOException("File too large. Try a smaller document.");
            out.write(buffer, 0, n);
        }
    }

    @android.annotation.TargetApi(35)
    private static String pdf(Context context, InputStream input, int left) throws IOException {
        File tmp = File.createTempFile("import-", ".pdf", context.getCacheDir());
        try {
            try (OutputStream out = Files.newOutputStream(tmp.toPath())) {
                copy(input, out, 64L * 1024 * 1024);
            }
            StringBuilder text = new StringBuilder();
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer = new PdfRenderer(fd)) {
                for (int i = 0; i < renderer.getPageCount(); i++) {
                    try (PdfRenderer.Page page = renderer.openPage(i)) {
                        for (android.graphics.pdf.content.PdfPageTextContent item : page.getTextContents()) {
                            text.append(item.getText()).append('\n');
                            if (text.length() > left) throw new IOException("Too much PDF text. Choose fewer pages.");
                        }
                    }
                }
            }
            if (text.toString().trim().isEmpty()) throw new IOException("This PDF has no selectable text. Scans need text recognition.");
            return text.toString();
        } finally {
            tmp.delete();
        }
    }
}
