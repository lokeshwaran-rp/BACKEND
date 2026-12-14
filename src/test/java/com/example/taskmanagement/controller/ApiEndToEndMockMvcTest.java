package com.example.taskmanagement.controller;

import com.example.taskmanagement.config.MongoConfig;
import com.example.taskmanagement.config.SecurityConfig;
import com.example.taskmanagement.dto.CreateTaskRequest;
import com.example.taskmanagement.dto.LoginRequest;
import com.example.taskmanagement.dto.RegisterRequest;
import com.example.taskmanagement.enums.Role;
import com.example.taskmanagement.enums.TaskStatus;
import com.example.taskmanagement.exception.GlobalExceptionHandler;
import com.example.taskmanagement.model.Task;
import com.example.taskmanagement.model.User;
import com.example.taskmanagement.repository.TaskRepository;
import com.example.taskmanagement.repository.UserRepository;
import com.example.taskmanagement.security.CustomAccessDeniedHandler;
import com.example.taskmanagement.security.CustomUserDetailsService;
import com.example.taskmanagement.security.JwtAuthenticationEntryPoint;
import com.example.taskmanagement.security.JwtAuthenticationFilter;
import com.example.taskmanagement.security.JwtService;
import com.example.taskmanagement.service.AuthService;
import com.example.taskmanagement.service.TaskService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {AuthController.class, TaskController.class, HealthController.class},
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = MongoConfig.class)
)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        JwtAuthenticationEntryPoint.class,
        CustomAccessDeniedHandler.class,
        CustomUserDetailsService.class,
        AuthService.class,
        TaskService.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "jwt.secret=test-jwt-secret-key-at-least-32-characters-long-123456",
        "jwt.expiration=3600000"
})
class ApiEndToEndMockMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private TaskRepository taskRepository;

    @MockitoBean
    private MongoTemplate mongoTemplate;

    private final Map<String, User> userStore = new ConcurrentHashMap<>();
    private final Map<String, Task> taskStore = new ConcurrentHashMap<>();

    private static final String CREATOR_ID = "65f000000000000000000001";
    private static final String EXECUTOR_ID = "65f000000000000000000002";
    private static final String OTHER_EXECUTOR_ID = "65f000000000000000000003";
    private static final String TASK_A_ID = "65f000000000000000000101";
    private static final String TASK_B_ID = "65f000000000000000000102";

    @BeforeEach
    void setUpStoreMocks() {
        userStore.clear();
        taskStore.clear();

        when(userRepository.existsByEmail(any())).thenAnswer(inv -> {
            String email = inv.getArgument(0);
            return userStore.values().stream().anyMatch(u -> u.getEmail().equalsIgnoreCase(email));
        });
        when(userRepository.findByEmail(any())).thenAnswer(inv -> {
            String email = inv.getArgument(0);
            return userStore.values().stream().filter(u -> u.getEmail().equalsIgnoreCase(email)).findFirst();
        });
        when(userRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(userStore.get(inv.<String>getArgument(0))));
        when(userRepository.findAllById(any())).thenAnswer(inv -> {
            Iterable<String> ids = inv.getArgument(0);
            return userStore.values().stream().filter(u -> {
                for (String id : ids) {
                    if (u.getId().equals(id)) return true;
                }
                return false;
            }).toList();
        });
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                if (u.getRole() == Role.CREATOR) u.setId(CREATOR_ID);
                else if (u.getEmail().contains("other")) u.setId(OTHER_EXECUTOR_ID);
                else u.setId(EXECUTOR_ID);
            }
            if (u.getCreatedAt() == null) u.setCreatedAt(Instant.now());
            userStore.put(u.getId(), u);
            return u;
        });

        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(t.getDependencyTaskId() == null ? TASK_A_ID : TASK_B_ID);
            }
            Instant now = Instant.now();
            if (t.getCreatedAt() == null) t.setCreatedAt(now);
            t.setUpdatedAt(now);
            taskStore.put(t.getId(), t);
            return t;
        });
        when(taskRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(taskStore.get(inv.<String>getArgument(0))));
        when(taskRepository.findAllById(any())).thenAnswer(inv -> {
            Iterable<String> ids = inv.getArgument(0);
            return taskStore.values().stream().filter(t -> {
                for (String id : ids) {
                    if (t.getId().equals(id)) return true;
                }
                return false;
            }).toList();
        });
        when(taskRepository.findByCreatedByOrderByCreatedAtDesc(any())).thenAnswer(inv -> {
            String creatorId = inv.getArgument(0);
            return taskStore.values().stream().filter(t -> t.getCreatedBy().equals(creatorId)).toList();
        });
        when(taskRepository.findByAssignedExecutorIdOrderByCreatedAtDesc(any())).thenAnswer(inv -> {
            String execId = inv.getArgument(0);
            return taskStore.values().stream().filter(t -> t.getAssignedExecutorId().equals(execId)).toList();
        });

        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(Task.class)))
                .thenAnswer(inv -> {
                    Query q = inv.getArgument(0);
                    String id = String.valueOf(q.getQueryObject().get("_id"));
                    String executorId = String.valueOf(q.getQueryObject().get("assignedExecutorId"));
                    Task existing = taskStore.get(id);
                    if (existing != null
                            && existing.getAssignedExecutorId().equals(executorId)
                            && existing.getStatus() == TaskStatus.PENDING) {
                        existing.setStatus(TaskStatus.COMPLETED);
                        existing.setUpdatedAt(Instant.now());
                        return existing;
                    }
                    return null;
                });
    }

    @Test
    void healthEndpoint_IsPublicAndReturnsUp() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.message").value("Dependency-Based Task Execution System backend is running"));
    }

    @Test
    void fullWorkflow_AuthRoleAccessAndDependencyEnforcement() throws Exception {
        // 1. Access protected endpoint without JWT -> 401
        mockMvc.perform(get("/api/tasks"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        // 2. Register CREATOR -> 201
        RegisterRequest creatorReg = new RegisterRequest("Creator One", "creator@test.com", "pass1234", Role.CREATOR);
        MvcResult creatorRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(creatorReg)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.password").doesNotExist())
                .andReturn();
        String creatorToken = objectMapper.readTree(creatorRes.getResponse().getContentAsString()).get("token").asText();

        // 3. Register EXECUTOR -> 201
        RegisterRequest execReg = new RegisterRequest("Executor One", "executor@test.com", "pass1234", Role.EXECUTOR);
        MvcResult execRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(execReg)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode execJson = objectMapper.readTree(execRes.getResponse().getContentAsString());
        String execId = execJson.get("user").get("id").asText();

        // Register second EXECUTOR to verify unauthorized execution rejection
        RegisterRequest otherExecReg = new RegisterRequest("Other Executor", "other@test.com", "pass1234", Role.EXECUTOR);
        MvcResult otherExecRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(otherExecReg)))
                .andExpect(status().isCreated())
                .andReturn();
        String otherExecToken = objectMapper.readTree(otherExecRes.getResponse().getContentAsString()).get("token").asText();

        // Duplicate email -> 409
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(creatorReg)))
                .andExpect(status().isConflict());

        // 4. Login with valid credentials
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("executor@test.com", "pass1234"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        String execToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asText();

        // Check /api/auth/me
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + creatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("creator@test.com"))
                .andExpect(jsonPath("$.data.password").doesNotExist());

        // Role check: EXECUTOR cannot create task -> 403
        CreateTaskRequest taskAReq = CreateTaskRequest.builder()
                .title("Task A: Setup DB")
                .description("Database setup")
                .assignedExecutorId(execId)
                .build();
        mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + execToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(taskAReq)))
                .andExpect(status().isForbidden());

        // 5. CREATOR creates Task A (no dependency) -> 201
        MvcResult taskARes = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(taskAReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();
        String taskAId = objectMapper.readTree(taskARes.getResponse().getContentAsString()).get("data").get("id").asText();

        // 6. CREATOR creates Task B depending on Task A -> 201
        CreateTaskRequest taskBReq = CreateTaskRequest.builder()
                .title("Task B: Build APIs")
                .description("Backend APIs")
                .dependencyTaskId(taskAId)
                .assignedExecutorId(execId)
                .build();
        MvcResult taskBRes = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(taskBReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.eligibleForExecution").value(false))
                .andReturn();
        String taskBId = objectMapper.readTree(taskBRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // Executor views assigned tasks
        mockMvc.perform(get("/api/tasks/my-tasks").header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // 7 & 8. Attempt to complete Task B before Task A -> 409 CONFLICT
        mockMvc.perform(put("/api/tasks/" + taskBId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Cannot execute this task. Complete the dependent task first."));

        // 12. Unauthorized executor cannot complete Task A -> 403 FORBIDDEN
        mockMvc.perform(put("/api/tasks/" + taskAId + "/complete")
                        .header("Authorization", "Bearer " + otherExecToken))
                .andExpect(status().isForbidden());

        // CREATOR cannot complete task -> 403 FORBIDDEN
        mockMvc.perform(put("/api/tasks/" + taskAId + "/complete")
                        .header("Authorization", "Bearer " + creatorToken))
                .andExpect(status().isForbidden());

        // 9. Complete Task A -> 200 OK
        mockMvc.perform(put("/api/tasks/" + taskAId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // Verify Task B dependency status is now eligible
        mockMvc.perform(get("/api/tasks/" + taskBId + "/dependency-status")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dependencyCompleted").value(true))
                .andExpect(jsonPath("$.data.eligibleForExecution").value(true));

        // 10. Complete Task B -> 200 OK
        mockMvc.perform(put("/api/tasks/" + taskBId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // 11. Verify execution status
        mockMvc.perform(get("/api/tasks/" + taskBId + "/execution-status")
                        .header("Authorization", "Bearer " + creatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.dependencyStatus").value("COMPLETED"));

        // Duplicate completion rejected -> 409
        mockMvc.perform(put("/api/tasks/" + taskBId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isConflict());

        assertThat(passwordEncoder.matches("pass1234", userStore.get(CREATOR_ID).getPassword())).isTrue();
    }
}
