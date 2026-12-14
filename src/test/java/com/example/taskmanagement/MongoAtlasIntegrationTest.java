package com.example.taskmanagement;

import com.example.taskmanagement.dto.CreateTaskRequest;
import com.example.taskmanagement.dto.LoginRequest;
import com.example.taskmanagement.dto.RegisterRequest;
import com.example.taskmanagement.enums.Role;
import com.example.taskmanagement.repository.TaskRepository;
import com.example.taskmanagement.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real MongoDB Atlas end-to-end integration test.
 * Runs automatically when MONGODB_URI is set in the environment.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "jwt.secret=${JWT_SECRET:integration-test-jwt-secret-key-at-least-32-chars}",
        "jwt.expiration=3600000"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class MongoAtlasIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TaskRepository taskRepository;

    private String creatorEmail;
    private String executorEmail;
    private String otherExecutorEmail;
    private String taskAId;
    private String taskBId;

    @AfterEach
    void cleanupTestDocuments() {
        if (taskBId != null) taskRepository.deleteById(taskBId);
        if (taskAId != null) taskRepository.deleteById(taskAId);
        if (creatorEmail != null) userRepository.findByEmail(creatorEmail).ifPresent(userRepository::delete);
        if (executorEmail != null) userRepository.findByEmail(executorEmail).ifPresent(userRepository::delete);
        if (otherExecutorEmail != null) userRepository.findByEmail(otherExecutorEmail).ifPresent(userRepository::delete);
    }

    @Test
    void mandatoryScenarios_WithRealMongoDbAtlas() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        creatorEmail = "it-creator-" + suffix + "@test.com";
        executorEmail = "it-exec-" + suffix + "@test.com";
        otherExecutorEmail = "it-other-" + suffix + "@test.com";

        // 1. Register CREATOR
        MvcResult cRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("IT Creator", creatorEmail, "StrongPass1!", Role.CREATOR))))
                .andExpect(status().isCreated())
                .andReturn();
        String creatorToken = objectMapper.readTree(cRes.getResponse().getContentAsString()).get("token").asText();

        // 2. Register EXECUTOR & secondary EXECUTOR
        MvcResult eRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("IT Executor", executorEmail, "StrongPass1!", Role.EXECUTOR))))
                .andExpect(status().isCreated())
                .andReturn();
        String executorId = objectMapper.readTree(eRes.getResponse().getContentAsString()).get("user").get("id").asText();

        MvcResult oeRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("IT Other", otherExecutorEmail, "StrongPass1!", Role.EXECUTOR))))
                .andExpect(status().isCreated())
                .andReturn();
        String otherToken = objectMapper.readTree(oeRes.getResponse().getContentAsString()).get("token").asText();

        // 3. Login with valid credentials
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(executorEmail, "StrongPass1!"))))
                .andExpect(status().isOk())
                .andReturn();
        String execToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asText();

        // 4. Protected API without JWT -> 401
        mockMvc.perform(get("/api/tasks")).andExpect(status().isUnauthorized());

        // 5. Create Task A without dependency
        MvcResult aRes = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                CreateTaskRequest.builder()
                                        .title("IT Task A")
                                        .description("DB setup")
                                        .assignedExecutorId(executorId)
                                        .build())))
                .andExpect(status().isCreated())
                .andReturn();
        taskAId = objectMapper.readTree(aRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // 6. Create Task B depending on Task A
        MvcResult bRes = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                CreateTaskRequest.builder()
                                        .title("IT Task B")
                                        .description("API dev")
                                        .dependencyTaskId(taskAId)
                                        .assignedExecutorId(executorId)
                                        .build())))
                .andExpect(status().isCreated())
                .andReturn();
        taskBId = objectMapper.readTree(bRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // 7 & 8. Complete Task B before Task A -> 409 CONFLICT
        mockMvc.perform(put("/api/tasks/" + taskBId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cannot execute this task. Complete the dependent task first."));

        // 12. Unauthorized executor rejected -> 403 FORBIDDEN
        mockMvc.perform(put("/api/tasks/" + taskAId + "/complete")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden());

        // 9. Complete Task A -> 200 OK
        mockMvc.perform(put("/api/tasks/" + taskAId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // 10. Complete Task B -> 200 OK
        mockMvc.perform(put("/api/tasks/" + taskBId + "/complete")
                        .header("Authorization", "Bearer " + execToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // 11. Verify updated task status from MongoDB
        MvcResult statusRes = mockMvc.perform(get("/api/tasks/" + taskBId + "/execution-status")
                        .header("Authorization", "Bearer " + creatorToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode statusJson = objectMapper.readTree(statusRes.getResponse().getContentAsString()).get("data");
        assertThat(statusJson.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(statusJson.get("dependencyStatus").asText()).isEqualTo("COMPLETED");
    }
}
