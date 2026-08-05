# Flownode — Final Definitive Implementation Plan
## 100% Free Stack · Zero Credit Card · Zero Paid Services

---

## Product Vision (Unchanged)

> **Flownode = The Reliable Execution Runtime for AI Agents and Automated Systems**  
> Positioned as an API-first developer platform (like Stripe/Temporal).  
> Frontend = Landing page + Docs + Interactive Playground. Not a heavy dashboard.

---

## 🆓 Complete Free Tech Stack Audit

Every single tool, service, and dependency audited. Nothing requires a credit card.

| Category | What Was Planned | ✅ Free Replacement | Why |
|---|---|---|---|
| **LLM / AI** | OpenAI GPT-4 API | **Ollama + Llama 3.2** | 100% local, no API key, no account |
| **Spring AI Provider** | `spring-ai-openai` | **`spring-ai-ollama`** | Same Spring AI abstraction, free |
| **Database (Dev)** | PostgreSQL external | **H2 embedded** | Zero setup, in-process, no server |
| **Database (Prod)** | Cloud SQL / RDS | **Render PostgreSQL Free** | 90-day free, no credit card |
| **Backend Hosting** | Heroku / Railway | **Render.com Free Tier** | No credit card, free web service |
| **Frontend Hosting** | Vercel Pro | **Vercel Free (Hobby)** | No credit card, unlimited Next.js |
| **Containerization** | Docker Pro | **Docker Desktop (free)** | Free for personal/dev use |
| **Monitoring** | Datadog / New Relic | **Spring Actuator** | Built-in, zero cost |
| **API Docs** | SwaggerHub | **SpringDoc (self-hosted)** | Auto-generated, runs on your server |
| **JSON editor** | Monaco Cloud | **`@monaco-editor/react`** | npm package, Apache 2.0 license |
| **DAG Renderer** | Proprietary | **React Flow (MIT)** | Open source, free |
| **UI Components** | MUI Pro | **shadcn/ui** | Copy-paste components, free |
| **Fonts** | Paid fonts | **Google Fonts (Inter)** | Free |
| **Icons** | Paid icon sets | **Lucide React** | MIT license, free |
| **Version Control** | GitHub Pro | **GitHub Free** | Free public/private repos |

> [!NOTE]
> **Ollama** runs LLMs on your own machine (or server). No API key, no account, no signup.  
> It supports Llama 3.2, Mistral, Gemma 2, Phi-3, and 100+ other models — all free.

---

## Free Stack Architecture

```mermaid
flowchart TD
    subgraph DEV["💻 Your Machine (Development)"]
        D1["Spring Boot Backend\n(localhost:8080)"]
        D2["Next.js Frontend\n(localhost:3000)"]
        D3["H2 Database\n(in-memory, embedded)"]
        D4["Ollama\n(localhost:11434)\nLlama 3.2 / Mistral"]
    end

    subgraph PROD["☁️ Production (All Free)"]
        P1["Render.com\nSpring Boot JAR\n(free web service)"]
        P2["Vercel\nNext.js Frontend\n(free hobby plan)"]
        P3["Render PostgreSQL\n(free 90 days)"]
        P4["Ollama on Render\n(bundled in Docker)"]
    end

    DEV -->|git push| PROD
```

---

## The 8-Phase Execution Plan

```
Phase 1 ⚡  Foundation Fix          (1 day)   ← START HERE
Phase 2 🌐  HTTP API Layer          (2 days)
Phase 3 🗄️  JPA Persistence         (1 day)
Phase 4 📡  SSE Real-time           (1 day)
Phase 5 🤖  AI Agent Runtime        (2 days)
Phase 6 🔒  API Key Security        (1 day)
Phase 7 📖  OpenAPI Spec            (0.5 day)
Phase 8 🖥️  Developer Frontend      (3 days)
─────────────────────────────────────────────
Total:                             ~11.5 days
```

---

## Phase 1 — Foundation Fix
**Goal: App compiles and Spring Boot starts**

### [MODIFY] [pom.xml](file:///d:/Projects/Flownode/backend/pom.xml)

**Remove** the broken `spring-boot-starter-webmvc` / `spring-boot-starter-validation-test` entries.  
**Replace with** the correct, compile-ready dependency set:

