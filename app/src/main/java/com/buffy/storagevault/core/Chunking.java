package com.buffy.storagevault.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Chunk helpers for the ntfy bridge. The main route sends file bytes as one
 * ntfy attachment; when that fails the same bytes go as small base64 chunks
 * with a part number, part count and SHA-256. The server uses the same rules.
 */
public final class Chunking {
    /** Raw bytes per chunk. Base64 of this plus the JSON fields stays under ntfy's 4 KB message limit. */
    public static final int CHUNK_BYTES = 2500;
    /** Replies at or under this many UTF-8 bytes go as one normal ntfy message. */
    public static final int INLINE_REPLY_LIMIT = 3400;
    public static final int MAX_PARTS = 4000;

    private Chunking() {}

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data == null ? new byte[0] : data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16));
                sb.append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available: " + e.getMessage());
        }
    }

    public static List<byte[]> split(byte[] data) {
        List<byte[]> out = new ArrayList<>();
        if (data == null) return out;
        for (int i = 0; i < data.length; i += CHUNK_BYTES) {
            int n = Math.min(CHUNK_BYTES, data.length - i);
            byte[] slice = new byte[n];
            System.arraycopy(data, i, slice, 0, n);
            out.add(slice);
        }
        return out;
    }

    public static List<String> encodeChunksBase64(byte[] data) {
        List<String> out = new ArrayList<>();
        for (byte[] slice : split(data)) {
            out.add(Base64.getEncoder().encodeToString(slice));
        }
        return out;
    }

    public static byte[] join(List<byte[]> parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (parts != null) {
            for (byte[] p : parts) {
                if (p != null) out.write(p, 0, p.length);
            }
        }
        return out.toByteArray();
    }

    public static byte[] decodeChunksBase64(List<String> parts) {
        List<byte[]> bytes = new ArrayList<>();
        if (parts != null) {
            for (String p : parts) {
                bytes.add(Base64.getDecoder().decode(p));
            }
        }
        return join(bytes);
    }

    /** Splits a full reply JSON into reply-chunk ntfy messages for the chunk fallback. */
    public static List<String> replyChunkMessages(String id, String replyJson) {
        if (!PathSafety.isSafeId(id)) throw new IllegalArgumentException("Bad job id.");
        byte[] body = replyJson.getBytes(StandardCharsets.UTF_8);
        List<byte[]> slices = split(body);
        if (slices.isEmpty()) slices.add(new byte[0]);
        if (slices.size() > MAX_PARTS) throw new IllegalArgumentException("Reply is too large to chunk.");
        String sha = sha256Hex(body);
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < slices.size(); i++) {
            String data = Base64.getEncoder().encodeToString(slices.get(i));
            messages.add("{\"v\":1,\"id\":\"" + id + "\",\"kind\":\"reply-chunk\",\"seq\":" + i +
                    ",\"parts\":" + slices.size() + ",\"sha256\":\"" + sha + "\",\"data\":\"" + data + "\"}");
        }
        return messages;
    }

    /** Splits raw file bytes into reply-data-chunk ntfy messages for the chunk fallback. */
    public static List<String> replyDataChunkMessages(String id, byte[] data) {
        if (!PathSafety.isSafeId(id)) throw new IllegalArgumentException("Bad job id.");
        List<byte[]> slices = split(data);
        if (slices.isEmpty()) slices.add(new byte[0]);
        if (slices.size() > MAX_PARTS) throw new IllegalArgumentException("File is too large to chunk.");
        String sha = sha256Hex(data);
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < slices.size(); i++) {
            String b64 = Base64.getEncoder().encodeToString(slices.get(i));
            messages.add("{\"v\":1,\"id\":\"" + id + "\",\"kind\":\"reply-data-chunk\",\"seq\":" + i +
                    ",\"parts\":" + slices.size() + ",\"sha256\":\"" + sha + "\",\"data\":\"" + b64 + "\"}");
        }
        return messages;
    }
}
