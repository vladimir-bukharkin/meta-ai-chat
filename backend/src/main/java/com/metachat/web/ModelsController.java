package com.metachat.web;

import com.metachat.agentgateway.api.AgentRuns;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class ModelsController {

    private final AgentRuns agentRuns;

    @GetMapping
    public Map<String, Object> models() throws Exception {
        return agentRuns.availableModels();
    }
}