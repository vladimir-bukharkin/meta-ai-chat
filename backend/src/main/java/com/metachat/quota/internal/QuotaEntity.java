package com.metachat.quota.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(schema = "quota", name = "quotas")
@Getter
@Setter
@NoArgsConstructor
public class QuotaEntity {

    @Id
    @Column(name = "user_id", length = 64)
    private String userId;

    @Column(name = "daily_tokens", nullable = false)
    private long dailyTokens;

    @Column(name = "monthly_tokens", nullable = false)
    private long monthlyTokens;

    @Column(name = "max_concurrent", nullable = false)
    private int maxConcurrent;
}