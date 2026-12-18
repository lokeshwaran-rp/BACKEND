# FSD-42: Dependency-Based Task Execution System (Backend)

A production-ready **Spring Boot 3 + MongoDB Atlas + JWT** backend for managing and executing tasks with strict database-backed dependency enforcement and role-based access control (`CREATOR` and `EXECUTOR`).

---

## Project Overview & Assignment Objective

In multi-step operational workflows, downstream tasks must not be executed before their prerequisite tasks are completed. This system implements **FSD-42: Dependency-Based Task Execution System**, ensuring that:

- Only authenticated users with the `CREATOR` role can create tasks, assign them to `EXECUTOR` users, and define optional task dependencies.
- Only the assigned `EXECUTOR` can mark a task as `COMPLETED`.
- Every task completion request validates the full dependency chain directly against **MongoDB** in the service layer and uses atomic conditional updates (`MongoTemplate.findAndModify`) to prevent race conditions and duplicate completion.
- Attempting to complete a task whose dependency is still `PENDING` is strictly rejected with **HTTP `409 Conflict`**.

---

## Key Features

- **JWT Authentication & Stateless Security**: Registration, login, BCrypt password hashing, signed HS256 JWT tokens, and custom JSON `401 Unauthorized` / `403 Forbidden` responses.
- **Role-Based Access Control (RBAC)**:
  - `CREATOR`: Create tasks with optional dependencies, assign executors, inspect created tasks, and monitor execution/dependency status.
  - `EXECUTOR`: View assigned tasks (`my-tasks`), inspect dependency eligibility, and execute/complete assigned tasks.
- **Database-Backed Dependency Enforcement**:
  - Service-layer validation against MongoDB on every execution attempt.
  - Circular dependency and self-dependency prevention.
  - Atomic `PENDING -> COMPLETED` state transition via MongoDB `findAndModify`.
- **Consistent Validation & Error Handling**: Bean Validation (`@Valid`), MongoDB ObjectId validation, duplicate email protection (`409 Conflict`), and structured `ApiErrorResponse` payloads.
- **OpenAPI / Swagger UI & Health Monitoring**: Interactive Swagger documentation at `/swagger-ui/index.html`, Spring Boot Actuator (`/actuator/health`), and `/api/health`.

---

## Technology Stack

| Layer | Technology |
| :--- | :--- |
| Language | Java 17 |
| Framework | Spring Boot 3.5.7 (Web, Security, Data MongoDB, Validation, Actuator) |
| Database | MongoDB Atlas |
| Authentication | JWT (`io.jsonwebtoken` / JJWT 0.12.6) + BCrypt |
| API Documentation | SpringDoc OpenAPI / Swagger UI (`2.8.14`) |
| Utilities | Lombok |
| Build Tool | Maven (`mvnw`) |
| Containerization | Docker (multi-stage Eclipse Temurin 17 build) |

---

## Backend Architecture

```text
src/main/java/com/example/taskmanagement/
├── config/          # SecurityConfig, MongoConfig, OpenApiConfig
├── controller/      # AuthController, TaskController, HealthController
├── dto/             # Request & response DTOs (no password exposure)
├── enums/           # Role (CREATOR, EXECUTOR), TaskStatus (PENDING, COMPLETED)
├── exception/       # Custom exceptions & GlobalExceptionHandler
├── model/           # MongoDB @Document entities (User, Task)
├── repository/      # Spring Data MongoRepository interfaces
├── security/        # JwtService, JwtAuthenticationFilter, UserPrincipal, handlers
├── service/         # AuthService, TaskService (dependency & concurrency logic)
└── TaskManagementApplication.java
```

---

## User Roles & Permissions

| Capability | `CREATOR` | `EXECUTOR` |
| :--- | :---: | :---: |
| Register & Login | Yes | Yes |
| View Own Profile (`/api/auth/me`) | Yes | Yes |
| Create Tasks (`/api/tasks`) | Yes | No (`403`) |
| View Created Tasks (`GET /api/tasks`) | Yes | No (`403`) |
| View Assigned Tasks (`GET /api/tasks/my-tasks`) | No (`403`) | Yes |
| View Task / Dependency / Execution Status | Owner only | Assigned executor only |
| Complete Task (`PUT /api/tasks/{id}/complete`) | No (`403`) | Assigned executor only |

