package com.metachat.quota.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface TokenUsageRepository extends JpaRepository<TokenUsageEntity, Long> {

    @Query("select coalesce(sum(u.inputTokens + u.outputTokens), 0) from TokenUsageEntity u "
            + "where u.userId = :userId and u.ts >= :since")
    long sumTokensSince(@Param("userId") String userId, @Param("since") Instant since);
}