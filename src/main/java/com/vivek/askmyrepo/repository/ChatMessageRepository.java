package com.vivek.askmyrepo.repository;


import com.vivek.askmyrepo.entity.ChatMessage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByUserIdAndRepoKeyOrderByCreatedAtAsc(String userId, String repoKey);

    @Modifying
    @Query("DELETE FROM ChatMessage c WHERE c.userId = :userId AND c.repoKey = :repoKey")
    void deleteByUserIdAndRepoKey(@Param("userId") String userId, @Param("repoKey") String repoKey);
}