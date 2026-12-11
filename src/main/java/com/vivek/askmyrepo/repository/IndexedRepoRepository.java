package com.vivek.askmyrepo.repository;


import com.vivek.askmyrepo.entity.IndexedRepo;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IndexedRepoRepository extends JpaRepository<IndexedRepo, Long> {
    List<IndexedRepo> findByUserIdOrderByUpdatedAtDesc(String userId);
    Optional<IndexedRepo> findByUserIdAndRepoKey(String userId, String repoKey);
    List<IndexedRepo> findByRepoKey(String repoKey);
    boolean existsByRepoKey(String repoKey);
}