```xml
<!-- Web -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-web</artifactId>
</dependency>

<!-- Validation -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-validation</artifactId>
</dependency>

<!-- Persistence (JPA + H2) -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-data-jpa</artifactId>
</dependency>
<dependency>
  <groupId>com.h2database</groupId>
  <artifactId>h2</artifactId>
  <scope>runtime</scope>
</dependency>

<!-- Actuator (free health + metrics) -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>

<!-- Spring AI — Ollama (FREE, local, no API key) -->
<dependency>
  <groupId>org.springframework.ai</groupId>
  <artifactId>spring-ai-ollama-spring-boot-starter</artifactId>
  <version>1.0.0</version>
</dependency>

<!-- Jackson for JSON serialization -->
<dependency>
  <groupId>com.fasterxml.jackson.core</groupId>
  <artifactId>jackson-databind</artifactId>
</dependency>

<!-- Lombok -->
<dependency>
  <groupId>org.projectlombok</groupId>
  <artifactId>lombok</artifactId>
  <optional>true</optional>
</dependency>

<!-- Test -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-test</artifactId>
  <scope>test</scope>
</dependency>
```

---

### [NEW] `api/dto/WorkflowDto.java`
Fixes the compile error. Contains:
```
WorkflowRequest        name, id, startNodeId, failurePolicy, nodes[], transitions[]
NodeRequest            id, type, actionName, conditionKey, delayMillis, signalName,
                       compensationAction, primaryNodeId, fallbackNodeId,
                       promptTemplate, outputKey   ← for AiToolNode (Phase 5)
TransitionRequest      from, to, toFalse
WorkflowStatusResponse workflowId, state, nodeStates, executionOrder, contextData, timestamp
SignalRequest          nodeId, signalName, payload
ApiResponse<T>         success, data, error, timestamp
WorkflowTraceResponse  workflowId, totalDurationMs, steps[]
TraceStep              nodeId, state, startedAt, durationMs, attempts, error
```

---

### [NEW] `core/observability/NoOpObservabilityRegistry.java`
Fixes NPE in `ConcurrentNodeExecutor`. Implements `ObservabilityRegistry` with all no-ops.

---

### [NEW] `config/EngineConfig.java`
Spring `@Configuration`. Wires all engine components:
```
WorkflowPersistence.InMemoryAdapter  (Phase 3 swaps to JPA)
SnapshotManager
WorkflowRegistry
ActionRegistry
NoOpObservabilityRegistry
DefaultTimerService
DefaultEventRegistry
EngineServices
ConcurrentWorkflowExecutor
WorkflowParser
```

---

### [NEW] `config/BuiltInActionsConfig.java`
Pre-registers these actions into `ActionRegistry` at startup:
```
"log"          → prints context key value
"http.get"     → GET request, stores response body in context
"http.post"    → POST request with JSON body from context
"ai.complete"  → Ollama LLM call (Phase 5, no-op stub for now)
"ai.decide"    → Ollama boolean decision (Phase 5, stub for now)
```

---

### [NEW] `config/CorsConfig.java`
Allows `http://localhost:3000` for all `/api/**` routes.

---

### [NEW] `src/main/resources/application.properties`
```properties
# Server
server.port=8080

# H2 embedded DB (dev - zero setup, no external service)
spring.datasource.url=jdbc:h2:mem:flownode;DB_CLOSE_DELAY=-1;MODE=PostgreSQL
spring.datasource.driver-class-name=org.h2.Driver
spring.datasource.username=sa
spring.datasource.password=
spring.jpa.hibernate.ddl-auto=create-drop
spring.jpa.show-sql=false
spring.h2.console.enabled=true
spring.h2.console.path=/h2-console

# Actuator (free health checks)
management.endpoints.web.exposure.include=health,info,metrics
management.endpoint.health.show-details=always

# Spring AI — Ollama (FREE, runs locally, no API key)
spring.ai.ollama.base-url=http://localhost:11434
spring.ai.ollama.chat.model=llama3.2

# Logging
logging.level.com.flownode=INFO
```

---

## Phase 2 — HTTP API Layer

