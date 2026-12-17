package com.buffy.storagevault;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import com.buffy.storagevault.core.Chunking;
import com.buffy.storagevault.core.PathSafety;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * All file work happens through Android's folder picker grant for one folder.
 * The app never asks for broad storage permission. Every relative path is
 * checked by PathSafety, then each part is looked up as a child document
 * starting at the picked folder, so a path cannot walk out of it.
 */
public class VaultStore {
    public static final int MAX_FILE_BYTES = 1900000;
    private static final String[] PROJECTION = {
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
    };

    private final ContentResolver cr;
    private final Uri treeUri;
    private final String rootId;

    public VaultStore(Context c) {
        ContentResolver resolver = c.getApplicationContext().getContentResolver();
        cr = resolver;
        String raw = Store.folderUri(c);
        if (raw == null || raw.isEmpty()) {
            throw new VaultException("NO_FOLDER", "No vault folder picked. Open Storage Vault on the phone and pick a folder.");
        }
        Uri parsed;
        String id;
        try {
            parsed = Uri.parse(raw);
            id = DocumentsContract.getTreeDocumentId(parsed);
        } catch (Exception e) {
            throw new VaultException("NO_FOLDER", "The saved vault folder is not valid. Pick the folder again in Storage Vault.");
        }
        if (parsed == null || id == null || id.isEmpty()) {
            throw new VaultException("NO_FOLDER", "No vault folder picked. Open Storage Vault on the phone and pick a folder.");
        }
        treeUri = parsed;
        rootId = id;
    }

    private static final class Doc {
        String id = "";
        String name = "";
        String mime = "";
        long size = 0;
        long modified = 0;

        boolean isDir() {
            return Document.MIME_TYPE_DIR.equals(mime);
        }
    }

    private static Doc readDoc(android.database.Cursor c) {
        Doc d = new Doc();
        d.id = c.getString(0) == null ? "" : c.getString(0);
        d.name = c.getString(1) == null ? "" : c.getString(1);
        d.mime = c.getString(2) == null ? "" : c.getString(2);
        d.size = c.isNull(3) ? 0 : c.getLong(3);
        d.modified = c.isNull(4) ? 0 : c.getLong(4);
        return d;
    }

    private VaultException permissionLost() {
        return new VaultException("PERMISSION_LOST", "Storage Vault lost permission for the vault folder. Open Storage Vault on the phone and pick the folder again.");
    }

    private android.database.Cursor query(Uri uri) {
        try {
            return cr.query(uri, PROJECTION, null, null, null);
        } catch (SecurityException e) {
            throw permissionLost();
        } catch (Exception e) {
            throw new VaultException("IO_ERROR", "Could not read the vault folder: " + e.getMessage());
        }
    }

