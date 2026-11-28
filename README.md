# DocMind — AI Document Intelligence & RAG

DocMind is an AI-powered document question-answering application. Users can upload documents, process and index their content, and ask questions using a Retrieval-Augmented Generation (RAG) pipeline. The application retrieves relevant document chunks and uses an LLM to generate answers with source references.

## Features

- User registration and login with JWT-based authentication
- Document upload and processing
- Text extraction, chunking, and embedding generation
- Vector storage and semantic similarity search using PostgreSQL with pgvector
- RAG-based question answering over uploaded documents
- Streaming chat responses
- Source citations in document-grounded answers
- PostgreSQL-backed chat memory using Spring AI's `MessageChatMemoryAdvisor` and a custom `JpaChatMemory` implementation
- Swagger UI for API exploration

> **Note:** The user document-isolation architecture below documents the existing flow, the target isolated flow, and the proposed implementation roadmap. The diagrams are preserved from the project's architecture documentation and should be read as design documentation, not as a substitute for verifying every access-control path in the running application.

## Technology Stack

### Backend
- Java
- Spring Boot
- Spring AI
- Spring Security
- JWT
- Spring Data JPA / Hibernate
- Maven

### AI and Retrieval
- Ollama for local LLM inference
- `codellama:latest` — local chat model
- `nomic-embed-text:latest` — embedding model
- Retrieval-Augmented Generation (RAG)
- Document chunking and semantic similarity search

### Database and Storage
- PostgreSQL
- pgvector
- JPA-based chat-memory persistence

### Frontend
- React
- TypeScript
- Vite

### Development Tools
- IntelliJ IDEA
- Postman
- Swagger UI
- Docker

## System Architecture

The following diagrams are copied from the two architecture documents in the `docs` directory. The Mermaid diagram source is intentionally retained without changing its nodes, labels, arrows, or relationships.

### 1. Chat Memory & Database Architecture

#### 1.1 System Architecture and Component Interaction

```mermaid
graph TD
    User["Client / Frontend"] -->|1. ChatRequestDto| Controller["ChatController"]
    Controller -->|2. askQuestion| RagService["RagService"]

    subgraph SpringAI["Spring AI Advisor and Memory Subsystem"]
        Advisor["MessageChatMemoryAdvisor"]
        ChatMem["JpaChatMemory"]
        DB[("PostgreSQL DB")]
        LLM["OpenAI LLM"]

        Advisor -->|Read prior messages| ChatMem
        ChatMem -->|Fetch history by conversationId| DB
        Advisor -->|Attach history to prompt| LLM
        LLM -->|Return answer| Advisor
        Advisor -->|Auto-save messages| ChatMem
    end

    RagService --> Advisor
    RagService -->|3. Return ChatResponseDto| Controller
    Controller -->|4. JSON Response or SSE Stream| User
```

#### 1.2 Sequence Diagram: Chat Query & Memory Lifecycle

```mermaid
sequenceDiagram
    autonumber
    actor User as Client
    participant Ctrl as ChatController
    participant Rag as RagService
    participant Advisor as MessageChatMemoryAdvisor
    participant Mem as JpaChatMemory
    participant DB as PostgreSQL DB
    participant Vec as PGVector Store
    participant LLM as OpenAI LLM

    User->>Ctrl: POST /api/v1/chat/query (question, conversationId)
    Ctrl->>Rag: askQuestion(request, authenticatedUser)

    Rag->>Vec: retrieveRelevantDocuments(question, userId, documentId)
    Vec-->>Rag: Return relevant document chunks (RAG Context)

    Rag->>Advisor: chatClient.prompt().user(prompt).advisors(...)
    Advisor->>Mem: get(conversationId, lastN=10)
    Mem->>DB: SELECT messages WHERE conversation_id = ? ORDER BY created_at ASC
    DB-->>Mem: Return ChatMessage entities
    Mem-->>Advisor: Return List of Messages (UserMessage, AssistantMessage)

    Advisor->>LLM: Send Combined (System Prompt + History + Context + User Question)
    LLM-->>Advisor: AI Generated Answer

    Advisor->>Mem: add(conversationId, messages)
    Mem->>DB: INSERT INTO chat_messages (conversation_id, type, content, created_at)

    Advisor-->>Rag: Answer Content
    Rag-->>Ctrl: ChatResponseDto (answer, conversationId, citations)
    Ctrl-->>User: 200 OK (Response with conversationId)
```

