package com.buffy.storagevault.core;

/**
 * Pure Java path checks for the vault folder. Every job path goes through
 * normalize() before the app touches the picked folder. Anything that could
 * step outside that folder is rejected with IllegalArgumentException.
 */
public final class PathSafety {
    public static final int MAX_PATH_LENGTH = 512;
    public static final int MAX_PART_LENGTH = 128;
    public static final int MAX_DEPTH = 12;

    private PathSafety() {}

    /** Normalizes a file or folder path inside the vault folder. Empty is not allowed. */
    public static String normalize(String path) {
        return normalize(path, false);
    }

    /** Same as normalize(), but an empty path means the vault folder itself when allowRoot is true. */
    public static String normalize(String path, boolean allowRoot) {
        if (path == null) {
            if (allowRoot) return "";
            throw new IllegalArgumentException("Path is required.");
        }
        if (path.isEmpty()) {
            if (allowRoot) return "";
            throw new IllegalArgumentException("Path is required.");
        }
        if (path.charAt(0) == '/') {
            throw new IllegalArgumentException("Path must not start with /.");
        }
        if (path.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("Path is too long.");
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '\\') {
                throw new IllegalArgumentException("Path must not contain a backslash.");
            }
            if (c < 0x20 || c == 0x7f) {
                throw new IllegalArgumentException("Path must not contain control characters.");
            }
        }
        String[] parts = path.split("/", -1);
        if (parts.length > MAX_DEPTH) {
            throw new IllegalArgumentException("Path is too deep.");
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Path must not contain empty, . or .. parts.");
            }
            if (part.length() > MAX_PART_LENGTH) {
                throw new IllegalArgumentException("A path part is too long.");
            }
            if (part.indexOf(':') >= 0) {
                throw new IllegalArgumentException("Path must not contain a colon.");
            }
            if (!part.equals(part.trim())) {
                throw new IllegalArgumentException("A path part must not start or end with a space.");
            }
            if (i > 0) out.append('/');
            out.append(part);
        }
        return out.toString();
    }

    public static String parentOf(String normalizedPath) {
        int i = normalizedPath.lastIndexOf('/');
        return i < 0 ? "" : normalizedPath.substring(0, i);
    }

    public static String nameOf(String normalizedPath) {
        int i = normalizedPath.lastIndexOf('/');
        return i < 0 ? normalizedPath : normalizedPath.substring(i + 1);
    }

    /** Job ids come from the vault server. Only these characters are accepted in replies. */
    public static boolean isSafeId(String id) {
        if (id == null || id.isEmpty() || id.length() > 64) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }
}
