package com.buffy.storagevault.core;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;

/**
 * Collects chunked job bytes that arrive as several ntfy messages. Parts can
 * arrive in any order. assemble() checks the part count, total size and SHA-256.
 */
public final class JobAssembler {
    private final int parts;
    private final long totalSize;
    private final String sha256;
    private final byte[][] chunks;
    private int received;

    public JobAssembler(int parts, long totalSize, String sha256) {
        if (parts < 1 || parts > Chunking.MAX_PARTS) {
            throw new IllegalArgumentException("Bad chunk count.");
        }
        if (totalSize < 0 || totalSize > 2_000_000) {
            throw new IllegalArgumentException("Bad total size.");
        }
        this.parts = parts;
        this.totalSize = totalSize;
        this.sha256 = sha256 == null ? "" : sha256.toLowerCase();
        this.chunks = new byte[parts][];
    }

    public int getParts() {
        return parts;
    }

    /** Returns true when every part has arrived. A repeated part replaces its bytes without double counting. */
    public boolean put(int index, byte[] data) {
        if (index < 0 || index >= parts) throw new IllegalArgumentException("Bad chunk number.");
        if (data == null) throw new IllegalArgumentException("Chunk has no data.");
        if (chunks[index] == null) received++;
        chunks[index] = data;
        return received == parts;
    }

    public boolean isComplete() {
        return received == parts;
    }

    public byte[] assemble() {
        if (!isComplete()) throw new IllegalArgumentException("Missing parts.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrayList<byte[]> list = new ArrayList<>();
        long sum = 0;
        for (byte[] c : chunks) {
            if (c == null) throw new IllegalArgumentException("Missing part.");
            sum += c.length;
            list.add(c);
        }
        if (totalSize > 0 && sum != totalSize) {
            throw new IllegalArgumentException("Total size did not match.");
        }
        byte[] all = Chunking.join(list);
        if (!sha256.isEmpty() && !Chunking.sha256Hex(all).equals(sha256)) {
            throw new IllegalArgumentException("Checksum did not match.");
        }
        out.write(all, 0, all.length);
        return all;
    }
}