### [NEW] `api/controller/WorkflowController.java`

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/workflows/submit` | Submit workflow for execution |
| `GET` | `/api/workflows/{id}/status` | Get current state + node states |
| `GET` | `/api/workflows` | List all workflow snapshots |
| `DELETE` | `/api/workflows/{id}` | Cancel a running workflow |
| `POST` | `/api/workflows/{id}/signal` | Fire external signal to wake SignalNode |
| `POST` | `/api/workflows/{id}/approve` | HITL approval endpoint |
| `GET` | `/api/workflows/{id}/trace` | Full execution trace timeline |
| `GET` | `/api/workflows/{id}/history` | Execution history records |

### [NEW] `api/service/WorkflowService.java`
### [NEW] `api/exception/GlobalExceptionHandler.java`

---

## Phase 3 — Persistence

### Dev: H2 File-Based (upgrade from in-memory, survives restarts during dev)
Change `application.properties`:
```properties
# H2 file-based (dev) — persists between restarts, no external service
spring.datasource.url=jdbc:h2:file:./data/flownode;AUTO_SERVER=TRUE
```

### Prod: Render PostgreSQL (free, no credit card)
`application-prod.properties`:
```properties
spring.datasource.url=${DATABASE_URL}   # Set by Render automatically
spring.datasource.driver-class-name=org.postgresql.Driver
spring.jpa.hibernate.ddl-auto=update
```
Add to `pom.xml` (only active in prod profile):
```xml
<dependency>
  <groupId>org.postgresql</groupId>
  <artifactId>postgresql</artifactId>
  <scope>runtime</scope>
</dependency>
```

### New Files
```
core/persistence/jpa/WorkflowSnapshotEntity.java
core/persistence/jpa/WorkflowHistoryEntity.java
core/persistence/jpa/WorkflowSnapshotRepository.java
core/persistence/jpa/WorkflowHistoryRepository.java
core/persistence/jpa/JpaWorkflowPersistence.java
```

---

## Phase 4 — SSE Real-time

### [NEW] `core/event/NodeStateChangeEvent.java`
### [NEW] `api/sse/SseEmitterRegistry.java`
### [NEW] `api/sse/WorkflowSseController.java`
→ `GET /api/workflows/{id}/events` streams live node state changes

### [MODIFY] `ConcurrentNodeExecutor.java`
Hook into node state transitions → publish to `SseEmitterRegistry`.

---

## Phase 5 — AI Agent Runtime (Ollama — 100% Free)

> [!IMPORTANT]
> **How to set up Ollama (one-time, takes 5 minutes):**
> ```bash
> # 1. Download Ollama (free, open source)
> # Windows: https://ollama.com/download  (no account needed)
>
> # 2. Pull a free model (choose one)
> ollama pull llama3.2     # 2GB — best for general use
> ollama pull mistral      # 4GB — great for reasoning
> ollama pull gemma2       # 5GB — Google's open model
> ollama pull phi3         # 2.3GB — Microsoft's small model, fast
>
> # 3. Ollama now runs at http://localhost:11434 automatically
> # Spring AI reads this from application.properties — no key needed
> ```

---

### [NEW] `core/execution/node/impl/task/AiToolNode.java`

```java
// Uses Spring AI ChatClient → Ollama → Llama3.2 (or any local model)
// Zero API key. Zero cost. Runs on your machine.
public class AiToolNode extends BaseNode {
    private final String promptTemplate;  // "Summarize: {{content}}"
    private final String outputKey;
    private final ChatClient chatClient;  // Spring AI → Ollama

    @Override
    protected void process(WorkflowExecutionContext context) {
        String prompt = resolveTemplate(promptTemplate, context);
        String result = chatClient.prompt(prompt).call().content();
        context.put(outputKey, result);
    }
}
// Gets retries, timeout, saga rollback, snapshots for FREE from the engine
```

---

### [NEW] `core/execution/node/impl/condition/AiDecisionNode.java`

```java
// Asks local Ollama model YES/NO — plugs into existing NodeRouter condition routing
protected void process(WorkflowExecutionContext context) {
    String answer = chatClient.prompt(resolvePrompt(context)).call().content();
    context.setConditionResult(nodeId, answer.trim().toUpperCase().startsWith("Y"));
}
```

---

### [NEW] `api/controller/AiAgentController.java`

```
POST /api/agent/plan
Body: { "task": "Analyze our top 3 competitors and summarize pricing" }
→ Sends task to Ollama with WorkflowRequest JSON schema
→ Ollama generates the DAG definition (structured output)
→ Submits to WorkflowService
→ Returns workflowId for monitoring
```

---

### [MODIFY] `core/execution/node/NodeType.java`
Add: `AI_TOOL`, `AI_DECISION`

### [MODIFY] `core/dsl/WorkflowParser.java`
Add cases: `"AI_TOOL"`, `"AI_DECISION"`, `"MANUAL_APPROVAL"`

### [MODIFY] `config/EngineConfig.java`
Add `ChatClient` bean pointing to Ollama.

---

## Phase 6 — API Key Security

### [NEW] `core/auth/ApiKey.java` (JPA entity)
### [NEW] `core/auth/ApiKeyRepository.java`
### [NEW] `core/auth/ApiKeyFilter.java` (`OncePerRequestFilter`)
### [NEW] `config/SecurityConfig.java`

```properties
# No Spring Security dependency cost — included in spring-boot-starter-security (free)
```

Usage by any external system (zero cost on their side too):
```bash
curl -X POST http://localhost:8080/api/workflows/submit \
  -H "X-API-Key: fn_abc123..." \
  -H "Content-Type: application/json" \
  -d '{...}'
