package com.example.taskmanagement.dto;

import com.example.taskmanagement.enums.TaskStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ExecutionStatusResponse {
    private String taskId;
    private String taskTitle;
    private TaskStatus status;
    private String dependencyTaskId;
    private TaskStatus dependencyStatus;
    private boolean eligibleForExecution;
    private String assignedExecutorId;
    private String createdBy;
    private Instant updatedAt;
}
