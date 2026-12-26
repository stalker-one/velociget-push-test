package io.encodaldev.idm;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * YouTube's servers refuse open-ended range requests (HTTP 403), which is what a normal player sends. This source asks for the stream in
 * pieces of 8 MB with a Range header, waiting and asking again when YouTube answers 403 for a piece that is too far ahead, so a stream plays and seeks like a file. Other hosts pass straight through.
 */
@UnstableApi
final class YtChunked implements DataSource {
    private static final long CHUNK = 4L * 1024 * 1024;
    private static final long MID_CHUNK = 2L * 1024 * 1024;
    private static final long SMALL_CHUNK = 512L * 1024;

    static boolean applies(Uri u) {
        String h = u == null ? null : u.getHost();
        return h != null && (h.endsWith("googlevideo.com") || h.endsWith("youtube.com") && u.getQueryParameter("clen") != null);
    }

    static DataSource.Factory wrap(final DataSource.Factory inner) {
        return () -> new YtChunked(inner.createDataSource(), inner);
    }

    private final DataSource upstream;
    private final DataSource.Factory plain;
    private DataSource plainSrc;
    private boolean passthrough;
    private DataSpec spec;
    private Uri base;
    private long pos;        // next absolute byte to request
    private long end = C.LENGTH_UNSET; // absolute end (exclusive) when known
    private long chunkLeft;  // bytes still expected from the open piece
    private long chunkAsked;
    private long curChunk = CHUNK;
    private boolean useQueryRange;
    private boolean opened;

    private YtChunked(DataSource upstream, DataSource.Factory plain) { this.upstream = upstream; this.plain = plain; }

    @Override public void addTransferListener(TransferListener l) { upstream.addTransferListener(l); }

    @Override public long open(DataSpec ds) throws IOException {
        passthrough = !applies(ds.uri);
        spec = ds;
        if (passthrough) return upstream.open(ds);
        base = ds.uri;
        pos = ds.position;
        end = C.LENGTH_UNSET;
        curChunk = CHUNK;
        useQueryRange = false;
        long clen = -1;
        try { String c = base.getQueryParameter("clen"); if (c != null) clen = Long.parseLong(c); } catch (Exception ignored) { }
        if (ds.length != C.LENGTH_UNSET) end = pos + ds.length;
        else if (clen > 0) end = clen;
        if (end != C.LENGTH_UNSET && pos >= end) { opened = false; return 0; }
        openPiece();
        return end == C.LENGTH_UNSET ? C.LENGTH_UNSET : end - ds.position;
    }

    private Uri withRange(Uri u, long from, long toInclusive) {
        String s = u.toString();
        String p = "range=" + from + "-" + toInclusive;
        if (u.getQueryParameter("range") != null) {
            return Uri.parse(s.replaceAll("([?&])range=[^&]*", "$1" + p));
        }
        return Uri.parse(s + (s.contains("?") ? "&" : "?") + p);
    }

    private void openPiece() throws IOException {
        int step = 0;
        while (true) {
            long ask = end == C.LENGTH_UNSET ? curChunk : Math.min(curChunk, end - pos);
            if (ask <= 0) { opened = false; return; }
            DataSpec piece;
            if (useQueryRange) {
                Uri ru = withRange(base, pos, pos + ask - 1);
                piece = new DataSpec.Builder().setUri(ru).setPosition(0).setLength(C.LENGTH_UNSET).setFlags(spec.flags)
                        .setHttpRequestHeaders(spec.httpRequestHeaders).setKey(spec.key).build();
            } else {
                piece = new DataSpec.Builder().setUri(base).setPosition(pos).setLength(ask).setFlags(spec.flags)
                        .setHttpRequestHeaders(spec.httpRequestHeaders).setKey(spec.key).build();
            }
            try {
                upstream.open(piece);
                chunkAsked = ask;
                chunkLeft = ask;
                opened = true;
                return;
            } catch (androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException e) {
                try { upstream.close(); } catch (IOException ignored) { }
                if (e.responseCode != 403) throw e;
                // Step down to smaller chunk, then try YouTube's range= query parameter before dropping to 512 KB and retrying once (including at byte 0).
                if (step == 0 && curChunk > MID_CHUNK) {
                    curChunk = MID_CHUNK;
                    step = 1;
                } else if (step <= 1 && !useQueryRange) {
                    useQueryRange = true;
                    curChunk = MID_CHUNK;
                    step = 2;
                } else if (step == 2 && curChunk > SMALL_CHUNK) {
                    curChunk = SMALL_CHUNK;
                    step = 3;
                } else if (step == 3) {
                    step = 4;
                    try { Thread.sleep(350); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new java.io.InterruptedIOException(); }
                } else {
                    throw e;
                }
            }
        }
    }

    @Override public int read(byte[] buf, int off, int len) throws IOException {
        if (passthrough) return upstream.read(buf, off, len);
        if (len == 0) return 0;
        if (!opened) return C.RESULT_END_OF_INPUT;
        while (true) {
            if (end != C.LENGTH_UNSET && pos >= end) return C.RESULT_END_OF_INPUT;
            int n = upstream.read(buf, off, (int) Math.min(len, Math.max(1, chunkLeft)));
            if (n > 0) { pos += n; chunkLeft -= n; return n; }
            // this piece is finished
            long got = chunkAsked - chunkLeft;
            upstream.close();
            opened = false;
            if (end == C.LENGTH_UNSET && got < chunkAsked) return C.RESULT_END_OF_INPUT; // a short piece: the stream's end
            if (end != C.LENGTH_UNSET && pos >= end) return C.RESULT_END_OF_INPUT;
            if (got == 0) return C.RESULT_END_OF_INPUT;
            openPiece();
        }
    }

    @Nullable @Override public Uri getUri() { return passthrough ? upstream.getUri() : base; }
    @Override public Map<String, List<String>> getResponseHeaders() { return upstream.getResponseHeaders(); }
    @Override public void close() throws IOException { try { upstream.close(); } finally { opened = false; } }
}
