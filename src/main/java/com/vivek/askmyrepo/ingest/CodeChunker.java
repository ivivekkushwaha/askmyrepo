package com.vivek.askmyrepo.ingest;

import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Component
public class CodeChunker {
    private static final int LINES_PER_CHUNK = 60;
    private static final int OVERLAP = 10;

    public List<Document> chunk(String repoKey, RepoFile file) {
        String[] lines = file.content().split("\n", -1);
        List<Document> out = new ArrayList<>();
        int step = LINES_PER_CHUNK - OVERLAP;

        for (int start = 0; start < lines.length; start += step) {
            int end = Math.min(start + LINES_PER_CHUNK, lines.length);
            String body = String.join("\n", Arrays.copyOfRange(lines, start, end));
            if (body.isBlank()) continue;

            String text = "File: " + file.path() + "\n\n" + body;
            out.add(new Document(text, Map.of(
                    "repo", repoKey,
                    "path", file.path(),
                    "startLine", start + 1,
                    "endLine", end)));
            if (end == lines.length) break;
        }
        return out;
    }
}