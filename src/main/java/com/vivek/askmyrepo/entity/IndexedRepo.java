package com.vivek.askmyrepo.entity;


import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "indexed_repos",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "repo_key"})
)
public class IndexedRepo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "repo_key", nullable = false)
    private String repoKey; // e.g. "octocat/Hello-World"

    @Column(name = "repo_url", nullable = false)
    private String repoUrl;

    @Column(nullable = false)
    private String status; // INDEXING, READY, FAILED

    @Column(name = "chunk_count")
    private int chunkCount;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected IndexedRepo() {}

    public IndexedRepo(String userId, String repoKey, String repoUrl, String status, int chunkCount) {
        this.userId = userId;
        this.repoKey = repoKey;
        this.repoUrl = repoUrl;
        this.status = status;
        this.chunkCount = chunkCount;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public String getRepoKey() { return repoKey; }
    public String getRepoUrl() { return repoUrl; }
    public String getStatus() { return status; }
    public int getChunkCount() { return chunkCount; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void markUpdated(String status, int chunkCount) {
        this.status = status;
        this.chunkCount = chunkCount;
        this.updatedAt = Instant.now();
    }
}