```

---

## Phase 7 — OpenAPI Spec (Auto-generated, Self-hosted)

```xml
<!-- Free, no external service, runs on your server -->
<dependency>
  <groupId>org.springdoc</groupId>
  <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
  <version>2.5.0</version>
</dependency>
```

Gives you:
```
/v3/api-docs       → Machine-readable spec (AI agents use this)
/swagger-ui.html   → Interactive human-readable docs (developers use this)
```

Zero config needed — SpringDoc reads your `@RestController` annotations automatically.

---

## Phase 8 — Developer Platform Frontend

**5 pages only. No heavy dashboard.**

### Tech Stack (All Free, No Credit Card)
```
Next.js 15              free, MIT
Tailwind CSS            free, MIT
shadcn/ui               free, MIT (copy-paste components)
@monaco-editor/react    free, MIT (JSON editor)
@xyflow/react           free, MIT (React Flow DAG renderer — formerly reactflow)
Lucide React            free, MIT (icons)
Inter (Google Fonts)    free
```

### Pages
```
/                → Landing page  (what Flownode is, why, quick start)
/docs            → API docs      (embedded Swagger UI + written guides)
/playground      → Sandbox       (JSON editor + live DAG + SSE stream)
/keys            → API key mgmt  (generate, list, revoke)
/status          → Health page   (uptime, active workflows, latency)
```

---

## Deployment (100% Free, No Credit Card)

### Option A — Local Only (Simplest)
```bash
# Backend
./mvnw spring-boot:run

# Frontend
cd frontend && npm run dev

