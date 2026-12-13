# Design: Agent Metering & Billing

> **Note:** decisions D30 to D36 were made after this document was written, during the build and after the code review, and are not reflected below. They include Docker being restored (D36), which section 10 still shows as cut. See [decisions.md](decisions.md).

Written 2026-12-12, before any code. The requirements are the PRD ([prd/agent-metering-billing-prd.pdf](prd/agent-metering-billing-prd.pdf), FR-01 to FR-06). Every choice below points to its entry in [decisions.md](decisions.md) (D1 to D26), where the alternatives and reasons are. Ideas for later are in [phase-2.md](phase-2.md).

## 1. What this is and why

Teams run AI agents that call different models. Today usage is scattered across logs, a bill is assembled by hand, a wrong number is fixed by editing it (so the original is lost), and a retried report is counted twice or a lost one not at all.

This service records what each agent run consumed, charges the account for it in tokens exactly once, keeps every change to a balance as a permanent entry, and lets the Account Owner ask their own AI assistant what was charged and why.

**Success** is the PRD's worked example passing end to end, and an AI assistant answering "why did our balance drop after run-17?" with the model tokens and the charge.

## 2. Goals, non-goals, anti-goals

**Goals (Phase 1, FR-01 to FR-06):** grant credit; set model rates and keep their history; record usage once per event ID; show the balance and statement; correct a charge or grant without erasing it; answer balance and charge questions through an AI assistant.

**Non-goals:** authentication and access control, real money, invoices, several currencies (PRD section 8). Anything else goes in `phase-2.md`, not into the code.

**Anti-goals.** The build has failed, even if it runs, if any of these happen:

- An amount is rounded, or passes through a `double` or `float`.
- A ledger row is updated or deleted.
- One event ID (or grant ID, or correction ID) moves money twice.
- A charge cannot be explained from recorded data alone.
- A reviewer cannot run it from a clean clone by following the README.
- The code is clever where it could be plain. It will be walked through line by line.

## 3. Constraints

- 4 hours in all, including design and planning; 2.5 hours remained when planning began. To fit, Docker and D11 (pricing waiting usage) were cut before planning (D27). Any further cut follows CLAUDE.md ("Time box").
- Java 21, Spring Boot, Maven wrapper (D1). Check current Spring Boot and Spring AI documentation for versions and method names when planning; do not rely on memory.
- Test first. Plain loops and `if` statements over streams and lambdas where they read as well.
- One process, nothing else to install, no API key (CLAUDE.md, "How a reviewer runs it").

## 4. Approaches considered

The overall shape came from settling O1 to O6 one at a time.

| Question | Chosen | Main alternatives and why not |
| --- | --- | --- |
| How the assistant reaches the service (D2) | An MCP server inside the service | REST plus OpenAPI (no standard client pickup, no MCP Inspector path); a built-in chat endpoint (needs an API key; the PRD says "their" assistant) |
| MCP transport (D4) | Streamable HTTP from the same process as the REST API | stdio (client launches a second JVM writing to the same file; needs a built jar at a known path) |
| Storage (D5) | H2 file, PostgreSQL mode | SQLite (no exact decimal: `0.1 + 0.2` gave `0.30000000000000004`); embedded PostgreSQL (test tooling, moving parts) |
| Data access (D6) | Plain SQL through `JdbcClient` | JPA (silent `UPDATE` from automatic write-back breaks append-only); Spring Data JDBC (`save()` may update) |
| API style (D7) | Resource-style REST | Command-style endpoints |
| Balance (D8) | Always computed from the ledger | Stored on the account, or a running balance per entry (both need locking and a drift check) |
| MCP tools (D9) | Three read-only tools, account bound to the connection by a header | Write tools; `list_accounts()` (shows every account); account as a tool argument |

## 5. Architecture

One Spring Boot application, one process, one port (default **8080**).

```
 Operator ──curl──┐
 Agent Runtime ───┼─► REST controllers ──┐
                  │                      ├─► services (all the rules) ──► repositories (JdbcClient, plain SQL) ──► H2 file ./data/
 AI assistant ──► /mcp (Streamable HTTP)─┘
                  MCP tools (read-only)
```

- **Controllers and MCP tools are thin.** They translate requests into service calls and service results into responses. All business rules live in the service classes, so REST and MCP give the same answers (D7).
- **Repositories** contain only `insert` and `select` SQL against the ledger tables. No `update` or `delete` statement exists for them anywhere in the code (D6, invariant 1).
- **Port:** 8080, changed with `SERVER_PORT=9090 ./mvnw spring-boot:run` or `./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=9090`. The README and `.mcp.json` state it.
- **MCP:** Spring AI's MCP server starter for Spring MVC with `spring.ai.mcp.server.protocol=STREAMABLE` (without it the starter falls back to deprecated SSE). Endpoint `/mcp`. The `X-Account-Id` header is read through the transport's context extractor and handed to the tools (D9). Exact class and method names to be confirmed against the current Spring AI docs at planning time.

