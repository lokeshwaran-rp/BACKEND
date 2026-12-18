package com.example.taskmanagement.service;

import com.example.taskmanagement.dto.CreateTaskRequest;
import com.example.taskmanagement.dto.DependencyStatusResponse;
import com.example.taskmanagement.dto.ExecutionStatusResponse;
import com.example.taskmanagement.dto.TaskResponse;
import com.example.taskmanagement.dto.UserResponse;
import com.example.taskmanagement.enums.Role;
import com.example.taskmanagement.enums.TaskStatus;
import com.example.taskmanagement.exception.BadRequestException;
import com.example.taskmanagement.exception.ConflictException;
import com.example.taskmanagement.exception.DependencyNotCompletedException;
import com.example.taskmanagement.exception.InvalidIdException;
import com.example.taskmanagement.exception.ResourceNotFoundException;
import com.example.taskmanagement.exception.UnauthorizedAccessException;
import com.example.taskmanagement.model.Task;
import com.example.taskmanagement.model.User;
import com.example.taskmanagement.repository.TaskRepository;
import com.example.taskmanagement.repository.UserRepository;
import com.example.taskmanagement.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskService {

    private static final String DEPENDENCY_NOT_COMPLETED_MSG =
            "Cannot execute this task. Complete the dependent task first.";

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;

    public TaskResponse createTask(CreateTaskRequest request, UserPrincipal creator) {
        String executorId = request.getAssignedExecutorId().trim();
        validateObjectId(executorId, "assignedExecutorId");

        User executor = userRepository.findById(executorId)
                .orElseThrow(() -> new ResourceNotFoundException("Executor user not found with id: " + executorId));

        if (executor.getRole() != Role.EXECUTOR) {
            throw new BadRequestException("Assigned user must have the EXECUTOR role");
        }

        String dependencyId = normalizeOptionalId(request.getDependencyTaskId());
        if (dependencyId != null) {
            validateObjectId(dependencyId, "dependencyTaskId");
            validateNoCycleFromDependency(dependencyId);
        }

        Task task = Task.builder()
                .title(request.getTitle().trim())
                .description(request.getDescription() != null ? request.getDescription().trim() : null)
                .dependencyTaskId(dependencyId)
                .assignedExecutorId(executor.getId())
                .createdBy(creator.getId())
                .status(TaskStatus.PENDING)
                .build();

        Task savedTask = taskRepository.save(task);
        return toTaskResponse(savedTask);
    }

    public List<TaskResponse> getTasksForCreator(UserPrincipal creator) {
        List<Task> tasks = taskRepository.findByCreatedByOrderByCreatedAtDesc(creator.getId());
        return mapTaskList(tasks);
    }

    public List<TaskResponse> getTasksForExecutor(UserPrincipal executor) {
        List<Task> tasks = taskRepository.findByAssignedExecutorIdOrderByCreatedAtDesc(executor.getId());
        return mapTaskList(tasks);
    }

    public List<UserResponse> getAvailableExecutors() {
        return userRepository.findByRoleOrderByNameAsc(Role.EXECUTOR).stream()
                .map(user -> new UserPrincipal(user).toUserResponse())
                .toList();
    }

    public TaskResponse getTaskById(String taskId, UserPrincipal currentUser) {
        Task task = findAuthorizedTask(taskId, currentUser);
        return toTaskResponse(task);
    }

    public DependencyStatusResponse getDependencyStatus(String taskId, UserPrincipal currentUser) {
        Task task = findAuthorizedTask(taskId, currentUser);

        if (task.getDependencyTaskId() == null) {
            return DependencyStatusResponse.builder()
                    .taskId(task.getId())
                    .taskTitle(task.getTitle())
                    .taskStatus(task.getStatus())
                    .hasDependency(false)
                    .dependencyCompleted(true)
                    .eligibleForExecution(task.getStatus() == TaskStatus.PENDING)
                    .message("Task has no dependency and is eligible for execution")
                    .build();
        }

        Task dependency = taskRepository.findById(task.getDependencyTaskId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Dependent task not found with id: " + task.getDependencyTaskId()));

        boolean dependencyDone = dependency.getStatus() == TaskStatus.COMPLETED;
        boolean eligible = task.getStatus() == TaskStatus.PENDING && dependencyDone;
        String message = dependencyDone
                ? "Dependent task is completed. This task is eligible for execution."
                : "Blocked: dependent task '" + dependency.getTitle() + "' is still PENDING.";

        return DependencyStatusResponse.builder()
                .taskId(task.getId())
                .taskTitle(task.getTitle())
                .taskStatus(task.getStatus())
                .hasDependency(true)
                .dependencyTaskId(dependency.getId())
                .dependencyTaskTitle(dependency.getTitle())
                .dependencyStatus(dependency.getStatus())
                .dependencyCompleted(dependencyDone)
                .eligibleForExecution(eligible)
                .message(message)
                .build();
    }

    public ExecutionStatusResponse getExecutionStatus(String taskId, UserPrincipal currentUser) {
        Task task = findAuthorizedTask(taskId, currentUser);
        Task dependency = task.getDependencyTaskId() != null
                ? taskRepository.findById(task.getDependencyTaskId()).orElse(null)
                : null;

        boolean dependencyDone = dependency == null || dependency.getStatus() == TaskStatus.COMPLETED;
        boolean eligible = task.getStatus() == TaskStatus.PENDING && dependencyDone;

        return ExecutionStatusResponse.builder()
                .taskId(task.getId())
                .taskTitle(task.getTitle())
                .status(task.getStatus())
                .dependencyTaskId(task.getDependencyTaskId())
                .dependencyStatus(dependency != null ? dependency.getStatus() : null)
                .eligibleForExecution(eligible)
                .assignedExecutorId(task.getAssignedExecutorId())
                .createdBy(task.getCreatedBy())
                .updatedAt(task.getUpdatedAt())
                .build();
    }

    public TaskResponse completeTask(String taskId, UserPrincipal executor) {
        validateObjectId(taskId, "taskId");

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found with id: " + taskId));

        if (!task.getAssignedExecutorId().equals(executor.getId())) {
            throw new UnauthorizedAccessException("You are not authorized to complete a task assigned to another executor.");
        }

        if (task.getStatus() == TaskStatus.COMPLETED) {
            throw new ConflictException("Task is already completed.");
        }

        verifyDependenciesCompletedInDatabase(task);

        Query query = new Query(Criteria.where("_id").is(task.getId())
                .and("assignedExecutorId").is(executor.getId())
                .and("status").is(TaskStatus.PENDING));

        Update update = new Update()
                .set("status", TaskStatus.COMPLETED)
                .set("updatedAt", Instant.now())
                .inc("version", 1);

        Task updated = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                Task.class
        );

        if (updated == null) {
            throw new ConflictException("Task is already completed or could not be updated concurrently.");
        }

        return toTaskResponse(updated);
    }

    private void verifyDependenciesCompletedInDatabase(Task task) {
        Set<String> visited = new HashSet<>();
        visited.add(task.getId());

        String currentDepId = task.getDependencyTaskId();
        while (currentDepId != null) {
            if (!visited.add(currentDepId)) {
                throw new ConflictException("Circular dependency detected in task chain.");
            }
            Task dependencyTask = taskRepository.findById(currentDepId)
                    .orElseThrow(() -> new ResourceNotFoundException("Dependent task not found."));

            if (dependencyTask.getStatus() != TaskStatus.COMPLETED) {
                throw new DependencyNotCompletedException(DEPENDENCY_NOT_COMPLETED_MSG);
            }
            currentDepId = dependencyTask.getDependencyTaskId();
        }
    }

    private void validateNoCycleFromDependency(String dependencyId) {
        Set<String> visited = new HashSet<>();
        String currentId = dependencyId;

        while (currentId != null) {
            if (!visited.add(currentId)) {
                throw new ConflictException("Circular dependency detected in dependency chain.");
            }
            String lookupId = currentId;
            Task depTask = taskRepository.findById(lookupId)
                    .orElseThrow(() -> new ResourceNotFoundException("Dependency task not found with id: " + lookupId));
            currentId = depTask.getDependencyTaskId();
        }
    }

    private Task findAuthorizedTask(String taskId, UserPrincipal currentUser) {
        validateObjectId(taskId, "taskId");

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found with id: " + taskId));

        boolean isCreator = task.getCreatedBy().equals(currentUser.getId());
        boolean isAssignedExecutor = task.getAssignedExecutorId().equals(currentUser.getId());

        if (!isCreator && !isAssignedExecutor) {
            throw new UnauthorizedAccessException("You are not authorized to access this task.");
        }
        return task;
    }

    private void validateObjectId(String id, String fieldName) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new InvalidIdException("Invalid MongoDB ID format for " + fieldName + ": " + id);
        }
    }

    private String normalizeOptionalId(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return id.trim();
    }

    private List<TaskResponse> mapTaskList(List<Task> tasks) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        Set<String> depIds = tasks.stream()
                .map(Task::getDependencyTaskId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());

        Map<String, Task> depMap = depIds.isEmpty()
                ? Map.of()
                : taskRepository.findAllById(depIds).stream()
                        .collect(Collectors.toMap(Task::getId, Function.identity()));

        Set<String> userIds = new HashSet<>();
        for (Task t : tasks) {
            if (t.getAssignedExecutorId() != null) userIds.add(t.getAssignedExecutorId());
            if (t.getCreatedBy() != null) userIds.add(t.getCreatedBy());
        }
        Map<String, User> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return tasks.stream()
                .map(task -> buildTaskResponse(task, depMap.get(task.getDependencyTaskId()), userMap))
                .toList();
    }

    private TaskResponse toTaskResponse(Task task) {
        Task dependency = task.getDependencyTaskId() != null
                ? taskRepository.findById(task.getDependencyTaskId()).orElse(null)
                : null;

        Set<String> userIds = new HashSet<>();
        if (task.getAssignedExecutorId() != null) userIds.add(task.getAssignedExecutorId());
        if (task.getCreatedBy() != null) userIds.add(task.getCreatedBy());
        Map<String, User> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return buildTaskResponse(task, dependency, userMap);
    }

    private TaskResponse buildTaskResponse(Task task, Task dependency, Map<String, User> userMap) {
        boolean dependencyCompleted = dependency == null || dependency.getStatus() == TaskStatus.COMPLETED;
        boolean eligible = task.getStatus() == TaskStatus.PENDING && dependencyCompleted;
        User executor = userMap.get(task.getAssignedExecutorId());
        User creator = userMap.get(task.getCreatedBy());

        return TaskResponse.builder()
                .id(task.getId())
                .title(task.getTitle())
                .description(task.getDescription())
                .dependencyTaskId(task.getDependencyTaskId())
                .dependencyTaskTitle(dependency != null ? dependency.getTitle() : null)
                .dependencyStatus(dependency != null ? dependency.getStatus() : null)
                .assignedExecutorId(task.getAssignedExecutorId())
                .assignedExecutorName(executor != null ? executor.getName() : null)
                .createdBy(task.getCreatedBy())
                .createdByName(creator != null ? creator.getName() : null)
                .status(task.getStatus())
                .eligibleForExecution(eligible)
                .createdAt(task.getCreatedAt())
                .updatedAt(task.getUpdatedAt())
                .build();
    }
}
