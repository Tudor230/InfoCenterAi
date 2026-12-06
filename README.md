# InfoCenterAI

InfoCenterAI is a university assistant. This setup runs the app locally. Documents live in a local folder, embeddings run in Ollama, and vectors live in Qdrant. DeepSeek is the only external API.

## Architecture

```text
React -> Spring API -> n8n webhook -> DeepSeek
                           |
                           +-> Qdrant
Local folder -> n8n -> Qdrant
Spring API -> local storage folders
```

| Piece | Runs on |
|---|---|
| React frontend | host, Vite |
| Spring Boot backend | Docker |
| Postgres | Docker |
| n8n | Docker |
| Qdrant | Docker |
| Ollama embeddings | Docker |
| DeepSeek chat | cloud |

## Prerequisites

- Docker with Compose
- Node 20 or newer
- A DeepSeek API key

## 1. Prepare local configuration

Run these commands from the repository root.

```bash
mkdir -p storage/knowledge-base storage/requests
chmod -R 777 storage

cat > .env.local <<EOF
N8N_ENCRYPTION_KEY=$(openssl rand -hex 32)
EOF

cat > client/.env <<EOF
VITE_API_URL=http://localhost:8080
VITE_DRIVE_KNOWLEDGE_BASE_FOLDER_ID=knowledge-base
VITE_DRIVE_REQUESTS_FOLDER_ID=requests
EOF
```

The `.env.local`, `storage/`, and `client/.env` files are gitignored.

## 2. Start the stack

```bash
docker compose --env-file .env.local -f docker-compose.local.yml up -d --build
docker compose --env-file .env.local -f docker-compose.local.yml ps
```

The first backend build downloads Maven dependencies. Wait for the server to report `Started ServerApplication`.

```bash
docker compose --env-file .env.local -f docker-compose.local.yml logs -f server
```

## 3. Pull the embedding model

```bash
docker compose --env-file .env.local -f docker-compose.local.yml \
  exec -T ollama ollama pull all-minilm
```

The model is about 45 MB. The download can be slow on some networks.

Verify the model.

```bash
curl -sS http://localhost:11434/api/tags
```

## 4. Create the Qdrant collection

The collection must be 384 dimensions for `all-minilm`.

```bash
curl -X PUT http://localhost:6333/collections/infocenter \
  -H 'Content-Type: application/json' \
  -d '{"vectors":{"size":384,"distance":"Cosine"}}'
```

Check it.

```bash
curl -sS http://localhost:6333/collections/infocenter
```

## 5. Configure n8n

1. Open `http://localhost:5678`.
2. If the n8n volume is new, create the owner account on first open.
3. Open **Workflows**. The active workflow is **InfoCenterAI Local (wired)**.
4. Open **Credentials** and edit **DeepSeek local**.
5. Replace `REPLACE_WITH_DEEPSEEK_KEY` with your DeepSeek API key.
6. Save the credential.

The workflow already has these credentials attached.

| Credential | Value |
|---|---|
| Ollama local | `http://ollama:11434` |
| Qdrant local | `http://qdrant:6333` |
| DeepSeek local | `https://api.deepseek.com` |

The workflow reads files from `/data/storage/knowledge-base`. That path is the `storage/knowledge-base` folder on the host.

### Restore n8n after deleting its volume

The current stack already has the workflow and credentials. If you delete the `n8n_data` volume, import them again. Import the credentials first, then the workflow. The workflow references the credential IDs in `credentials.local.json`.

```bash
docker cp credentials.local.json infocenterai-n8n-1:/tmp/credentials.local.json
docker exec infocenterai-n8n-1 n8n import:credentials --input=/tmp/credentials.local.json

docker cp workflow.local.json infocenterai-n8n-1:/tmp/workflow.local.json
docker exec infocenterai-n8n-1 n8n import:workflow --input=/tmp/workflow.local.json
docker exec infocenterai-n8n-1 n8n list:workflow
```

Take the new workflow ID from the last command and publish it.

```bash
docker exec infocenterai-n8n-1 n8n publish:workflow --id=<workflow-id>
```

Edit the **DeepSeek local** credential after the import. The file contains the placeholder `REPLACE_WITH_DEEPSEEK_KEY`.

The workflow uses:

- Local File Trigger for new files.
- Read/Write Files from Disk.
- Default Data Loader and Recursive Character Text Splitter.
- Ollama Embeddings with `all-minilm`.
- Qdrant Vector Store, collection `infocenter`.
- AI Agent with the `company_documents_tool`.
- DeepSeek Chat Model.
- Webhook at `/webhook/message`.
- Respond to Webhook with the first incoming item.