## 6. Domain rules

### 6.1 Amounts (D10, D18)

- `BigDecimal` for every amount and rate. Never `double`, `float` or rounding.
- A rate is `{inputPer1000, outputPer1000}`: tokens per 1,000 model tokens, at most **6** decimal places.
- A charge part is `modelTokens × rate`, then the decimal point moved left three places (`movePointLeft(3)`). This is always exact. A charge never has more than **9** decimal places.
- Grant amounts and correction targets: at most 9 decimal places.
- Every amount and rate column is `DECIMAL(38, 9)`. Input with more decimal places than allowed is **rejected with an explanation**, never rounded. (H2 can round silently on insert; the limit prevents that, and a guard test proves it.)
- Amounts in responses have trailing zeros stripped: `43`, not `43.000000000`. They are JSON numbers, read from requests straight into `BigDecimal`.

### 6.2 Identifiers

| ID | Supplied by | Unique across | Rule |
| --- | --- | --- | --- |
| Event ID | Agent Runtime | All accounts (D16) | Same ID never charges twice (D15) |
| Grant ID | Operator | All accounts (D19) | Same ID never credits twice |
| Correction ID | Operator | All accounts (D20) | Same ID never corrects twice |
| Execution ID | Agent Runtime | One account (D23) | A label on usage events, not a record |
| Account ID | Operator or Runtime | — | Created by the first grant or usage report (D14) |
| Model name | Operator or Runtime | — | Named by a rate or a usage report |

**Repeat rule, shared by event, grant and correction IDs (D15, D19, D20):** the first request with an ID is recorded (201). A later request with the same ID and identical details returns the original result marked as a repeat (200) and records nothing. A later request with the same ID and different details returns 409 with the original, the fields that differ and an explanation, and records nothing; the conflict is written to the application log. When two arrive at once, the database's unique constraint lets one insert win; the loser reads the winner's row and answers 200 or 409 by the same comparison. This is one piece of code used three times.

### 6.3 Grants (FR-01, D19)

`{grantId, amount}`. Amount required, greater than zero, at most 9 decimal places. Creates the account if it does not exist. Records one ledger entry of `+amount`.

### 6.4 Rates (FR-02, D13, D17)

`{inputPer1000, outputPer1000}` for a named model. Both required. Zero allowed, fractional allowed (up to 6 places), negative rejected. Each rate change is a **new row** with `effective_from` set to the time it was recorded; earlier rows are never touched (invariant 7). The rate in force is the latest row for the model.

### 6.5 Usage (FR-03, D12, D13, D14, D27)

`{eventId, accountId, executionId, model, inputTokens, outputTokens, occurredAt?}`.

1. Validate. Every field but `occurredAt` is required. Token counts are whole numbers, zero or more. `occurredAt`, if given, is ISO-8601 with an offset. A malformed report is rejected (400) and records nothing.
2. Apply the repeat rule on the event ID.
3. Create the account if it does not exist (D14).
4. Record the usage event, with `received_at`.
5. Record a charge entry (see 6.7), even if it takes the balance below zero (D12).

Steps 2 to 5 run in one transaction. If the model has no rate in force, the report is rejected (400, "No rate is set for model 'model-b'. Set a rate, then report the event again.") before step 3, so it records nothing and creates no account (D27, as assumption A2 first proposed; the agreed "record now, price later" design is in phase-2.md).

**Which rate applies (D13):** the rate in force when the report is received. `occurredAt` is stored and shown but not used for pricing in Phase 1. Each charge records `pricing_basis = RECEIVED_AT`. Pricing by `occurredAt` later is a code change only: the columns already exist.

### 6.6 Corrections (FR-05, D20, D21)

`{correctionId, amount, reason}` against a usage event's charge or a grant. `amount` is the **target** ("correct to 40").

