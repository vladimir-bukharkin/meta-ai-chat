package com.metachat.audit.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Публичный API модуля audit: журнал действий, инструментов и usage. */
public interface AuditTrail {

    void record(String userId, String action, Map<String, Object> payload);

    List<AuditEntry> recent(int limit);

    record AuditEntry(long id, String userId, String action, Map<String, Object> payload, Instant ts) {}
}