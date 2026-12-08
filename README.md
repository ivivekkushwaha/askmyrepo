**# AskMyRepo — Backend

Ask questions about any public GitHub repository and get answers grounded in its source code, with file paths and line ranges as sources.

This is the backend API. It downloads a repository, splits the code into chunks, stores embeddings in PostgreSQL (pgvector), and answers questions with Retrieval-Augmented Generation (RAG) using Google Gemini through Spring AI.

**Live app:** https://askmyrepo.vercel.app
**Frontend repo:** [TODO: add link]

---

## Features

- **Index any public repo** by pasting its GitHub URL.
- **Ask questions in plain English** and get an answer with the exact files and line ranges it came from.
- **Background indexing** with a status endpoint, so requests return immediately.
- **GitHub login** (OAuth2) to identify users.
- **Daily usage limits** per user and globally, to protect the shared free AI quota.
- **Safe input handling:** strict GitHub URL validation, file type and size filters, and clear error messages.
- **Relevance filtering:** only chunks above a similarity threshold are sent to the model, and if nothing matches the app says so instead of guessing.

## How it works

```mermaid
flowchart LR
    U[User] -->|repo URL| A[POST /repos/index]
    A --> F[Download ZIP from GitHub]
    F --> X[Filter files]
    X --> C[Chunk code with file path and line range]
    C --> E[Gemini embeddings]
    E --> V[(PostgreSQL + pgvector)]
    U -->|question| Q[POST /ask]
    Q --> S[Similarity search in pgvector]
    S --> P[Prompt with top chunks]
    P --> G[Gemini chat model]
    G --> R[Answer + sources]
```

1. **Fetch:** the repo is downloaded as a ZIP, so no Git install or login is needed for public repos.
2. **Filter:** skips folders like `node_modules`, `target` and `.git`, binary files, lock files, and files above the size limit. There are also caps on file count and total size.
3. **Chunk:** each file is split into overlapping line-based chunks. Every chunk starts with its file path, and stores the repo, path, and start and end lines as metadata.
4. **Embed and store:** chunks are embedded in small batches (with retry on rate limits) and saved to pgvector.
5. **Ask:** the question is embedded, the closest chunks for that repo are retrieved, and Gemini answers using only that context.

## Tech stack

| Area | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot, Spring Web, Spring Security (OAuth2 login) |
| AI | Spring AI, Google Gemini (chat and embeddings) |
| Database | PostgreSQL with the pgvector extension |
| Build | Maven |
| Local dev | Docker Compose |
| Deployment | Render (Docker), Neon (PostgreSQL), Vercel (frontend) |

## API

All endpoints except `/ping` require a logged-in GitHub session.

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/ping` | Health check |
| `GET` | `/me` | Current user, plus remaining daily asks and index requests |
| `POST` | `/repos/index` | Start indexing a repo. Returns `202` with the current status |
| `GET` | `/repos/status?repoUrl=...` | Indexing progress: `QUEUED`, `INDEXING`, `READY` or `FAILED` |
| `POST` | `/ask` | Ask a question about an indexed repo |

**Index a repo**

```http
POST /repos/index
Content-Type: application/json

{ "repoUrl": "https://github.com/octocat/Spoon-Knife" }
```

**Ask a question**

```http
POST /ask
Content-Type: application/json

{
  "repoUrl": "https://github.com/octocat/Spoon-Knife",
  "question": "What does index.html contain?"
}
```

```json
{
  "answer": "index.html contains ...",
  "sources": [
    { "path": "index.html", "startLine": 1, "endLine": 21 }
  ]
}
```

Errors return a short JSON body, for example `{ "error": "Use a URL like https://github.com/owner/repo" }`, with `400` for bad input, `404` when a repo is not found or is private, `401` when not logged in, and `429` when a limit is reached.

## Run locally

**Prerequisites:** JDK 21, Docker, Maven, a [Gemini API key](https://aistudio.google.com/), and a GitHub OAuth app.

1. **Clone the repo**
   ```bash
   git clone https://github.com/ivivekkushwaha/askmyrepo.git
   cd askmyrepo
   ```

2. **Start PostgreSQL with pgvector**
   ```bash
   docker compose up -d
   ```
   The database is exposed on host port `5433`.

3. **Create a GitHub OAuth app** at GitHub → Settings → Developer settings → OAuth Apps.
   - Homepage URL: `http://localhost:8080`
   - Callback URL: `http://localhost:8080/login/oauth2/code/github`

4. **Set environment variables**
   ```bash
   export GEMINI_API_KEY=your_key
   export GITHUB_CLIENT_ID=your_client_id
   export GITHUB_CLIENT_SECRET=your_client_secret
   ```

5. **Run the app**
   ```bash
   ./mvnw spring-boot:run
   ```

6. Open `http://localhost:8080/ping`, then `http://localhost:8080/me` to log in with GitHub.

Never commit API keys or OAuth secrets. Keep them in environment variables.

## Configuration

Settings live in `application.yaml`.

```yaml
askmyrepo:
  ingest:
    max-files: 300
    max-file-bytes: 100000
    max-total-bytes: 3000000
  limits:
    asks-per-user: 15
    indexes-per-user: 3
    asks-global: 300
    indexes-global: 20
```

| Variable | Purpose |
|---|---|
| `GEMINI_API_KEY` | Google AI Studio key |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | GitHub OAuth app credentials |
| `SPRING_DATASOURCE_URL` | JDBC URL, for example `jdbc:postgresql://host/db?sslmode=require` |
| `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | Database credentials |

## Deployment

- **Database:** Neon PostgreSQL. Run `CREATE EXTENSION IF NOT EXISTS vector;` once.
- **Backend:** Render web service using the `Dockerfile`, with the environment variables above and `/ping` as the health check.
- **Frontend:** Vercel.
- Set `server.forward-headers-strategy: framework` so OAuth redirects use the correct `https` URL behind the proxy.
- Create a separate GitHub OAuth app for production, with the deployed callback URL.

## Known limitations

- Public repositories only.
- Indexing status and daily usage counts are kept in memory, so they reset when the server restarts or sleeps on a free host.
- Free-tier AI limits mean large repositories index slowly (embedding requests are paced to stay under the rate limit).
- Questions that need the whole repo at once, like "list everything", only see the top matching chunks.

## Roadmap

- Store usage counts and indexing status in PostgreSQL so they survive restarts.
- Persistent sessions (Spring Session JDBC).
- Re-enable CSRF protection for the production frontend.
- A repo overview chunk for broad questions.
- Fallback to a second AI provider when the free quota runs out.
- Optional paid credits for extra questions.

## Author

**Vivek Kushwaha** — [GitHub](https://github.com/ivivekkushwaha)**