- Current effective amount = the original charge or grant plus every correction to it so far.
- Recorded entry = the signed difference that moves the balance from the current to the target. For a charge of 43 corrected to 40 that is `+3`; for a grant of 1,000 corrected to 900 that is `-100`.
- The correction locks the corrected item first (`select ... for update` on the usage event or the grant's entry), so two corrections at once cannot compute from the same starting amount.
- Rules: target 0 allowed (void). Target above the original allowed. Negative target: 400. Target equal to the current effective amount: 400, "nothing to correct" (an identical retry with the same correction ID is still a 200 repeat). Unknown event or grant: 404. Reason blank or missing: 400. More than 9 decimal places: 400.

### 6.7 What a charge entry records (invariant 8)

The usage event it charges, the rate row used, the input and output prices per 1,000, the input part, the output part, the total, `pricing_basis`, and when it was recorded. A charge is explained by reading these, never by recalculating with today's rate.

### 6.8 Balance, statement and execution cost (FR-04, FR-06, D8, D22, D25)

- **Balance** = `SUM(amount)` over the account's ledger entries. Not stored. Exact on `DECIMAL`.
- **Statement** = the account's ledger entries ordered by sequence number, each with type, signed amount, recorded time, the item it relates to (event ID, execution, model; or grant ID; or the corrected item), the reason for a correction, and a running balance computed in a plain loop. Gaps in sequence numbers are normal.
- **Execution cost** for an account and execution ID: each usage event with model, input and output model tokens, rate used, the arithmetic for each part, and the original charge; then each correction with amount and reason; then the **net cost** (the headline figure). No usage events for that execution in that account: "no execution" error.

## 7. Data model

H2, file `./data/metering` (URL `jdbc:h2:file:./data/metering;MODE=PostgreSQL`). Tables created by `schema.sql` on start-up, with `create table if not exists` so the file survives restarts. Tests use an in-memory database. Column types are standard SQL so the schema ports to PostgreSQL (phase 2).

```
account        id (PK), created_at
rate           id (identity PK), model, input_per_1000 DECIMAL(38,9), output_per_1000 DECIMAL(38,9),
               effective_from, recorded_at
usage_event    event_id (PK), account_id (FK), execution_id, model, input_tokens BIGINT, output_tokens BIGINT,
               occurred_at NULL, received_at
               index (account_id, execution_id)
ledger_entry   seq (identity PK), account_id (FK), entry_type (GRANT | CHARGE | CORRECTION),
               amount DECIMAL(38,9) signed, recorded_at,
               -- GRANT:      grant_id (unique)
               -- CHARGE:     event_id (unique, FK), rate_id (FK), input_per_1000, output_per_1000,
               --             input_part, output_part, pricing_basis
               -- CORRECTION: correction_id (unique), corrects_event_id NULL, corrects_grant_id NULL,
               --             target_amount, reason
```

Columns that do not apply to an entry type are null; a check constraint per type keeps the right ones filled. The unique constraints on `grant_id`, `event_id` (in both tables) and `correction_id` are what make the repeat rule safe under concurrency.

Phase 2 changes (authentication, users, pricing by `occurredAt`) add tables or use existing columns; none changes an existing table (D13, D23).

## 8. REST API (D7)

All request and response bodies are JSON. Errors use Spring's `ProblemDetail` (RFC 9457) with a plain-English `detail`: 400 invalid or malformed, 404 unknown, 409 conflict.

| Method and path | Body | Success |
| --- | --- | --- |
| `POST /accounts/{accountId}/grants` | `{grantId, amount}` | 201 grant and balance; 200 on repeat |
| `POST /models/{model}/rates` | `{inputPer1000, outputPer1000}` | 201 rate |
| `GET /models/{model}/rates` | — | 200 every rate, oldest first |
| `POST /usage-events` | `{eventId, accountId, executionId, model, inputTokens, outputTokens, occurredAt?}` | 201 charge (input part, output part, rate used, balance); 200 on repeat; 400 if the model has no rate |
| `POST /usage-events/{eventId}/corrections` | `{correctionId, amount, reason}` | 201 correction and balance; 200 on repeat |
| `POST /accounts/{accountId}/grants/{grantId}/corrections` | `{correctionId, amount, reason}` | 201; 200 on repeat |
| `GET /accounts/{accountId}/balance` | — | 200 |
| `GET /accounts/{accountId}/statement` | — | 200 |
| `GET /accounts/{accountId}/executions/{executionId}` | — | 200 execution cost |

Unknown account on a `GET`: 404.

## 9. MCP tools (D9, D22, D23)

Read-only. None takes an account: it comes from the `X-Account-Id` header on the connection.

| Tool | Returns |
| --- | --- |
| `get_balance()` | The balance |
| `get_statement()` | The statement as in 6.8 |
| `get_execution_cost(executionId)` | The execution cost as in 6.8, including the arithmetic (`12,500 × 2 / 1,000 = 25`) |

Each tool's description tells the assistant what it answers ("why did the balance drop after a run" → `get_execution_cost`). Results are JSON text with clear field names plus the arithmetic as text, so the assistant reads the answer rather than calculating it. A missing header, an unknown account or an unknown execution returns a tool error with a plain message, for example "This connection is for account 'acme2', which does not exist."

**Limit (stated in the README):** the header is trusted, not checked. Anyone who edits the config can name another account; the REST read endpoints are open the same way. Authentication is out of scope (PRD section 8).

**To verify early in the build:** that Claude Code, the MCP Inspector and VS Code (the second client, D28) send the header on every tool call. If one cannot, **stop and ask** before moving the account into the URL (`/mcp?account=acme`); that fallback is not pre-approved (D28).

## 10. How a reviewer runs it (D3, D27, D28, D29)

| Reviewer has | What is delivered |
| --- | --- |
| Only a JDK 21 | `./mvnw spring-boot:run` starts REST and MCP on port 8080. |
| Docker, no JDK 21 | **Cut for time (D27).** The README says JDK 21 is required; Docker is in phase-2.md. |
| No assistant | `./mvnw test`, and `scripts/demo.sh` (bash and curl), which plays the worked example and prints the balance after each step: 1,000, 957, 960. |
| Claude Code | `.mcp.json` in the repo root: `{"mcpServers": {"metering": {"type": "http", "url": "http://localhost:8080/mcp", "headers": {"X-Account-Id": "acme"}}}}`. |
| Another MCP client | The README gives the URL, the transport (Streamable HTTP) and the header, with a `.vscode/mcp.json` example. Tried with VS Code (D28). |
| No LLM | The README shows how to connect the MCP Inspector (needs Node), set the header and call each tool, and links a recorded exchange of the FR-06 question captured unedited from a real headless Claude Code run (`claude -p`) against the running server (`docs/fr-06-exchange.md`, D29). |
| (all rows) | The clean-clone check is run by a fresh agent that has not seen this conversation, following the README word for word (D29). |

The README lists exact prerequisites (JDK 21; bash and curl for the demo; Node for the Inspector), the port and how to change it, how to reset the database (stop, delete `./data/`), the trusted-header limit, and the time actually spent.

**Demo script:** uses account `acme`, grant ID `grant-1`, event ID `evt-1`, correction ID `corr-1`, so its result is what the `.mcp.json` connection asks about. Because the IDs are fixed, a second run is all repeats and the balance stays at 960; the script detects an account that already has entries and says to reset the database or pass another account name as an argument.

## 11. Tests

Each invariant in CLAUDE.md has at least one test. Tests run against an in-memory H2 through the service layer, plus a few through HTTP.

| Test | Proves |
| --- | --- |
| Worked example: grant 1,000; rate 2/6; 12,500 in and 3,000 out → 43 and 957; correct to 40 → 960 | The PRD acceptance test (first test written) |
| Many small events (for example 1,000 × 100 input tokens at 2 per 1,000) equal a hand-calculated total | Invariant 2, PRD accuracy requirement |
| Guard: a 9-decimal amount stored and read back exactly; 7-decimal rate rejected, not rounded | Invariant 2, D10 |
| Same event reported many times, including from parallel threads → one charge | Invariant 3 (the retry test) |
| Same event ID with different details → 409, nothing recorded | D15 |
| Same for grant IDs and correction IDs | D19, D20 |
| Balance equals the statement added up in a Java loop, after every scenario | Invariant 4 |
| Every rejected request leaves every table unchanged | Invariant 5 |
| After any sequence of operations, every earlier ledger row is unchanged | Invariant 1 |
| Correction is a new entry; original unchanged on the statement; reason shown | Invariant 6 |
| Rate change keeps the earlier rate; an earlier charge still shows its rate | Invariant 7 |
| Every charge's parts recomputed from its recorded rate and tokens equal its amount | Invariant 8 |
| Usage for a model with no rate is rejected and records nothing, not even the account | D27, invariant 5 |
| Two corrections at once on one charge end at the right amount | D20 |
| Correction rules (zero, above original, negative, same, unknown) | D21 |
| MCP tools: balance, execution cost with arithmetic, unknown execution message, missing header | FR-06, D9 |

## 12. Build order constraints (my calls)

- **Check the header first.** Before building the tools, a minimal MCP endpoint is connected from Claude Code, the MCP Inspector and the second client, to confirm each sends `X-Account-Id` on every tool call. A late switch to the URL fallback would touch every MCP deliverable.
- **Build the worked example first**, then the repeat rule, then corrections, then MCP, then the demo script and README, then the reviewer checks. A checkpoint after each step compares time used against the 2.5 hours left.

## 13. Left to the builder

- Spring Boot and Spring AI versions, and exact class and method names, taken from current documentation at planning time.
- Package layout, class names, JSON field names beyond those above.
- The allowed character set and length for IDs (something like letters, digits, `.`, `_`, `-`, `:`, up to 100 characters).
- Exact wording of error messages and tool descriptions.
- The FR-06 exchange is captured from a real session, never written by hand.
