package com.metachat.harnessx.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.harnessx.api.Tools;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** ToolGateway: манифест для Python ToolProxy + валидация/allowlist/аудит вызовов (§11.5). */
@Service
@RequiredArgsConstructor
@Slf4j
public class ToolGatewayService implements Tools {

    private final McpServerRepository servers;
    private final McpHost host;
    private final ObjectMapper mapper;

    private volatile ToolManifestView cachedManifest = new ToolManifestView(0, List.of());
    private volatile Map<String, JsonSchema> compiledSchemas = Map.of();

    @Override
    public synchronized ToolManifestView manifest() {
        // Версию фиксируем ДО discovery: bump во время сетевого обхода иначе оставит навсегда stale-манифест.
        int version = host.manifestVersion();
        if (cachedManifest.version() == version && !cachedManifest.tools().isEmpty()) {
            return cachedManifest;
        }
        List<ToolDescriptor> all = new ArrayList<>();
        for (McpServerEntity server : servers.findByEnabledTrue()) {
            try {
                all.addAll(host.discoverTools(server));
            } catch (Exception e) {
                log.warn("mcp_discover_failed server={} error={}", server.getName(), e.getMessage());
            }
        }
        // Компилируем JSON Schema один раз на манифест, а не на каждый вызов инструмента.
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        Map<String, JsonSchema> schemas = new HashMap<>();
        for (ToolDescriptor descriptor : all) {
            schemas.put(descriptor.name(), factory.getSchema(mapper.valueToTree(descriptor.inputSchema())));
        }
        cachedManifest = new ToolManifestView(version, all);
        compiledSchemas = schemas;
        return cachedManifest;
    }

    @Override
    public InvocationResult invoke(String toolName, Map<String, Object> args, String userId,
                                   String threadId, String requestId) {
        ToolDescriptor descriptor = manifest().tools().stream()
                .filter(t -> t.name().equals(toolName))
                .findFirst()
                .orElse(null);
        if (descriptor == null) {
            return new InvocationResult(false, null, "Инструмент не в манифесте/allowlist: " + toolName);
        }
        if (!descriptor.readOnly()) {
            return new InvocationResult(false, null, "Write-инструменты отключены до HITL (после MVP)");
        }
        try {
            JsonSchema schema = compiledSchemas.get(toolName);
            if (schema == null) {
                schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                        .getSchema(mapper.valueToTree(descriptor.inputSchema()));
            }
            Set<ValidationMessage> errors = schema.validate(mapper.valueToTree(args));
            if (!errors.isEmpty()) {
                return new InvocationResult(false, null, "Аргументы не прошли JSON Schema: " + errors);
            }
            McpServerEntity server = servers.findByEnabledTrue().stream()
                    .filter(s -> s.getName().equals(descriptor.server()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Сервер источника отключён"));
            String content = host.callTool(server, toolName, args);
            return new InvocationResult(true, content, null);
        } catch (Exception e) {
            log.warn("tool_invoke_failed tool={} request_id={} error={}", toolName, requestId, e.getMessage());
            return new InvocationResult(false, null, "Ошибка инструмента: " + e.getMessage());
        }
    }
}