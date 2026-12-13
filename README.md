# Agent Metering & Billing

Records what AI agent runs consume, charges accounts for it in tokens exactly once, keeps every change to a balance as a permanent ledger entry, and lets an AI assistant answer "what was charged and why" over MCP.

Built from the Agent Metering & Billing PRD (FR-01 to FR-06). The PRD itself is not kept in this repository. Design: [docs/design.md](docs/design.md). Decisions: [docs/decisions.md](docs/decisions.md). PRD gaps and the defaults chosen: [docs/assumptions.md](docs/assumptions.md). Reviews: [docs/design-review.md](docs/design-review.md) (before planning) and [docs/code-review.md](docs/code-review.md) (after the build). What comes next: [docs/phase-2.md](docs/phase-2.md).

## Where this differs from the PRD

- **Grants need a `grantId`** (D19): the PRD gives grants no ID, so a retried grant would credit twice and a grant could not be named for correction.
- **Corrections need a `correctionId`** (D20): without one, a late retry of an earlier correction would silently undo a later one.
- **Usage for an unknown account creates it** (D14): the model has already run, and rejecting the report could lose the usage if the runtime stops retrying.
- **Execution cost headlines the net after corrections** (D22): that is what the account paid; the original charges and the corrections with their reasons are shown beside it.
- **The assistant is bound to one account by a header** (D9): `X-Account-Id` on the MCP connection, so an assistant only ever sees one account (there is no authentication in Phase 1).
- **Usage reports accept an optional `occurredAt`** (D13): stored but not used for pricing yet, so pricing by when usage happened can be added later without a schema change.

## Prerequisites

| You want to | You need |
| --- | --- |
| Run the service and the tests | **JDK 21** (`java -version` shows 21). Nothing else: the Maven wrapper downloads Maven and the dependencies, and the database is an embedded file. No API key. |
| Run the demo script | `bash` and `curl` (macOS and Linux have both; on Windows use Git Bash or WSL) |
| Use the MCP Inspector | Node.js 18 or later (for `npx`) |
| Run it without JDK 21 | Docker (see "Start with Docker") |
| Ask an AI assistant | Claude Code, installed and logged in (`claude` works in a terminal), or any MCP client that supports Streamable HTTP with custom headers |

## Start the service

```bash
./mvnw spring-boot:run
```

It serves the REST API and the MCP endpoint on **port 8080**, in one process. Wait for the line `Started MeteringApplication`.

**To stop it:** press Ctrl+C in that terminal. Java can take a few seconds to exit after the port closes; wait for the prompt to come back before starting it again or deleting `./data/`.

**To use another port:** `SERVER_PORT=9090 ./mvnw spring-boot:run`. Then change `8080` to `9090` in `.mcp.json` (and set `BASE_URL=http://localhost:9090` for the demo script).

**Data** is kept in `./data/` and survives a restart. **For a fresh database:** stop the service, delete `./data/`, start it again.

## Start with Docker (no JDK 21 needed)

```bash
docker build -t agent-metering-billing .
docker run --rm --name metering -p 8080:8080 -v metering-data:/app/data agent-metering-billing
```

The first build downloads the JDK image and the Maven dependencies and takes a few minutes. The container runs the same single process on port 8080; wait for `Started MeteringApplication` in its output. Everything below (demo script, Claude Code, MCP clients) works the same against it. The ledger is kept in the Docker volume `metering-data` and survives a restart.

- **To stop it:** Ctrl+C, or `docker stop metering` from another terminal.
- **Another port:** `-p 9090:8080`, then change `8080` to `9090` in `.mcp.json` (and set `BASE_URL` for the demo).
- **Fresh database:** stop it, then `docker volume rm metering-data`.

Tried on 2026-12-12 with Docker 29.7.2: the demo printed 1000, 957, 957, 960 against the container, the headless Claude Code question below answered with the model tokens and the charge of 43, and the balance was still 960 after `docker stop` and a new `docker run` on the same volume.

## Run the tests

```bash
./mvnw test
```

Each invariant in [CLAUDE.md](CLAUDE.md) has a test. The PRD's worked example is `WorkedExampleTest` and `WorkedExampleHttpTest`; the retry tests, including eight parallel reports of one event, are in `RepeatTest`.

## Without an assistant: the demo script

With the service running on a fresh database:

```bash
scripts/demo.sh
```

It plays the PRD's worked example through the REST API and prints the balance read back after each step:

```
1. Operator grants 1,000 tokens to acme
   Balance after grant: 1000
2. Operator sets model-a: 2 tokens per 1,000 input, 6 per 1,000 output
3. Agent Runtime reports evt-1-acme for run-17: 12,500 input and 3,000 output model tokens
   Balance after run-17: 957
4. Agent Runtime retries the same report (same event ID)
   Balance after the retry: 957
5. Operator corrects the charge to 40, reason "wrong rate applied"
   Balance after correction: 960
```

then the statement. Run a second time, it stops and says the account already has entries: reset the database, or run `scripts/demo.sh another-account`. The IDs it uses end in the account name (`evt-1-acme`, `grant-1-acme`, `corr-1-acme`), because event, grant and correction IDs are unique across all accounts.

