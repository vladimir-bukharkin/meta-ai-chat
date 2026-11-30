package com.metachat.quota.internal;

import org.springframework.data.jpa.repository.JpaRepository;

public interface QuotaRepository extends JpaRepository<QuotaEntity, String> {
}