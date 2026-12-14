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
public class TaskResponse {
    private String id;
    private String title;
    private String description;
    private String dependencyTaskId;
    private String dependencyTaskTitle;
    private TaskStatus dependencyStatus;
    private String assignedExecutorId;
    private String assignedExecutorName;
    private String createdBy;
    private String createdByName;
    private TaskStatus status;
    private boolean eligibleForExecution;
    private Instant createdAt;
    private Instant updatedAt;
}
