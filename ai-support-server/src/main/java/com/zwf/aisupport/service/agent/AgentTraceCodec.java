package com.zwf.aisupport.service.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.zwf.aisupport.vo.AgentStepTraceVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Agent 执行轨迹 JSON 编解码器。
 */
@Component
public class AgentTraceCodec {
    private static final Logger log = LoggerFactory.getLogger(AgentTraceCodec.class);
    private static final TypeReference<List<AgentStepTraceVO>> TRACE_LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public AgentTraceCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper.copy()
                .findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public String encode(List<AgentStepTraceVO> steps) {
        if (steps == null || steps.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(steps);
        } catch (Exception exception) {
            log.warn("Failed to encode agent trace: {}", exception.getMessage());
            return "[]";
        }
    }

    public List<AgentStepTraceVO> decode(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<AgentStepTraceVO> parsed = objectMapper.readValue(json, TRACE_LIST_TYPE);
            return parsed == null ? List.of() : parsed;
        } catch (Exception exception) {
            log.warn("Failed to decode agent trace: {}", exception.getMessage());
            return List.of();
        }
    }
}
