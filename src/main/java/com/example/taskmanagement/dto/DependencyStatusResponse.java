package com.example.taskmanagement.dto;

import com.example.taskmanagement.enums.TaskStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DependencyStatusResponse {
    private String taskId;
    private String taskTitle;
    private TaskStatus taskStatus;
    private boolean hasDependency;
    private String dependencyTaskId;
    private String dependencyTaskTitle;
    private TaskStatus dependencyStatus;
    private boolean dependencyCompleted;
    private boolean eligibleForExecution;
    private String message;
}
