package org.mate.mate10.common;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class AttachmentResolver {
    private static final Path BASE = Paths.get("uploads").toAbsolutePath().normalize();

    private AttachmentResolver() {}
    public static Path resolve(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) return null;
        String clean = fileUrl.trim().replace('\\', '/');
        int q = clean.indexOf('?');
        if (q >= 0) clean = clean.substring(0, q);
        if (clean.startsWith("/")) clean = clean.substring(1);

        List<String> candidates;
        if (clean.startsWith("files/")) {
            String name = clean.substring("files/".length());
            candidates = List.of("uploads/qc/" + name, "uploads/" + name);
        } else if (clean.startsWith("uploads/")) {
            candidates = List.of(clean);
        } else {
            candidates = List.of("uploads/qc/" + clean);
        }

        for (String c : candidates) {
            Path p = Paths.get(c).toAbsolutePath().normalize();
            if (p.startsWith(BASE) && Files.isRegularFile(p)) return p;
        }
        return null;
    }
}
