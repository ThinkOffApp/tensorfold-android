package com.thinkoff.tensorfold;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A response may extend a partial file only after the server confirms its exact range. */
final class ShardTransfer {
    private ShardTransfer() {}
    private static final Pattern RANGE = Pattern.compile("(?i)bytes ([0-9]+)-([0-9]+)/([0-9]+)");

    interface Progress { void accept(long written) throws IOException; }
    interface Source { HttpURLConnection open(long offset) throws IOException; }

    static void receive(Source source, File part, long size, BooleanSupplier cancelled,
                        Progress progress) throws IOException {
        long offset = part.length();
        if (offset == size && part.isFile()) return;
        if (offset > size) offset = 0;
        for (;;) {
            if (cancelled.getAsBoolean()) return;
            HttpURLConnection connection = source.open(offset);
            try {
                int status = connection.getResponseCode();
                if (status == 416 && offset > 0) {
                    offset = 0;
                    continue;
                }
                if (status == 206 && offset > 0) {
                    String header = connection.getHeaderField("Content-Range");
                    Matcher m = RANGE.matcher(header == null ? "" : header.trim());
                    if (!m.matches() || !m.group(1).equals(Long.toString(offset))
                            || !m.group(2).equals(Long.toString(size - 1))
                            || !m.group(3).equals(Long.toString(size))) {
                        throw new IOException("Resume response does not match the requested file range");
                    }
                } else if (status == 200) {
                    offset = 0;
                } else {
                    throw new IOException("Download failed with HTTP " + status);
                }
                if (cancelled.getAsBoolean()) return;
                try (InputStream in = connection.getInputStream();
                     FileOutputStream out = new FileOutputStream(part, offset > 0)) {
                    byte[] buffer = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (cancelled.getAsBoolean()) return;
                        DownloadPolicy.checkChunk(size, offset, n);
                        out.write(buffer, 0, n);
                        offset += n;
                        progress.accept(offset);
                    }
                    out.getFD().sync();
                }
                if (offset != size) throw new IOException("Truncated download (" + offset + " of " + size + " bytes)");
                return;
            } finally {
                connection.disconnect();
            }
        }
    }
}
