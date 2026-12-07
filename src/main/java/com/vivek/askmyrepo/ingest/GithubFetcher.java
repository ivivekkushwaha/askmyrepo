package com.vivek.askmyrepo.ingest;


import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class GithubFetcher {

    private final RestClient http = RestClient.create();
    private final FileFilter filter;
    private final IngestProperties props;

    public GithubFetcher(FileFilter filter, IngestProperties props) {
        this.filter = filter;
        this.props = props;
    }

    public List<RepoFile> fetch(String owner, String repo) throws IOException {
        byte[] zip;
        try {
            zip = http.get()
                    .uri("https://codeload.github.com/{o}/{r}/zip/HEAD", owner, repo)
                    .retrieve()
                    .body(byte[].class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("Repo not found, or it is private.");
        }
        if (zip == null || zip.length == 0) {
            throw new BadRequestException("Empty archive response from GitHub.");
        }

        List<RepoFile> files = new ArrayList<>();
        long total = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) continue;

                Path rel = Path.of(e.getName());
                if (rel.getNameCount() < 2) continue;
                rel = rel.subpath(1, rel.getNameCount());

                byte[] data = zis.readNBytes((int) Math.min(props.maxFileBytes() + 1, Integer.MAX_VALUE));
                if (!filter.accept(rel, data.length, props)) continue;

                if (files.size() >= props.maxFiles()) {
                    throw new BadRequestException(
                            "Repository exceeds the maximum allowed files (" + props.maxFiles() + ").");
                }
                if (total + data.length > props.maxTotalBytes()) {
                    throw new BadRequestException(
                            "Repository exceeds the maximum allowed size (" + props.maxTotalBytes() + " bytes).");
                }

                total += data.length;
                String normalizedPath = rel.toString().replace('\\', '/');
                files.add(new RepoFile(normalizedPath, new String(data, StandardCharsets.UTF_8)));
            }
        }
        return files;
    }
}