## 6. Start the frontend

```bash
cd client
npm ci
npm run dev
```

Open `http://localhost:5173`.

## 7. Create an admin user

Register a normal user in the UI, then promote it.

```bash
docker compose --env-file .env.local -f docker-compose.local.yml \
  exec postgres psql -U postgres -d infocenterai \
  -c "UPDATE _user SET role = 'ADMIN' WHERE email = 'you@example.com';"
```

Log out and log back in. The role is read at login.

## 8. Verify the full flow

1. Copy a text file or PDF into `storage/knowledge-base`.
2. Open **Executions** in n8n and confirm the ingestion run succeeds.
3. Check the Qdrant collection for new points.
4. Ask a student question in the app.
5. Log in as admin and upload a PDF from the dashboard. It is written to `storage/knowledge-base` and ingested.
6. Create a request as a student.
7. Complete the request as admin. The PDF is written to `storage/requests`.
8. Download the completed file as the student.

## Test the n8n webhook directly

```bash
curl -sS -X POST http://localhost:5678/webhook/message \
  -H 'Content-Type: application/json' \
  -d '{"message":"What do the university documents say about tuition?"}'
```

The response is a JSON object with an `output` key.

## Test DeepSeek directly

Set the key in your shell.

```bash
read -rsp 'DeepSeek API key: ' DEEPSEEK_API_KEY; echo; export DEEPSEEK_API_KEY

curl -sS https://api.deepseek.com/chat/completions \
  -H "Authorization: Bearer $DEEPSEEK_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"model":"deepseek-flash","messages":[{"role":"user","content":"Hello"}],"thinking":{"type":"disabled"},"stream":false}' | head -c 500
```

A normal completion means the key and account balance are fine.

## Local storage API

The backend keeps the old `/api/drive` paths for compatibility. It stores files locally.

| Endpoint | Purpose |
|---|---|
| `POST /api/drive/upload` | Store a file in `knowledge-base` or `requests` |
| `GET /api/drive/list?folderId=knowledge-base` | List files |
| `GET /api/drive/download/{fileId}` | Download a file |

File IDs are URL-safe encodings of the relative path. The frontend uses them unchanged.

The allowed folders are `knowledge-base` and `requests`. The backend rejects any other folder and any path outside the storage root.

## Troubleshooting

- **n8n webhook returns 404**: confirm **InfoCenterAI Local (wired)** is active and use `/webhook/message`, not `/webhook-test/message`.
- **n8n credential error**: confirm the three credentials are attached to the nodes. The names are **Ollama local**, **Qdrant local**, and **DeepSeek local**.
- **Ollama model missing**: rerun the `ollama pull all-minilm` command.
- **Ollama reports "input length exceeds the context length"**: `all-minilm` has a 512-token context. The splitter uses 500-character chunks with 50 overlap. Raise the chunk size only with an embedding model that supports a larger context.
- **Qdrant dimension error**: the collection must be 384. Delete and recreate it if you changed the embedding model.
- **No Qdrant points after adding a file**: check the n8n execution. The Local File Trigger ignores files that existed before the workflow was activated.
- **The assistant says the full regulation is needed to list scholarship categories**: the Vector Store Tool returns 10 chunks. A category list can rank below the cutoff for some phrasings. Raise `topK` in the Vector Store Tool, and keep the system prompt instruction to answer from the retrieved text without speculating about missing sections.
- **DeepSeek 401 or 402**: replace the placeholder key and check the account balance.
- **Backend build fails**: confirm `server/src/test/java/org/example/infocenterai/constructors/N8nAiServiceTest.java` passes a webhook URL to the constructor.
- **Admin download returns 403**: use the **Download** button. It sends the JWT header. Opening `/api/drive/download/...` directly in a new tab has no token and returns 403.
- **Upload returns 403**: a file over 25 MB hits the multipart limit. Raise `spring.servlet.multipart.max-file-size` and `max-request-size` in `server/src/main/resources/application.properties`, then rebuild the server.

## Useful commands

```bash
docker compose --env-file .env.local -f docker-compose.local.yml logs -f server
docker compose --env-file .env.local -f docker-compose.local.yml logs -f n8n
docker compose --env-file .env.local -f docker-compose.local.yml restart server
docker compose --env-file .env.local -f docker-compose.local.yml down
```

The `down` command keeps named volumes. Add `-v` only when you want to delete n8n, Qdrant, Ollama, and Postgres data.
