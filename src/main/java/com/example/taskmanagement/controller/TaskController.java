package com.example.taskmanagement.controller;

import com.example.taskmanagement.dto.ApiResponse;
import com.example.taskmanagement.dto.CreateTaskRequest;
import com.example.taskmanagement.dto.DependencyStatusResponse;
import com.example.taskmanagement.dto.ExecutionStatusResponse;
import com.example.taskmanagement.dto.TaskResponse;
import com.example.taskmanagement.dto.UserResponse;
import com.example.taskmanagement.security.UserPrincipal;
import com.example.taskmanagement.service.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
@Tag(name = "Tasks", description = "Dependency-based task creation, inspection, and execution APIs")
public class TaskController {

    private final TaskService taskService;

    @PostMapping
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Create a new task with an optional dependency task (CREATOR only)")
    public ResponseEntity<ApiResponse<TaskResponse>> createTask(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        TaskResponse created = taskService.createTask(request, principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Task created successfully", created));
    }

    @GetMapping
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Get all tasks created by the authenticated CREATOR")
    public ResponseEntity<ApiResponse<List<TaskResponse>>> getCreatedTasks(
            @AuthenticationPrincipal UserPrincipal principal) {
        List<TaskResponse> tasks = taskService.getTasksForCreator(principal);
        return ResponseEntity.ok(ApiResponse.ok("Created tasks retrieved successfully", tasks));
    }

    @GetMapping("/my-tasks")
    @PreAuthorize("hasRole('EXECUTOR')")
    @Operation(summary = "Get all tasks assigned to the authenticated EXECUTOR")
    public ResponseEntity<ApiResponse<List<TaskResponse>>> getMyTasks(
            @AuthenticationPrincipal UserPrincipal principal) {
        List<TaskResponse> tasks = taskService.getTasksForExecutor(principal);
        return ResponseEntity.ok(ApiResponse.ok("Assigned tasks retrieved successfully", tasks));
    }

    @GetMapping("/executors")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "List registered EXECUTOR users for task assignment (CREATOR only)")
    public ResponseEntity<ApiResponse<List<UserResponse>>> getExecutors() {
        List<UserResponse> executors = taskService.getAvailableExecutors();
        return ResponseEntity.ok(ApiResponse.ok("Executors retrieved successfully", executors));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('CREATOR', 'EXECUTOR')")
    @Operation(summary = "Get details of a specific task (creator or assigned executor)")
    public ResponseEntity<ApiResponse<TaskResponse>> getTaskById(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        TaskResponse task = taskService.getTaskById(id, principal);
        return ResponseEntity.ok(ApiResponse.ok("Task retrieved successfully", task));
    }

    @GetMapping("/{id}/dependency-status")
    @PreAuthorize("hasAnyRole('CREATOR', 'EXECUTOR')")
    @Operation(summary = "Get dependency completion status for a specific task")
    public ResponseEntity<ApiResponse<DependencyStatusResponse>> getDependencyStatus(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        DependencyStatusResponse status = taskService.getDependencyStatus(id, principal);
        return ResponseEntity.ok(ApiResponse.ok("Dependency status retrieved successfully", status));
    }

    @PutMapping("/{id}/complete")
    @PreAuthorize("hasRole('EXECUTOR')")
    @Operation(summary = "Complete an assigned task after verifying dependency completion in MongoDB (EXECUTOR only)")
    public ResponseEntity<ApiResponse<TaskResponse>> completeTask(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        TaskResponse completed = taskService.completeTask(id, principal);
        return ResponseEntity.ok(ApiResponse.ok("Task completed successfully", completed));
    }

    @GetMapping("/{id}/execution-status")
    @PreAuthorize("hasAnyRole('CREATOR', 'EXECUTOR')")
    @Operation(summary = "Get current execution status and eligibility for a specific task")
    public ResponseEntity<ApiResponse<ExecutionStatusResponse>> getExecutionStatus(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        ExecutionStatusResponse status = taskService.getExecutionStatus(id, principal);
        return ResponseEntity.ok(ApiResponse.ok("Execution status retrieved successfully", status));
    }
}