---

## Authentication Workflow

1. Client registers via `POST /api/auth/register` with `name`, `email`, `password`, and `role` (`CREATOR` or `EXECUTOR`).
2. `AuthService` normalizes the email, checks uniqueness, hashes the password using `BCryptPasswordEncoder`, persists the user in MongoDB `users`, and returns a signed JWT.
3. Returning users authenticate via `POST /api/auth/login`.
4. Protected endpoints require `Authorization: Bearer <token>`. `JwtAuthenticationFilter` validates the signature and expiration and populates Spring Security's `SecurityContext`.

---

## Dependency Execution Workflow

1. A `CREATOR` creates **Task A** (`dependencyTaskId: null`, status `PENDING`).
2. A `CREATOR` creates **Task B** (`dependencyTaskId: <taskA.id>`, status `PENDING`).
3. If the `EXECUTOR` calls `PUT /api/tasks/{taskBId}/complete` while Task A is `PENDING`:
   - `TaskService.completeTask` fetches Task B and walks its dependency chain from MongoDB.
   - Because Task A's status is `PENDING`, it throws `DependencyNotCompletedException`, returning **HTTP `409 Conflict`**:
     ```json
     {
       "success": false,
       "message": "Cannot execute this task. Complete the dependent task first."
     }
     ```
4. Once the `EXECUTOR` completes Task A (`PUT /api/tasks/{taskAId}/complete`), MongoDB atomically updates Task A to `COMPLETED`.
5. Task B becomes eligible (`eligibleForExecution: true`), and `PUT /api/tasks/{taskBId}/complete` succeeds (`200 OK`).

---

## MongoDB Database Schema

### `users` Collection
| Field | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `_id` | `ObjectId` / `String` | Primary key |
| `name` | `String` | Required |
| `email` | `String` | Unique index (`@Indexed(unique = true)`), lowercase |
| `password` | `String` | BCrypt hash (`@JsonIgnore`) |
| `role` | `Role` | `CREATOR` or `EXECUTOR` |
| `createdAt` | `Instant` | Auto-populated via Mongo auditing |

### `tasks` Collection
| Field | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `_id` | `ObjectId` / `String` | Primary key |
| `title` | `String` | Required |
| `description` | `String` | Optional |
| `dependencyTaskId` | `String` | Indexed, optional reference to prerequisite `Task` |
| `assignedExecutorId` | `String` | Indexed, reference to `User` (`EXECUTOR`) |
| `createdBy` | `String` | Indexed, reference to `User` (`CREATOR`) |
| `status` | `TaskStatus` | `PENDING` or `COMPLETED` |
| `createdAt` | `Instant` | Auto-populated |
| `updatedAt` | `Instant` | Auto-updated |
| `version` | `Long` | Optimistic locking / concurrency version |

---

## API Endpoint Documentation

### Health
- `GET /api/health` *(Public)* — Service health check.
- `GET /actuator/health` *(Public)* — Spring Boot Actuator health endpoint.

### Authentication
- `POST /api/auth/register` *(Public)* — Register a `CREATOR` or `EXECUTOR`.
- `POST /api/auth/login` *(Public)* — Login and obtain JWT token.
- `GET /api/auth/me` *(Authenticated)* — Get current logged-in user profile.

