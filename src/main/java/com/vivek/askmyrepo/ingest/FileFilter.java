package com.vivek.askmyrepo.ingest;

import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Set;

@Component
public class FileFilter {
    private static final Set<String> SKIP_DIRS = Set.of(
            ".git", "node_modules", "target", "build", "dist",
            ".idea", ".next", "venv", "__pycache__");
    private static final Set<String> TEXT_EXT = Set.of(
            "java", "kt", "py", "js", "jsx", "ts", "tsx", "go", "rs",
            "c", "cpp", "h", "cs", "php", "rb", "sql", "xml", "yml",
            "yaml", "json", "md", "properties", "gradle", "html", "css");

    public boolean accept(Path relative, long size, IngestProperties p) {
        for (Path part : relative) {
            if (SKIP_DIRS.contains(part.toString())) return false;
        }
        String name = relative.getFileName().toString();
        if (name.endsWith(".lock") || name.equals("package-lock.json")) return false;
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
        Set<String> namedFiles = Set.of("readme", "dockerfile", "makefile");
        boolean okType = TEXT_EXT.contains(ext)
                || (dot < 0 && namedFiles.contains(name.toLowerCase()));
        return okType && size > 0 && size <= p.maxFileBytes();
    }
}