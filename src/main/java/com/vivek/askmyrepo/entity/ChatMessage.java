package com.vivek.askmyrepo.entity;


import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "chat_messages",
        indexes = @Index(name = "idx_chat_user_repo", columnList = "user_id, repo_key, created_at")
)
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "repo_key", nullable = false)
    private String repoKey;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer;

    @Column(name = "sources_json", columnDefinition = "TEXT")
    private String sourcesJson; // JSON array of Source(path, startLine, endLine)

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected ChatMessage() {}

    public ChatMessage(String userId, String repoKey, String question, String answer, String sourcesJson) {
        this.userId = userId;
        this.repoKey = repoKey;
        this.question = question;
        this.answer = answer;
        this.sourcesJson = sourcesJson;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public String getRepoKey() { return repoKey; }
    public String getQuestion() { return question; }
    public String getAnswer() { return answer; }
    public String getSourcesJson() { return sourcesJson; }
    public Instant getCreatedAt() { return createdAt; }
}