### Task Management & Execution
- `POST /api/tasks` *(`CREATOR`)* — Create a task with optional dependency.
- `GET /api/tasks` *(`CREATOR`)* — List tasks created by the current creator.
- `GET /api/tasks/executors` *(`CREATOR`)* — List registered `EXECUTOR` users for task assignment.
- `GET /api/tasks/my-tasks` *(`EXECUTOR`)* — List tasks assigned to the current executor.
- `GET /api/tasks/{id}` *(`CREATOR` or assigned `EXECUTOR`)* — Get task details.
- `GET /api/tasks/{id}/dependency-status` *(`CREATOR` or assigned `EXECUTOR`)* — Get dependency completion & eligibility status.
- `PUT /api/tasks/{id}/complete` *(Assigned `EXECUTOR`)* — Complete a task if all dependencies are `COMPLETED`.
- `GET /api/tasks/{id}/execution-status` *(`CREATOR` or assigned `EXECUTOR`)* — Get live execution status from MongoDB.

### Sample Requests & Responses

**Register (`POST /api/auth/register`)**
```json
{
  "name": "Alice Creator",
  "email": "alice@example.com",
  "password": "StrongPassword123",
  "role": "CREATOR"
}
```

**Create Dependent Task (`POST /api/tasks`)**
```json
{
  "title": "Develop Backend APIs",
  "description": "Implement REST endpoints and JWT security",
  "dependencyTaskId": "65f000000000000000000101",
  "assignedExecutorId": "65f000000000000000000002"
}
```

**Blocked Execution Response (`PUT /api/tasks/{id}/complete` -> `409 Conflict`)**
```json
{
  "success": false,
  "message": "Cannot execute this task. Complete the dependent task first.",
  "status": 409,
  "error": "Conflict",
  "path": "/api/tasks/65f000000000000000000102/complete",
  "timestamp": "2026-12-14T18:30:00Z"
}
```

---

## Environment Variable Configuration

Copy `.env.example` to `.env` (never commit `.env`):

```env
MONGODB_URI=mongodb+srv://<username>:<password>@<cluster-url>/task_execution_db?retryWrites=true&w=majority
JWT_SECRET=replace-with-a-strong-256-bit-secret-key-at-least-32-chars
JWT_EXPIRATION=86400000
PORT=8080
```

---

## Local Installation & Running

### Prerequisites
- Java 17+
- MongoDB Atlas connection string

### Run Locally
```bash
git clone https://github.com/lokeshwaran-rp/BACKEND.git
cd BACKEND

# Set environment variables (PowerShell example)
$env:MONGODB_URI="mongodb+srv://<user>:<password>@<cluster>/task_execution_db?retryWrites=true&w=majority"
$env:JWT_SECRET="your-super-secret-jwt-key-minimum-32-characters"
$env:JWT_EXPIRATION="86400000"
$env:PORT="8080"

./mvnw spring-boot:run
```

### Run Automated Tests
```bash
./mvnw test
```
To include the live MongoDB Atlas integration test (`MongoAtlasIntegrationTest`), export `MONGODB_URI` and `JWT_SECRET` before running `./mvnw test`.

### Swagger UI
Open: `http://localhost:8080/swagger-ui/index.html`

---

## Deployment Instructions (Render)

1. Push this repository to GitHub (`https://github.com/lokeshwaran-rp/BACKEND`).
2. On [Render](https://render.com), create a **New Web Service** (or **Blueprint** using `render.yaml`) connected to `lokeshwaran-rp/BACKEND`.
3. Choose **Docker** runtime (uses the included multi-stage `Dockerfile`).
4. Set Health Check Path to `/api/health`.
5. Configure environment variables in Render Dashboard:
   - `MONGODB_URI`
   - `JWT_SECRET`
   - `JWT_EXPIRATION=86400000`
   - `PORT=8080`
6. Deploy and verify `GET https://<your-render-service>.onrender.com/api/health`.

---

## Links

- **GitHub Repository (Backend)**: https://github.com/lokeshwaran-rp/BACKEND
- **GitHub Repository (Frontend)**: https://github.com/lokeshwaran-rp/Frontend
- **Live Backend URL**: https://dependency-task-execution-backend.onrender.com
- **Live Health Check URL**: https://dependency-task-execution-backend.onrender.com/api/health
- **Live Swagger UI**: https://dependency-task-execution-backend.onrender.com/swagger-ui/index.html
- **Live Frontend URL**: https://fsd42-task-execution-frontend.vercel.app
