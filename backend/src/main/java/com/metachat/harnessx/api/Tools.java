package com.metachat.harnessx.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/** ToolGateway (§11.5): манифест и исполнение MCP-инструментов для Python ToolProxy. */
public interface Tools {

    ToolManifestView manifest();

    InvocationResult invoke(String toolName, Map<String, Object> args, String userId,
                            String threadId, String requestId);

    record ToolManifestView(int version, List<ToolDescriptor> tools) {}

    // snake_case — контракт docs/schemas/tool-manifest.schema.json; Python ToolProxy читает input_schema/read_only.
    record ToolDescriptor(String name, String description,
                          @JsonProperty("input_schema") Map<String, Object> inputSchema,
                          String server, @JsonProperty("read_only") boolean readOnly) {}

    record InvocationResult(boolean ok, String content, String error) {}
}