package com.zwf.aisupport.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识整理 Agent 单步执行与工具调用轨迹记录，用于前后端可观测展示与审计回溯。
 */
@Data
public class AgentStepTraceVO {
    private String step;
    private String toolName;
    private String status;
    private String summary;
    private Long durationMs;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
}
