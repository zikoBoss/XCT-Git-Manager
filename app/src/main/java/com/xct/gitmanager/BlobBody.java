package com.xct.gitmanager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;





final class BlobBody implements HttpBody {
    interface Source { InputStream open() throws IOException; }

    private static final byte[] PRE = "{\"encoding\":\"base64\",\"content\":\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SUF = "\"}".getBytes(StandardCharsets.US_ASCII);
    private final Source src;
    private final long size;

    BlobBody(Source src, long size) { this.src = src; this.size = size; }

    @Override public long length() { return PRE.length + ((size + 2) / 3) * 4 + SUF.length; }

    @Override public void write(OutputStream o) throws IOException {
        o.write(PRE);
        OutputStream enc = Base64.getEncoder().wrap(new FilterOutputStream(o) {
            @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); }
            @Override public void close() throws IOException { flush(); }
        });
        long total = 0;
        try (InputStream in = src.open()) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > size) throw new IOException("File grew while uploading");
                enc.write(buf, 0, n);
            }
        }
        if (total != size) throw new IOException("File changed while uploading");
        enc.close();
        o.write(SUF);
    }
}