## With Claude Code

1. Start the service and run `scripts/demo.sh` (above).
2. Open Claude Code in this repository. The committed [`.mcp.json`](.mcp.json) defines a server called `metering` at `http://localhost:8080/mcp` for account `acme`. Approve it when Claude Code asks (or check it with `/mcp`).
3. Ask: **"Why did our balance drop after run-17?"**

The assistant calls `get_execution_cost` and answers with the model, the input and output model tokens, the charge of 43 and the correction to 40.

Without an interactive session, the same question can be asked headless; this is how [docs/fr-06-exchange.md](docs/fr-06-exchange.md) was recorded:

```bash
claude -p "Why did our balance drop after run-17?" --mcp-config .mcp.json --strict-mcp-config \
  --allowedTools mcp__metering__get_balance mcp__metering__get_statement mcp__metering__get_execution_cost < /dev/null
```

## With another MCP client

| Setting | Value |
| --- | --- |
| Transport | Streamable HTTP |
| URL | `http://localhost:8080/mcp` |
| Header | `X-Account-Id: acme` (the account this connection may see) |

Tools (all read-only, none takes an account):

| Tool | Arguments | Answers |
| --- | --- | --- |
| `get_balance` | none | The account's balance |
| `get_statement` | none | Every grant, charge and correction, with reasons and a running balance |
| `get_execution_cost` | `executionId` | What a run cost and why: model tokens, rate, arithmetic, corrections, net |

For VS Code, [`.vscode/mcp.json`](.vscode/mcp.json) holds the same settings. **Not tried** (left out by the owner to save time).

## Without an LLM: the MCP Inspector

Tried on 2026-12-12 with MCP Inspector 2.13.0 in its command-line mode, which needs no browser and no LLM. With the service running and `scripts/demo.sh` run:

```bash
npx -y @modelcontextprotocol/inspector --cli http://localhost:8080/mcp --transport http \
  --header "X-Account-Id: acme" --method tools/list

npx -y @modelcontextprotocol/inspector --cli http://localhost:8080/mcp --transport http \
  --header "X-Account-Id: acme" --method tools/call --tool-name get_balance

npx -y @modelcontextprotocol/inspector --cli http://localhost:8080/mcp --transport http \
  --header "X-Account-Id: acme" --method tools/call --tool-name get_execution_cost --tool-arg executionId=run-17
```

What happened: `tools/list` showed the three tools, each marked `readOnlyHint: true` and `destructiveHint: false`. `get_balance` returned `{"balance":960,"accountId":"acme"}`. `get_execution_cost` returned the event with `12500 input × 2 / 1000 = 25; 3000 output × 6 / 1000 = 18; charge 43`, the correction with reason "wrong rate applied", and `netCost` 40. Without the `--header` option, every tool returns an error saying to add the `X-Account-Id` header. On first use `npx` downloads the Inspector, and Node may print an "ExperimentalWarning" line; both are harmless.

The Inspector's web UI (`npx @modelcontextprotocol/inspector`, then transport Streamable HTTP, URL `http://localhost:8080/mcp`, header `X-Account-Id: acme`) should behave the same but was **not tried**.

To see the FR-06 answer without running anything, read the recorded exchange: [docs/fr-06-exchange.md](docs/fr-06-exchange.md).

## REST API

Errors are JSON `ProblemDetail` with a plain-English `detail`: 400 invalid, 404 unknown, 409 conflict (an ID reused with different details).

| Method and path | Body | Answer |
| --- | --- | --- |
| `POST /accounts/{accountId}/grants` | `{"grantId", "amount"}` | 201 grant and balance; 200 on a repeat |
| `POST /models/{model}/rates` | `{"inputPer1000", "outputPer1000"}` | 201 rate |
| `GET /models/{model}/rates` | | Every rate, oldest first |
| `POST /usage-events` | `{"eventId", "accountId", "executionId", "model", "inputTokens", "outputTokens", "occurredAt"?}` | 201 charge; 200 on a retry; 400 if the model has no rate |
| `POST /usage-events/{eventId}/corrections` | `{"correctionId", "amount", "reason"}` (amount is the target) | 201; 200 on a repeat |
| `POST /accounts/{accountId}/grants/{grantId}/corrections` | `{"correctionId", "amount", "reason"}` | 201; 200 on a repeat |
| `GET /accounts/{accountId}/balance` | | Balance |
| `GET /accounts/{accountId}/statement` | | Statement |
| `GET /accounts/{accountId}/executions/{executionId}` | | Execution cost |

Rates are tokens per 1,000 model tokens, up to 6 decimal places; amounts up to 9. Nothing is rounded: more decimal places are rejected.

## Limits (Phase 1)

- **No authentication** (out of scope in the PRD). The `X-Account-Id` header is trusted, not checked: anyone who edits the config can name another account, and the REST API is open to any caller. See [docs/phase-2.md](docs/phase-2.md).
- Usage for a model with no rate is rejected; the Agent Runtime reports it again once a rate is set (decision D27).
- Not tried: VS Code as an MCP client (left out by the owner to save time), and the MCP Inspector's web UI (its command-line mode was tried).