# AI
ollama serve  # auto-starts, runs in background
```
Everything runs on `localhost`. No deployment needed for development.

---

### Option B — Free Cloud Deployment

#### Backend → **Render.com** (No credit card)

1. Create account at render.com (email only)
2. New → Web Service → Connect GitHub repo
3. Build Command: `./mvnw package -DskipTests`
4. Start Command: `java -jar target/*.jar --spring.profiles.active=prod`
5. Add env var: `DATABASE_URL` (auto-set by Render PostgreSQL addon)

Free tier: 512MB RAM, sleeps after 15min inactivity, 750hrs/month.

#### Database → **Render PostgreSQL** (No credit card, 90-day free)
- Add PostgreSQL from Render dashboard
- `DATABASE_URL` is injected automatically into your web service

#### AI in Production → **Ollama bundled in Docker**
```dockerfile
# Dockerfile — includes Ollama, no external AI service needed
FROM eclipse-temurin:21-jre-alpine

# Install Ollama
RUN curl -fsSL https://ollama.ai/install.sh | sh

# Copy JAR
COPY target/backend-*.jar app.jar

# Startup script: start Ollama + pull model + start Spring Boot
COPY start.sh /start.sh
RUN chmod +x /start.sh
ENTRYPOINT ["/start.sh"]
```

> [!NOTE]
> Render free tier (512MB) may be tight for large models.  
> Use **`phi3`** (2.3GB on disk but ~512MB RAM) or **`tinyllama`** (lightweight).  
> For the AI features to work well on free hosting, `phi3` is the recommended model.

#### Frontend → **Vercel** (No credit card, unlimited free)
```bash
npm i -g vercel
vercel  # deploys in 30 seconds
```
Or connect GitHub repo at vercel.com — auto-deploys on every push. Zero config for Next.js.

---

### Docker Compose (Full Local Stack, Free)

```yaml
# docker-compose.yml
version: '3.8'
services:
  backend:
    build: ./backend
    ports:
      - "8080:8080"
    environment:
      - SPRING_PROFILES_ACTIVE=dev
    depends_on:
      - ollama

  frontend:
    build: ./frontend
    ports:
      - "3000:3000"
    environment:
      - NEXT_PUBLIC_API_URL=http://localhost:8080

  ollama:
    image: ollama/ollama          # official free image
    ports:
      - "11434:11434"
    volumes:
      - ollama_data:/root/.ollama  # models cached between restarts

volumes:
  ollama_data:
```

```bash
docker-compose up          # starts everything
docker exec flownode-ollama-1 ollama pull llama3.2  # one-time model download
```

---

## Complete File Checklist

```
Phase 1 — Do Today:
  [ ] pom.xml                                          MODIFY
  [ ] src/main/resources/application.properties        NEW
  [ ] src/main/java/.../api/dto/WorkflowDto.java       NEW  ← fixes compile
  [ ] src/main/java/.../core/observability/
          NoOpObservabilityRegistry.java               NEW  ← fixes NPE
  [ ] src/main/java/.../config/EngineConfig.java       NEW
  [ ] src/main/java/.../config/BuiltInActionsConfig.java  NEW
  [ ] src/main/java/.../config/CorsConfig.java         NEW

Phase 2:
  [ ] api/service/WorkflowService.java                 NEW
  [ ] api/controller/WorkflowController.java           NEW
  [ ] api/exception/GlobalExceptionHandler.java        NEW

Phase 3:
  [ ] core/persistence/jpa/WorkflowSnapshotEntity.java NEW
  [ ] core/persistence/jpa/WorkflowHistoryEntity.java  NEW
  [ ] core/persistence/jpa/WorkflowSnapshotRepository.java NEW
  [ ] core/persistence/jpa/WorkflowHistoryRepository.java  NEW
  [ ] core/persistence/jpa/JpaWorkflowPersistence.java NEW
  [ ] src/main/resources/application-prod.properties   NEW

Phase 4:
  [ ] core/event/NodeStateChangeEvent.java             NEW
  [ ] api/sse/SseEmitterRegistry.java                  NEW
  [ ] api/sse/WorkflowSseController.java               NEW
  [ ] core/execution/engine/ConcurrentNodeExecutor.java MODIFY (SSE hook)

Phase 5 — AI (Ollama, Free):
  [ ] core/execution/node/impl/task/AiToolNode.java    NEW
  [ ] core/execution/node/impl/condition/AiDecisionNode.java  NEW
  [ ] core/execution/node/NodeType.java                MODIFY (AI_TOOL, AI_DECISION)
  [ ] core/dsl/WorkflowParser.java                     MODIFY (new cases)
  [ ] api/controller/AiAgentController.java            NEW
  [ ] config/EngineConfig.java                         MODIFY (ChatClient bean)

Phase 6:
  [ ] core/auth/ApiKey.java                            NEW
  [ ] core/auth/ApiKeyRepository.java                  NEW
  [ ] core/auth/ApiKeyFilter.java                      NEW
  [ ] api/controller/ApiKeyController.java             NEW
  [ ] config/SecurityConfig.java                       NEW
  [ ] pom.xml                                          MODIFY (add security)

Phase 7:
  [ ] pom.xml                                          MODIFY (add springdoc)
  [ ] config/OpenApiConfig.java                        NEW

Phase 8 — Frontend (Next.js, Vercel):
  [ ] frontend/app/page.tsx                            Landing
  [ ] frontend/app/docs/page.tsx                       API Docs
  [ ] frontend/app/playground/page.tsx                 Sandbox
  [ ] frontend/app/keys/page.tsx                       API Keys
  [ ] frontend/app/status/page.tsx                     Health
  [ ] frontend/components/DagViewer.tsx                React Flow
  [ ] frontend/components/JsonEditor.tsx               Monaco
  [ ] docker-compose.yml                               Full stack

Deployment:
  [ ] Dockerfile                                       Backend + Ollama
  [ ] start.sh                                         Startup script
```

---

## Zero-Cost Guarantee Summary

| Concern | Solution | Cost |
|---|---|---|
| LLM / AI inference | Ollama on your machine | **$0** |
| Backend database (dev) | H2 embedded | **$0** |
| Backend database (prod) | Render PostgreSQL free tier | **$0** |
| Backend hosting | Render.com free tier | **$0** |
| Frontend hosting | Vercel hobby plan | **$0** |
| API documentation | SpringDoc self-hosted | **$0** |
| Containerization | Docker Desktop (personal) | **$0** |
| All libraries & frameworks | MIT / Apache 2.0 licensed | **$0** |
| **Total** | | **$0** |
