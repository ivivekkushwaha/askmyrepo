package com.vivek.askmyrepo.controller;

import com.vivek.askmyrepo.ingest.GithubFetcher;
import com.vivek.askmyrepo.ingest.RepoFile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
class IngestController {
    private final GithubFetcher fetcher;
    IngestController(GithubFetcher fetcher) { this.fetcher = fetcher; }

    @GetMapping("/test-fetch")
    List<String> test(@RequestParam String owner, @RequestParam String repo) throws IOException {
        return fetcher.fetch(owner, repo).stream().map(RepoFile::path).toList();
    }
}