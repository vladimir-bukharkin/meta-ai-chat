package com.metachat.web;

import com.metachat.audit.api.AuditTrail;
import com.metachat.harnessx.api.McpRegistry;
import com.metachat.harnessx.api.Skills;
import com.metachat.quota.api.TokenBudgets;
import com.metachat.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Админ-эндпоинты (роль admin проверяется SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final McpRegistry mcp;
    private final Skills skills;
    private final TokenBudgets quotas;
    private final AuditTrail audit;

    public record McpRequest(@NotBlank String name, @NotBlank String transport,
                             @NotBlank String url, Map<String, Object> config) {}

    public record McpPatch(Boolean enabled) {}

    public record SkillRequest(@NotBlank String name, String description, String taskType,
                               @NotBlank String content) {}

    public record QuotaRequest(long dailyTokens, long monthlyTokens, int maxConcurrent) {}

    @GetMapping("/mcp")
    public List<McpRegistry.ServerView> mcpList() {
        return mcp.list();
    }

    @PostMapping("/mcp")
    public McpRegistry.ServerView mcpRegister(@Valid @RequestBody McpRequest request) {
        return mcp.register(request.name(), request.transport(), request.url(), request.config());
    }

    @PatchMapping("/mcp/{id}")
    public McpRegistry.ServerView mcpPatch(@PathVariable String id, @RequestBody McpPatch patch) {
        // null enabled — не «выключить», а некорректный partial-update: не трогаем сервер молча.
        if (patch.enabled() == null) {
            throw new IllegalArgumentException("Поле enabled обязательно");
        }
        return mcp.setEnabled(id, patch.enabled());
    }

    @DeleteMapping("/mcp/{id}")
    public void mcpDelete(@PathVariable String id) {
        mcp.delete(id);
    }

    @GetMapping("/skills")
    public List<Skills.SkillView> skillList() {
        return skills.list();
    }

    @PostMapping("/skills")
    public Skills.SkillView skillUpload(@Valid @RequestBody SkillRequest request) {
        return skills.upload(request.name(), request.description(), request.taskType(), request.content());
    }

    @DeleteMapping("/skills/{name}")
    public void skillDelete(@PathVariable String name) {
        skills.delete(name);
    }

    @GetMapping("/quotas")
    public TokenBudgets.UsageSummary quota(@RequestParam String userId) {
        return quotas.summary(new UserId(userId));
    }

    @PutMapping("/quotas/{userId}")
    public void setQuota(@PathVariable String userId, @RequestBody QuotaRequest request) {
        quotas.setQuota(new UserId(userId), request.dailyTokens(), request.monthlyTokens(),
                request.maxConcurrent());
    }

    @GetMapping("/audit")
    public List<AuditTrail.AuditEntry> audit(@RequestParam(defaultValue = "100") int limit) {
        return audit.recent(limit);
    }
}