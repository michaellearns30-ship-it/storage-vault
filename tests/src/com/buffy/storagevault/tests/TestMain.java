package com.buffy.storagevault.tests;

import com.buffy.storagevault.core.Chunking;
import com.buffy.storagevault.core.JobAssembler;
import com.buffy.storagevault.core.PathSafety;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;

public class TestMain {
    private static int passed = 0;
    private static int failed = 0;

    private static void ok(boolean cond, String name) {
        if (cond) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static String rejected(String path) {
        try {
            PathSafety.normalize(path);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] args) {
        pathTests();
        chunkTests();
        assemblerTests();
        System.out.println("\n" + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void pathTests() {
        ok("notes/hello.txt".equals(PathSafety.normalize("notes/hello.txt")), "plain nested path accepted");
        ok("photo.png".equals(PathSafety.normalize("photo.png")), "plain file name accepted");
        ok("my file (1).txt".equals(PathSafety.normalize("my file (1).txt")), "spaces and brackets accepted");
        ok("pics/2026/cat_01.PNG".equals(PathSafety.normalize("pics/2026/cat_01.PNG")), "deep folder path accepted");
        ok("".equals(PathSafety.normalize("", true)), "empty path is the root when allowed");
        ok(PathSafety.parentOf("a/b/c.txt").equals("a/b"), "parentOf nested");
        ok(PathSafety.parentOf("c.txt").equals(""), "parentOf root file");
        ok(PathSafety.nameOf("a/b/c.txt").equals("c.txt"), "nameOf nested");
        ok(PathSafety.isSafeId("0f8fad5b-d9cb-469f-a165-70867728950e"), "uuid job id accepted");
        ok(!PathSafety.isSafeId("../x"), "unsafe job id rejected");
        ok(!PathSafety.isSafeId("a b"), "job id with space rejected");
        ok(!PathSafety.isSafeId(""), "empty job id rejected");

        String[] bad = {
                null, "", " ", "/etc/passwd", "/", "..", "../secret.txt", "notes/../../secret.txt",
                "notes/..", "notes/../x", "notes//hello.txt", "notes/./hello.txt", "notes/", "notes\\hello.txt",
                "\\evil", "C:secret.txt", "notes/a:b.txt", "notes/a\u0000b.txt", "notes/a\nb.txt",
                " notes/a.txt", "notes/a.txt ", "notes/ leading.txt", ".", "notes/."
        };
        for (String p : bad) {
            String msg = rejected(p);
            ok(msg != null, "reject " + describe(p) + (msg == null ? "" : " (" + msg + ")") .replace(" ()", ""));
        }

        StringBuilder deep = new StringBuilder("a");
        for (int i = 0; i < PathSafety.MAX_DEPTH; i++) deep.append("/a");
        ok(rejected(deep.toString()) != null, "reject path deeper than limit");

        StringBuilder longPart = new StringBuilder();
        for (int i = 0; i < PathSafety.MAX_PART_LENGTH + 1; i++) longPart.append('a');
        ok(rejected(longPart.toString()) != null, "reject part longer than limit");

        StringBuilder longPath = new StringBuilder();
        while (longPath.length() <= PathSafety.MAX_PATH_LENGTH) longPath.append("abcdefghij/");
        longPath.append("x.txt");
        ok(rejected(longPath.toString()) != null, "reject path longer than limit");

        ok(rejected("../secret.txt") != null, "reject leading ..");
        ok(rejected("a/../../b") != null, "reject middle ..");
        ok(rejected("/data/data/other") != null, "reject absolute path");
        ok(rejected("dir\\..\\secret") != null, "reject backslash escape");
    }

    private static String describe(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append("\"").toString();
    }

    private static void chunkTests() {
        ok(Chunking.sha256Hex("abc".getBytes(StandardCharsets.UTF_8))
                .equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "sha256 of abc matches known vector");
        ok(Chunking.sha256Hex(new byte[0])
                .equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "sha256 of empty bytes matches known vector");

        Random rnd = new Random(42);
        int[] sizes = {0, 1, 100, Chunking.CHUNK_BYTES - 1, Chunking.CHUNK_BYTES, Chunking.CHUNK_BYTES + 1, 60000, 180000};
        for (int size : sizes) {
            byte[] data = new byte[size];
            rnd.nextBytes(data);
            List<String> encoded = Chunking.encodeChunksBase64(data);
            byte[] back = Chunking.decodeChunksBase64(encoded);
            ok(Arrays.equals(data, back), "base64 chunk round trip for " + size + " bytes");
            int expectedParts = size == 0 ? 0 : (size + Chunking.CHUNK_BYTES - 1) / Chunking.CHUNK_BYTES;
            ok(encoded.size() == expectedParts, "chunk count for " + size + " bytes is " + expectedParts);
            for (int i = 0; i < encoded.size(); i++) {
                byte[] part = Base64.getDecoder().decode(encoded.get(i));
                ok(part.length <= Chunking.CHUNK_BYTES, "chunk " + i + " of " + size + " fits chunk size");
            }
        }

        // A reply JSON just over the inline limit splits into chunks that fit ntfy's 4 KB message limit.
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 600; i++) big.append("line ").append(i).append(" of the reply text\n");
        String reply = "{\"v\":1,\"id\":\"job-1234\",\"kind\":\"reply\",\"ok\":true,\"result\":{\"content\":\""
                + big.toString().replace("\n", "\\n").replace("\"", "\\\"") + "\"}}";
        List<String> msgs = Chunking.replyChunkMessages("job-1234", reply);
        ok(msgs.size() > 1, "large reply splits into several chunks (" + msgs.size() + ")");
        boolean sizesOk = true;
        List<byte[]> parts = new ArrayList<>();
        for (String msg : msgs) {
            if (msg.getBytes(StandardCharsets.UTF_8).length > 4000) sizesOk = false;
            int start = msg.indexOf("\"data\":\"") + 8;
            int end = msg.lastIndexOf("\"");
            parts.add(Base64.getDecoder().decode(msg.substring(start, end)));
        }
        ok(sizesOk, "every reply chunk message stays under 4000 bytes");
        byte[] joined = Chunking.join(parts);
        ok(new String(joined, StandardCharsets.UTF_8).equals(reply), "reply chunks join back to the full reply");
        ok(msgContains(msgs.get(0), "\"parts\":" + msgs.size()) && msgContains(msgs.get(0), "\"seq\":0"), "reply chunk carries seq and parts");
        ok(msgContains(msgs.get(0), Chunking.sha256Hex(reply.getBytes(StandardCharsets.UTF_8))), "reply chunk carries sha256 of the full reply");

        List<String> dataMsgs = Chunking.replyDataChunkMessages("job-1234", new byte[7000]);
        ok(dataMsgs.size() == 3, "7000 data bytes become 3 chunks");
        boolean dataSizesOk = true;
        for (String msg : dataMsgs) {
            if (msg.getBytes(StandardCharsets.UTF_8).length > 4000) dataSizesOk = false;
        }
        ok(dataSizesOk, "every data chunk message stays under 4000 bytes");
        ok(msgContains(dataMsgs.get(0), "\"kind\":\"reply-data-chunk\""), "data chunk has reply-data-chunk kind");

        boolean rejectedId = false;
        try {
            Chunking.replyChunkMessages("bad id!", "{}");
        } catch (IllegalArgumentException e) {
            rejectedId = true;
        }
        ok(rejectedId, "reply chunk rejects unsafe job id");
    }

    private static boolean msgContains(String msg, String piece) {
        return msg != null && msg.contains(piece);
    }

    private static void assemblerTests() {
        byte[] data = new byte[12345];
        new Random(7).nextBytes(data);
        List<byte[]> slices = Chunking.split(data);
        String sha = Chunking.sha256Hex(data);

        JobAssembler a = new JobAssembler(slices.size(), data.length, sha);
        ok(!a.isComplete(), "assembler starts incomplete");
        // Feed parts out of order.
        for (int i = slices.size() - 1; i >= 0; i--) {
            a.put(i, slices.get(i));
        }
        ok(a.isComplete(), "assembler completes after last part");
        ok(Arrays.equals(a.assemble(), data), "assembler joins parts in the right order");

        // Duplicate part does not count twice.
        JobAssembler b = new JobAssembler(2, 4, Chunking.sha256Hex(new byte[]{1, 2, 3, 4}));
        b.put(0, new byte[]{1, 2});
        b.put(0, new byte[]{1, 2});
        ok(!b.isComplete(), "duplicate part does not complete the job");
        b.put(1, new byte[]{3, 4});
        ok(b.isComplete() && Arrays.equals(b.assemble(), new byte[]{1, 2, 3, 4}), "assembler works with two parts");

        // Bad checksum is rejected.
        JobAssembler c = new JobAssembler(1, 3, Chunking.sha256Hex(new byte[]{9, 9, 9}));
        c.put(0, new byte[]{1, 2, 3});
        boolean badSha = false;
        try {
            c.assemble();
        } catch (IllegalArgumentException e) {
            badSha = e.getMessage().contains("Checksum");
        }
        ok(badSha, "assembler rejects a bad checksum");

        // Bad size is rejected.
        JobAssembler d = new JobAssembler(1, 99, Chunking.sha256Hex(new byte[]{1, 2, 3}));
        d.put(0, new byte[]{1, 2, 3});
        boolean badSize = false;
        try {
            d.assemble();
        } catch (IllegalArgumentException e) {
            badSize = e.getMessage().contains("size");
        }
        ok(badSize, "assembler rejects a wrong total size");

        // Missing part cannot assemble.
        JobAssembler e = new JobAssembler(2, 4, "");
        e.put(0, new byte[]{1, 2});
        boolean missing = false;
        try {
            e.assemble();
        } catch (IllegalArgumentException ex) {
            missing = true;
        }
        ok(missing, "assembler refuses to assemble with a missing part");

        // Bad part index and bad counts are rejected.
        boolean badIndex = false;
        try {
            new JobAssembler(2, 4, "").put(5, new byte[]{1});
        } catch (IllegalArgumentException ex) {
            badIndex = true;
        }
        ok(badIndex, "assembler rejects a bad part index");
        boolean badParts = false;
        try {
            new JobAssembler(0, 4, "");
        } catch (IllegalArgumentException ex) {
            badParts = true;
        }
        ok(badParts, "assembler rejects zero parts");
    }
}
