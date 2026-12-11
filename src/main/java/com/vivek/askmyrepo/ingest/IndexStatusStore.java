package com.vivek.askmyrepo.ingest;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class IndexStatusStore {
    private final JdbcTemplate jdbc;

    public IndexStatusStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @EventListener(ApplicationReadyEvent.class)
    void failInterruptedJobs() {
        jdbc.update("""
                UPDATE index_job SET state = 'FAILED', updated_at = now(),
                       message = 'Interrupted by a server restart. Please index again.'
                WHERE state IN ('QUEUED', 'INDEXING')
                """);
        jdbc.update("""
                UPDATE indexed_repos SET status = 'FAILED', updated_at = now()
                WHERE status IN ('QUEUED', 'INDEXING')
                """);
    }

    /** Returns true if this call started a new job, false if one is already running. */
    public boolean tryStart(String key) {
        return jdbc.update("""
                INSERT INTO index_job (repo_key, state, done, total, message)
                VALUES (?, 'QUEUED', 0, 0, 'Queued')
                ON CONFLICT (repo_key) DO UPDATE
                   SET state = 'QUEUED', done = 0, total = 0, message = 'Queued', updated_at = now()
                 WHERE index_job.state NOT IN ('QUEUED', 'INDEXING')
                    OR index_job.updated_at < now() - interval '30 minutes'
                """, key) == 1;
    }

    public void set(String key, IndexStatus s) {
        Timestamp indexedAt = s.state() == IndexState.READY ? Timestamp.from(Instant.now()) : null;
        String msg = s.message();
        if (msg != null && msg.length() > 500) {
            msg = msg.substring(0, 500);
        }
        jdbc.update("""
                INSERT INTO index_job (repo_key, state, done, total, message, indexed_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (repo_key) DO UPDATE
                   SET state = EXCLUDED.state, done = EXCLUDED.done, total = EXCLUDED.total,
                       message = EXCLUDED.message, updated_at = now(),
                       indexed_at = COALESCE(EXCLUDED.indexed_at, index_job.indexed_at)
                """, key, s.state().name(), s.done(), s.total(), msg, indexedAt);
    }

    public IndexStatus get(String key) {
        List<IndexStatus> r = jdbc.query(
                "SELECT state, done, total, message FROM index_job WHERE repo_key = ?",
                (rs, i) -> new IndexStatus(IndexState.valueOf(rs.getString("state")),
                        rs.getInt("done"), rs.getInt("total"), rs.getString("message")),
                key);
        return r.isEmpty() ? null : r.get(0);
    }

    public boolean isRunning(String key) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM index_job
                WHERE repo_key = ? AND state IN ('QUEUED', 'INDEXING')
                  AND updated_at > now() - interval '30 minutes'
                """, Integer.class, key);
        return n != null && n > 0;
    }

    public void delete(String key) {
        jdbc.update("DELETE FROM index_job WHERE repo_key = ?", key);
    }
}