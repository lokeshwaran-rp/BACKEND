package com.example.taskmanagement.service;

import com.example.taskmanagement.dto.CreateTaskRequest;
import com.example.taskmanagement.dto.DependencyStatusResponse;
import com.example.taskmanagement.dto.ExecutionStatusResponse;
import com.example.taskmanagement.dto.TaskResponse;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskServiceTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @InjectMocks
    private TaskService taskService;

    private static final String CREATOR_ID = "65f000000000000000000001";
    private static final String EXECUTOR_ID = "65f000000000000000000002";
    private static final String OTHER_EXECUTOR_ID = "65f000000000000000000003";
    private static final String TASK_A_ID = "65f000000000000000000010";
    private static final String TASK_B_ID = "65f000000000000000000011";

    private User creatorUser;
    private User executorUser;
    private UserPrincipal creatorPrincipal;
    private UserPrincipal executorPrincipal;
    private UserPrincipal otherExecutorPrincipal;

    @BeforeEach
    void setUp() {
        creatorUser = User.builder()
                .id(CREATOR_ID)
                .name("Alice Creator")
                .email("creator@example.com")
                .password("hashed")
                .role(Role.CREATOR)
                .createdAt(Instant.now())
                .build();

        executorUser = User.builder()
                .id(EXECUTOR_ID)
                .name("Bob Executor")
                .email("executor@example.com")
                .password("hashed")
                .role(Role.EXECUTOR)
                .createdAt(Instant.now())
                .build();

        User otherExecutor = User.builder()
                .id(OTHER_EXECUTOR_ID)
                .name("Charlie Executor")
                .email("charlie@example.com")
                .password("hashed")
                .role(Role.EXECUTOR)
                .createdAt(Instant.now())
                .build();

        creatorPrincipal = new UserPrincipal(creatorUser);
        executorPrincipal = new UserPrincipal(executorUser);
        otherExecutorPrincipal = new UserPrincipal(otherExecutor);
    }

    @Test
    void createTask_WithoutDependency_Succeeds() {
        CreateTaskRequest request = CreateTaskRequest.builder()
                .title("Complete database setup")
                .description("Provision MongoDB Atlas")
                .assignedExecutorId(EXECUTOR_ID)
                .build();

        Task savedTask = Task.builder()
                .id(TASK_A_ID)
                .title("Complete database setup")
                .description("Provision MongoDB Atlas")
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .status(TaskStatus.PENDING)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(userRepository.findById(EXECUTOR_ID)).thenReturn(Optional.of(executorUser));
        when(taskRepository.save(any(Task.class))).thenReturn(savedTask);
        when(userRepository.findAllById(any())).thenReturn(List.of(executorUser, creatorUser));

        TaskResponse response = taskService.createTask(request, creatorPrincipal);

        assertThat(response.getId()).isEqualTo(TASK_A_ID);
        assertThat(response.getStatus()).isEqualTo(TaskStatus.PENDING);
        assertThat(response.isEligibleForExecution()).isTrue();
        assertThat(response.getAssignedExecutorId()).isEqualTo(EXECUTOR_ID);
    }

    @Test
    void createTask_WithCreatorAsExecutor_ThrowsBadRequest() {
        CreateTaskRequest request = CreateTaskRequest.builder()
                .title("Invalid assignment")
                .assignedExecutorId(CREATOR_ID)
                .build();

        when(userRepository.findById(CREATOR_ID)).thenReturn(Optional.of(creatorUser));

        assertThatThrownBy(() -> taskService.createTask(request, creatorPrincipal))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXECUTOR");
    }

    @Test
    void createTask_WithInvalidDependencyIdFormat_ThrowsInvalidIdException() {
        CreateTaskRequest request = CreateTaskRequest.builder()
                .title("Task B")
                .dependencyTaskId("not-an-object-id")
                .assignedExecutorId(EXECUTOR_ID)
                .build();

        when(userRepository.findById(EXECUTOR_ID)).thenReturn(Optional.of(executorUser));

        assertThatThrownBy(() -> taskService.createTask(request, creatorPrincipal))
                .isInstanceOf(InvalidIdException.class);
    }

    @Test
    void createTask_WithMissingDependency_ThrowsResourceNotFound() {
        CreateTaskRequest request = CreateTaskRequest.builder()
                .title("Task B")
                .dependencyTaskId(TASK_A_ID)
                .assignedExecutorId(EXECUTOR_ID)
                .build();

        when(userRepository.findById(EXECUTOR_ID)).thenReturn(Optional.of(executorUser));
        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.createTask(request, creatorPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void completeTask_WhenDependencyPending_ThrowsDependencyNotCompletedException() {
        Task taskA = Task.builder()
                .id(TASK_A_ID)
                .title("Task A")
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        Task taskB = Task.builder()
                .id(TASK_B_ID)
                .title("Task B")
                .dependencyTaskId(TASK_A_ID)
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        when(taskRepository.findById(TASK_B_ID)).thenReturn(Optional.of(taskB));
        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(taskA));

        assertThatThrownBy(() -> taskService.completeTask(TASK_B_ID, executorPrincipal))
                .isInstanceOf(DependencyNotCompletedException.class)
                .hasMessage("Cannot execute this task. Complete the dependent task first.");

        verify(mongoTemplate, never()).findAndModify(any(), any(), any(), eq(Task.class));
    }

    @Test
    void completeTask_WhenDependencyCompleted_Succeeds() {
        Task taskA = Task.builder()
                .id(TASK_A_ID)
                .title("Task A")
                .status(TaskStatus.COMPLETED)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        Task taskB = Task.builder()
                .id(TASK_B_ID)
                .title("Task B")
                .dependencyTaskId(TASK_A_ID)
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        Task completedB = Task.builder()
                .id(TASK_B_ID)
                .title("Task B")
                .dependencyTaskId(TASK_A_ID)
                .status(TaskStatus.COMPLETED)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .updatedAt(Instant.now())
                .build();

        when(taskRepository.findById(TASK_B_ID)).thenReturn(Optional.of(taskB));
        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(taskA));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(Task.class)))
                .thenReturn(completedB);
        when(userRepository.findAllById(any())).thenReturn(List.of(executorUser, creatorUser));

        TaskResponse response = taskService.completeTask(TASK_B_ID, executorPrincipal);

        assertThat(response.getStatus()).isEqualTo(TaskStatus.COMPLETED);
        assertThat(response.isEligibleForExecution()).isFalse();
    }

    @Test
    void completeTask_WhenSelfDependent_ThrowsConflictException() {
        Task selfDependentTask = Task.builder()
                .id(TASK_A_ID)
                .title("Self Loop")
                .dependencyTaskId(TASK_A_ID)
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(selfDependentTask));

        assertThatThrownBy(() -> taskService.completeTask(TASK_A_ID, executorPrincipal))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Circular dependency");
    }

    @Test
    void completeTask_ByUnauthorizedExecutor_ThrowsUnauthorizedAccessException() {
        Task taskA = Task.builder()
                .id(TASK_A_ID)
                .title("Task A")
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(taskA));

        assertThatThrownBy(() -> taskService.completeTask(TASK_A_ID, otherExecutorPrincipal))
                .isInstanceOf(UnauthorizedAccessException.class);
    }

    @Test
    void completeTask_WhenAlreadyCompleted_ThrowsConflictException() {
        Task taskA = Task.builder()
                .id(TASK_A_ID)
                .title("Task A")
                .status(TaskStatus.COMPLETED)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(taskA));

        assertThatThrownBy(() -> taskService.completeTask(TASK_A_ID, executorPrincipal))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Task is already completed.");
    }

    @Test
    void getDependencyStatus_And_ExecutionStatus_ReflectDatabaseState() {
        Task taskA = Task.builder()
                .id(TASK_A_ID)
                .title("Task A")
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        Task taskB = Task.builder()
                .id(TASK_B_ID)
                .title("Task B")
                .dependencyTaskId(TASK_A_ID)
                .status(TaskStatus.PENDING)
                .assignedExecutorId(EXECUTOR_ID)
                .createdBy(CREATOR_ID)
                .build();

        when(taskRepository.findById(TASK_B_ID)).thenReturn(Optional.of(taskB));
        when(taskRepository.findById(TASK_A_ID)).thenReturn(Optional.of(taskA));

        DependencyStatusResponse depStatus = taskService.getDependencyStatus(TASK_B_ID, executorPrincipal);
        ExecutionStatusResponse execStatus = taskService.getExecutionStatus(TASK_B_ID, creatorPrincipal);

        assertThat(depStatus.isHasDependency()).isTrue();
        assertThat(depStatus.isDependencyCompleted()).isFalse();
        assertThat(depStatus.isEligibleForExecution()).isFalse();
        assertThat(execStatus.getDependencyStatus()).isEqualTo(TaskStatus.PENDING);
        assertThat(execStatus.isEligibleForExecution()).isFalse();
    }
}