    private Doc rootDoc() {
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId);
        android.database.Cursor c = query(uri);
        if (c == null) return null;
        try {
            if (!c.moveToFirst()) return null;
            return readDoc(c);
        } finally {
            c.close();
        }
    }

    private List<Doc> children(String parentId) {
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId);
        android.database.Cursor c = query(uri);
        if (c == null) throw permissionLost();
        List<Doc> out = new ArrayList<>();
        try {
            while (c.moveToNext()) out.add(readDoc(c));
        } finally {
            c.close();
        }
        return out;
    }

    private Doc findChild(String parentId, String name) {
        for (Doc d : children(parentId)) {
            if (d.name.equals(name)) return d;
        }
        return null;
    }

    private Doc resolve(String normalizedPath) {
        if (normalizedPath.isEmpty()) return rootDoc();
        String currentId = rootId;
        Doc current = null;
        for (String part : normalizedPath.split("/")) {
            Doc child = findChild(currentId, part);
            if (child == null) return null;
            current = child;
            currentId = child.id;
        }
        return current;
    }

    private String createDocument(String parentId, String mime, String name) {
        Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId);
        Uri created;
        try {
            created = DocumentsContract.createDocument(cr, parentUri, mime, name);
        } catch (SecurityException e) {
            throw permissionLost();
        } catch (Exception e) {
            throw new VaultException("IO_ERROR", "Could not create " + name + " in the vault folder: " + e.getMessage());
        }
        if (created == null) {
            throw new VaultException("IO_ERROR", "Android would not create " + name + " in the vault folder.");
        }
        String id = DocumentsContract.getDocumentId(created);
        if (id == null || id.isEmpty()) throw new VaultException("IO_ERROR", "Android created " + name + " but returned no id.");
        return id;
    }

    private String ensureDir(String normalizedDir) {
        if (normalizedDir.isEmpty()) return rootId;
        String parentId = rootId;
        for (String part : normalizedDir.split("/")) {
            Doc existing = findChild(parentId, part);
            if (existing != null) {
                if (!existing.isDir()) {
                    throw new VaultException("NOT_A_DIR", "A file has that folder name: " + part);
                }
                parentId = existing.id;
            } else {
                parentId = createDocument(parentId, Document.MIME_TYPE_DIR, part);
            }
        }
        return parentId;
    }

    public static String guessMime(String name) {
        String s = name == null ? "" : name.toLowerCase();
        if (s.endsWith(".png")) return "image/png";
        if (s.endsWith(".jpg") || s.endsWith(".jpeg")) return "image/jpeg";
        if (s.endsWith(".gif")) return "image/gif";
        if (s.endsWith(".webp")) return "image/webp";
        if (s.endsWith(".bmp")) return "image/bmp";
        if (s.endsWith(".heic")) return "image/heic";
        if (s.endsWith(".txt") || s.endsWith(".md") || s.endsWith(".log")) return "text/plain";
        if (s.endsWith(".json")) return "application/json";
        if (s.endsWith(".csv")) return "text/csv";
        if (s.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }

    public static boolean isImage(String mime, String name) {
        if (mime != null && mime.toLowerCase().startsWith("image/")) return true;
        String g = guessMime(name);
        return g.startsWith("image/");
    }

    public String folderName() {
        Doc root = rootDoc();
        if (root == null) throw permissionLost();
        return root.name == null || root.name.isEmpty() ? "Vault" : root.name;
    }

    public JSONArray list(String path) {
        String norm;
        try {
            norm = PathSafety.normalize(path == null ? "" : path, true);
        } catch (IllegalArgumentException e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        String parentId;
        if (norm.isEmpty()) {
            parentId = rootId;
        } else {
            Doc dir = resolve(norm);
            if (dir == null) throw new VaultException("NOT_FOUND", "Folder not found in the vault folder: " + norm);
            if (!dir.isDir()) throw new VaultException("NOT_A_DIR", "That path is a file, not a folder: " + norm);
            parentId = dir.id;
        }
        List<Doc> docs = children(parentId);
        Collections.sort(docs, new Comparator<Doc>() {
            @Override
            public int compare(Doc a, Doc b) {
                if (a.isDir() != b.isDir()) return a.isDir() ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        JSONArray entries = J.arr();
        for (Doc d : docs) {
            if (d.name.isEmpty()) continue;
            String childPath = norm.isEmpty() ? d.name : norm + "/" + d.name;
            J.add(entries, J.obj(
                    "name", d.name,
                    "path", childPath,
                    "type", d.isDir() ? "dir" : "file",
                    "size", d.isDir() ? 0 : d.size,
                    "mime", d.mime,
                    "modified", d.modified));
        }
        return entries;
    }

    public byte[] read(String path) {
        String norm;
        try {
            norm = PathSafety.normalize(path);
        } catch (IllegalArgumentException e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        Doc d = resolve(norm);
        if (d == null) throw new VaultException("NOT_FOUND", "File not found in the vault folder: " + norm);
        if (d.isDir()) throw new VaultException("IS_A_DIR", "That path is a folder, not a file: " + norm);
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, d.id);
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new VaultException("IO_ERROR", "Could not open the file: " + norm);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_FILE_BYTES) {
                    throw new VaultException("TOO_LARGE", "File is larger than the 1.9 MB phone transfer limit.");
                }
            }
            return out.toByteArray();
        } catch (SecurityException e) {
            throw permissionLost();
        } catch (VaultException e) {
            throw e;
        } catch (Exception e) {
            throw new VaultException("IO_ERROR", "Could not read the file: " + e.getMessage());
        }
    }

    public JSONObject write(String path, byte[] data, String mime) {
        String norm;
        try {
            norm = PathSafety.normalize(path);
        } catch (IllegalArgumentException e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        byte[] bytes = data == null ? new byte[0] : data;
        if (bytes.length > MAX_FILE_BYTES) {
            throw new VaultException("TOO_LARGE", "File is larger than the 1.9 MB phone transfer limit.");
        }
        String parentPath;
        String name;
        try {
            parentPath = PathSafety.parentOf(norm);
            name = PathSafety.nameOf(norm);
        } catch (Exception e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        String parentId = ensureDir(parentPath);
        Doc existing = findChild(parentId, name);
        String useMime = (mime == null || mime.isEmpty()) ? guessMime(name) : mime;
        String docId;
        if (existing != null) {
            if (existing.isDir()) throw new VaultException("IS_A_DIR", "A folder has that name: " + norm);
            docId = existing.id;
        } else {
            docId = createDocument(parentId, useMime, name);
        }
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
        try {
            OutputStream os;
            try {
                os = cr.openOutputStream(uri, "wt");
            } catch (Exception first) {
                os = cr.openOutputStream(uri, "w");
            }
            if (os == null) throw new VaultException("IO_ERROR", "Could not open the file to write it.");
            try {
                os.write(bytes);
                os.flush();
            } finally {
                os.close();
            }
        } catch (SecurityException e) {
            throw permissionLost();
        } catch (VaultException e) {
            throw e;
        } catch (Exception e) {
            throw new VaultException("IO_ERROR", "Could not write the file: " + e.getMessage());
        }
        return J.obj(
                "path", norm,
                "size", bytes.length,
                "sha256", Chunking.sha256Hex(bytes),
                "mime", useMime,
                "saved", true);
    }

    public JSONObject delete(String path) {
        String norm;
        try {
            norm = PathSafety.normalize(path);
        } catch (IllegalArgumentException e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        Doc d = resolve(norm);
        if (d == null) throw new VaultException("NOT_FOUND", "File not found in the vault folder: " + norm);
        if (d.isDir()) throw new VaultException("IS_A_DIR", "Folders cannot be deleted. Delete files only.");
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, d.id);
        try {
            boolean gone = DocumentsContract.deleteDocument(cr, uri);
            if (!gone) throw new VaultException("IO_ERROR", "Android did not delete the file: " + norm);
        } catch (SecurityException e) {
            throw permissionLost();
        } catch (VaultException e) {
            throw e;
        } catch (Exception e) {
            throw new VaultException("IO_ERROR", "Could not delete the file: " + e.getMessage());
        }
        return J.obj("deleted", true, "path", norm);
    }

    public JSONObject stat(String path) {
        String norm;
        try {
            norm = PathSafety.normalize(path);
        } catch (IllegalArgumentException e) {
            throw new VaultException("BAD_PATH", e.getMessage());
        }
        Doc d = resolve(norm);
        if (d == null) return J.obj("exists", false, "path", norm);
        if (d.isDir()) {
            return J.obj("exists", true, "path", norm, "type", "dir", "size", 0, "mime", d.mime, "modified", d.modified);
        }
        byte[] bytes = read(norm);
        return J.obj(
                "exists", true,
                "path", norm,
                "type", "file",
                "size", bytes.length,
                "mime", d.mime,
                "modified", d.modified,
                "sha256", Chunking.sha256Hex(bytes));
    }

    public JSONObject info() {
        String folder = folderName();
        long[] counts = new long[2];
        walk(rootId, 0, counts);
        return J.obj(
                "configured", true,
                "folder", folder,
                "fileCount", counts[0],
                "totalBytes", counts[1],
                "version", "0.1.0",
                "versionCode", 1);
    }

    private void walk(String parentId, int depth, long[] counts) {
        if (depth > 6 || counts[0] > 20000) return;
        for (Doc d : children(parentId)) {
            if (d.isDir()) {
                walk(d.id, depth + 1, counts);
            } else {
                counts[0]++;
                counts[1] += Math.max(0, d.size);
            }
        }
    }
}
