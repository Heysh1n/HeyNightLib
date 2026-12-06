package com.hs1n.heynightlib.util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Strict path containment and filename sanitization guards against Path Traversal
 * and arbitrary server file read/overwrite vulnerabilities.
 */
public final class PathSecurity {
    public static final Pattern SAFE_NAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final Pattern SAFE_EXTENSION_PATTERN = Pattern.compile("^(\\.[a-zA-Z0-9_-]{1,16})?$");

    private PathSecurity() {
    }

    /**
     * Checks whether {@code name} strictly satisfies {@code ^[a-zA-Z0-9_-]{1,64}$}.
     */
    public static boolean isValidSafeName(String name) {
        return name != null && SAFE_NAME_PATTERN.matcher(name).matches();
    }

    /**
     * Validates that {@code name} matches {@code ^[a-zA-Z0-9_-]{1,64}$}, throwing
     * {@link IllegalArgumentException} otherwise.
     */
    public static String requireSafeName(String name, String label) {
        if (!isValidSafeName(name)) {
            throw new IllegalArgumentException(
                    "Unsafe " + (label == null ? "name" : label)
                            + ": must match " + SAFE_NAME_PATTERN.pattern()
            );
        }
        return name;
    }

    /**
     * Strips any unsafe characters from {@code raw} to produce a strictly valid
     * {@code ^[a-zA-Z0-9_-]{1,64}$} identifier, falling back to {@code fallback} if empty.
     */
    public static String sanitizeName(String raw, String fallback) {
        String safeFallback = isValidSafeName(fallback) ? fallback : "unnamed";
        if (raw == null || raw.isEmpty()) {
            return safeFallback;
        }
        StringBuilder sb = new StringBuilder(Math.min(64, raw.length()));
        for (int i = 0; i < raw.length() && sb.length() < 64; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_'
                    || c == '-') {
                sb.append(c);
            }
        }
        return sb.isEmpty() ? safeFallback : sb.toString();
    }

    /**
     * Verifies that {@code targetPath} resolves strictly inside {@code baseDir} and is not a symbolic link.
     *
     * @throws SecurityException if {@code targetPath} escapes {@code baseDir} or is a symlink
     */
    public static Path assertWithinDirectory(Path baseDir, Path targetPath) {
        Objects.requireNonNull(baseDir, "baseDir");
        Objects.requireNonNull(targetPath, "targetPath");
        Path normalizedBase = baseDir.toAbsolutePath().normalize();
        Path normalizedTarget = targetPath.toAbsolutePath().normalize();
        if (!normalizedTarget.startsWith(normalizedBase) || normalizedTarget.equals(normalizedBase)) {
            throw new SecurityException(
                    "Path traversal blocked: '" + normalizedTarget + "' escapes base directory '" + normalizedBase + "'"
            );
        }
        if (Files.isSymbolicLink(normalizedTarget)) {
            throw new SecurityException("Symbolic link target blocked: '" + normalizedTarget + "'");
        }
        return normalizedTarget;
    }

    /**
     * Resolves a single child file {@code baseName + extension} strictly inside {@code baseDir},
     * enforcing {@code ^[a-zA-Z0-9_-]{1,64}$} on {@code baseName} and path-prefix containment.
     */
    public static Path resolveSafeChild(Path baseDir, String baseName, String extension) {
        Objects.requireNonNull(baseDir, "baseDir");
        requireSafeName(baseName, "file name");
        String ext = extension == null ? "" : extension;
        if (!SAFE_EXTENSION_PATTERN.matcher(ext).matches()) {
            throw new IllegalArgumentException("Unsafe file extension: '" + ext + "'");
        }
        Path normalizedBase = baseDir.toAbsolutePath().normalize();
        Path resolved = normalizedBase.resolve(baseName + ext);
        return assertWithinDirectory(normalizedBase, resolved);
    }

    /**
     * Resolves a sibling temporary file ({@code <fileName>.tmp}) and verifies it remains inside {@code baseDir}.
     */
    public static Path resolveSafeSiblingTemp(Path baseDir, Path targetPath) {
        Path safeTarget = assertWithinDirectory(baseDir, targetPath);
        Path fileName = safeTarget.getFileName();
        if (fileName == null) {
            throw new SecurityException("Invalid target path without file name: " + safeTarget);
        }
        Path tmp = safeTarget.resolveSibling(fileName + ".tmp");
        return assertWithinDirectory(baseDir, tmp);
    }
}
