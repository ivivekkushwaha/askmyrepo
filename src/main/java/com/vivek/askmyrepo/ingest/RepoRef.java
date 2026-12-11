package com.vivek.askmyrepo.ingest;



import com.vivek.askmyrepo.exception.BadRequestException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record RepoRef(String owner, String repo) {
    private static final Pattern P = Pattern.compile(
            "^https://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?$");

    public static RepoRef parse(String url) {
        if (url == null) throw new BadRequestException("Please paste a GitHub repo URL.");
        Matcher m = P.matcher(url.trim());
        if (!m.matches()) {
            throw new BadRequestException("Use a URL like https://github.com/owner/repo");
        }
        return new RepoRef(m.group(1), m.group(2));
    }

    public String key() { return owner + "/" + repo; }

    public String canonicalUrl() { return "https://github.com/" + owner + "/" + repo; }
}