#### 1.3 Database Schema — Entity Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ CONVERSATIONS : owns
    USERS ||--o{ DOCUMENT_METADATA : owns
    CONVERSATIONS ||--o{ CHAT_MESSAGES : contains

    USERS {
        bigint id PK
        varchar username UK
        varchar email UK
        varchar password
        varchar role
    }

    CONVERSATIONS {
        varchar id PK "UUID or String"
        bigint user_id FK
        varchar title "Summary or first prompt"
        timestamp created_at
        timestamp updated_at
    }

    CHAT_MESSAGES {
        bigint id PK "Auto Increment"
        varchar conversation_id FK
        varchar message_type "USER, ASSISTANT, SYSTEM"
        text content "Message Text"
        timestamp created_at
    }
```

#### 1.4 Chat Memory Implementation Flowchart

```mermaid
flowchart LR
    A["1. Entities & Repositories<br/>Conversation, ChatMessage"] --> B["2. JpaChatMemory<br/>implements ChatMemory"]
    B --> C["3. ProjectConfig<br/>MessageChatMemoryAdvisor"]
    C --> D["4. RagService & ChatController<br/>Pass conversationId & user isolation"]
    D --> E["5. Conversation REST APIs<br/>List / Fetch / Delete history"]
```

### 2. User Document Isolation Architecture

#### 2.1 Existing System Architecture & Flow

```mermaid
graph TD
    User["User"] -->|1. Register / Login| Auth["/api/v1/auth/*"]
    Auth -->|Returns JWT Token| User

    User -->|2. Upload Document| DocCtrl["DocumentController"]
    DocCtrl --> DocService["DocumentMetadataService"]
    DocService --> Parser["DocumentParserService"]
    DocService --> Ingestion["DocumentIngestionService"]
    Ingestion -->|Save without User ID| DB[("document_metadata Table")]
    Ingestion -->|Embed chunks without User ID| VectorDB[("vector_store / PGVector")]

    User -->|3. Query / Chat| ChatCtrl["ChatController"]
    ChatCtrl --> Rag["RagService"]
    Rag -->|Searches ALL chunks in system| VectorDB
    Rag -->|Context + Question| LLM["Spring AI / LLM"]
    LLM -->|Response| User
```

#### 2.2 Target Flow: Multi-Tenant User Isolation

```mermaid
graph TD
    User["User (with JWT)"] --> JWTFilter["JwtAuthenticationFilter"]
    JWTFilter --> AuthContext["Extract Authenticated User"]

    AuthContext --> ActionSwitch{"Choose Action"}

    ActionSwitch -->|Upload| UploadFlow["DocumentController"]
    UploadFlow --> IngestService["DocumentIngestionService"]
    IngestService -->|1. Save with user_id| DBTable[("document_metadata (user_id)")]
    IngestService -->|2. Tag chunks with userId| VecStore[("vector_store (metadata: userId)")]

    ActionSwitch -->|List / Get / Delete| DocMgmt["DocumentController"]
    DocMgmt -->|Filter WHERE user_id = current_user| DBTable

    ActionSwitch -->|Chat / Search| ChatFlow["ChatController & RagService"]
    ChatFlow -->|Apply Filter: userId == current_user| VecStore
    VecStore -->|Return user-only chunks| ContextBuild["Build Context"]
    ContextBuild --> LLMModel["LLM (ChatClient)"]
    LLMModel -->|Isolated Answer| User
```

#### 2.3 User Isolation Implementation Roadmap

```mermaid
graph LR
    A["1. Entity Update<br/>Add User to DocumentMetadata"] --> B["2. Ingestion Update<br/>Add userId to Vector Metadata"]
    B --> C["3. Repository Update<br/>findByUserOrderByCreatedAtDesc"]
    C --> D["4. Controller & Service<br/>Pass @AuthenticationPrincipal User"]
    D --> E["5. RAG Filter<br/>Filter vectorStore by userId"]
```

> **Diagram note:** The Chat Memory diagrams above retain the `OpenAI LLM` labels from the original architecture document. The local development setup described in this README uses Ollama. The diagram source has not been altered.


## Application Screenshots

### Frontend — Document Chat

![DocMind Frontend Chat](screenshots/frontend-chat.png)

### Swagger UI — API Documentation

![DocMind Swagger UI](screenshots/swagger-ui.png)

## Database Screenshots

### Chat Database

Stores conversation and message history.

![Chat Database](screenshots/chat.png)

### Document Database

Stores uploaded document metadata and processing information.

![Document Database](screenshots/document.png)

### Vector Database

Stores document chunks, embeddings, and associated metadata in pgvector.

![Vector Database](screenshots/vector.png)

## API Documentation

The backend exposes REST endpoints for document operations and RAG chat. The following chat endpoints were identified in the running application's Swagger UI:

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/chat/query` | Submit a question and receive a response |
| POST | `/api/v1/chat/stream` | Submit a question and receive a streamed response |
| POST | `/api/v1/chat/search/similarity` | Perform similarity search over indexed content |

Open Swagger UI while the backend is running:

```text
http://localhost:8081/swagger-ui/index.html
```

Use Swagger UI to inspect the complete endpoint list, request schemas, and response formats.

## RAG Workflow

1. **Upload:** The user uploads a supported document through the frontend.
2. **Extract:** The backend extracts text and document content.
3. **Chunk:** Extracted content is split into smaller chunks.
4. **Embed:** The embedding model converts chunks into vector representations.
5. **Store:** Document chunks, embeddings, and metadata are stored in PostgreSQL using pgvector.
6. **Retrieve:** A user's question is converted into a semantic search query and relevant chunks are retrieved.
7. **Generate:** The retrieved context and question are sent to the chat model.
8. **Respond:** The application returns an answer, with source references where available. The streaming endpoint can send the answer progressively.

## Local Development Setup

The commands and configuration below describe the local development setup. Adjust paths or ports if your local configuration differs.

### Prerequisites

- Java Development Kit
- Node.js and npm
- Docker Desktop
- PostgreSQL with the pgvector extension
- Ollama

### 1. Start PostgreSQL with pgvector

Make sure PostgreSQL and the pgvector extension are available before starting the backend. The local DocMind development database is configured on port `5434`.

Do not remove or reset an existing PostgreSQL container or volume if it contains project data.

### 2. Start Ollama and pull the models

```bash
ollama pull codellama:latest
ollama pull nomic-embed-text:latest
```

Make sure the Ollama service is running and the backend's model configuration matches the models installed locally.

### 3. Run the backend

From the backend directory:

```powershell
.\mvnw.cmd spring-boot:run
```

The local backend is configured to run on:

```text
http://localhost:8081
```

### 4. Run the frontend

From the frontend directory:

```bash
npm install
npm run dev
```

The local Vite development server is configured to run on:

```text
http://localhost:3000
```

## Configuration Reference

Review the backend `application.yml` before running the project. Configure the database connection, Ollama connection, model names, embedding dimensions, and RAG properties to match your environment.

Example RAG properties:

```yaml
app:
  rag:
    chunk-size: 700
    top-k: 3
    similarity-threshold: 0.55
```

Do not commit real passwords, API keys, JWT secrets, or other credentials to the repository. Use environment variables or a local, untracked configuration file for secrets.

## Project Structure

```text
DocMind-RAG/
├── backend/                  # Spring Boot backend (local project layout)
├── frontend/                 # React + TypeScript + Vite frontend
├── docs/
│   ├── CHAT_MEMORY_DB_ARCHITECTURE.md
│   ├── USER_DOCUMENT_ISOLATION_ANALYSIS.md
│   ├── FRONTEND_BUILD_PROMPT.md
│   └── prompt.md
├── screenshots/
│   ├── frontend-chat.png
│   ├── swagger-ui.png
│   ├── chat.png
│   ├── document.png
│   └── vector.png
└── README.md
```

## Architecture Documentation

The detailed source documents are retained in the repository:

- [Chat Memory Database Architecture](docs/CHAT_MEMORY_DB_ARCHITECTURE.md)
- [User Document Isolation Analysis](docs/USER_DOCUMENT_ISOLATION_ANALYSIS.md)

The diagrams from these two documents are also embedded above so they render directly on the GitHub repository page.

