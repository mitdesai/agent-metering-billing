# Decision log

Technical and product decisions for this build, newest last. Each entry says what was chosen, what else was considered, and why. Product gaps in the PRD and their defaults are in [assumptions.md](assumptions.md); when one is confirmed or changed, it gets an entry here.

## Decided

### D1. Java 21 with Spring Boot (2026-12-10)

- **Chosen:** Java 21, Spring Boot, built with the Maven wrapper so a reviewer needs only a JDK.
- **Considered:** Go (a single binary is the easiest thing to run, but it has no built-in decimal type) and Python (quickest to write).
- **Why:** it is the language I am most fluent in, so the four hours go to the problem and not the syntax. `BigDecimal` gives exact amounts, which the PRD's accuracy requirement depends on. There is an official MCP SDK for Java.

### D2. The assistant reaches the service through an MCP server (2026-12-12, settles O1)

- **Chosen:** an MCP server inside the service, so the Account Owner's own assistant calls tools on it.
- **Considered:** a REST API with an OpenAPI description for the assistant to call (no standard way for Claude Code or other clients to pick it up, and no MCP Inspector path); a built-in chat endpoint that calls an LLM (needs an API key, and the PRD says "their" assistant, not ours).
- **Why:** it fits UC-04 as written, needs no API key on our side, and is what the `.mcp.json` and MCP Inspector rows of the reviewer table assume.

### D3. Keep every reviewer path; Docker is the only one that may be cut (2026-12-12)

- **Chosen:** keep every row of the "How a reviewer runs it" table in CLAUDE.md. Docker is cut only if the time box forces it. Before starting the Docker setup, ask first.
- **Considered:** assume every reviewer has Claude Code and support that path only. Claude Code connects to the service but does not start it, so JDK 21 or Docker is needed either way, and the saving was about 50 to 75 minutes, half of it Docker.
- **Why:** the paths share one build. Apart from Docker, each is a small file, script or README section. The demo script and the recorded exchange also cover a reviewer who reads the repo without running it.

### D4. MCP over Streamable HTTP, served by the same process as the REST API (2026-12-12, settles O2)

- **Chosen:** Spring AI's MCP server starter for Spring MVC with `spring.ai.mcp.server.protocol=STREAMABLE`. The REST API and the `/mcp` endpoint share one port in one process. `.mcp.json` points Claude Code at the URL.
- **Considered:** stdio (Claude Code would launch the Java process itself: it needs a built jar at a known path, fits Docker poorly, and running the REST API alongside means two processes writing one database file); offering both (twice the setup and testing for no gain). Without the protocol property the starter uses SSE, which is deprecated.
- **Why:** one process serves every reviewer path, and there is a single writer to the embedded database. The endpoint has no authentication, which the PRD puts out of scope.
- **Consequence:** the service must be running before an MCP client connects. The README says so as its first step.

### D5. H2 in file mode, PostgreSQL compatibility on (2026-12-12, settles O3, confirms A17)

- **Chosen:** an embedded H2 database in a file under `./data/` (already in `.gitignore`), opened with `MODE=PostgreSQL`, with plain standard SQL in the schema. Tests use an in-memory H2 database. A fresh database means deleting `./data/`.
- **Considered:** SQLite. It has no exact decimal type: a `DECIMAL` column stores `0.1` as a binary float (checked: `0.1 + 0.2` gave `0.30000000000000004`, and `123456789.123456789` came back as `123456789.12345679`). It could work with amounts as TEXT and every sum done in Java, but that is a workaround that would have to be undone later, and its single writer is a different concurrency model from production. HSQLDB and Derby offered nothing more than H2. An embedded PostgreSQL library was rejected as test tooling that adds moving parts.
- **Why:** exact `DECIMAL` columns, pure Java with nothing to install, and the shortest step to PostgreSQL, which is what production would use (see [phase-2.md](phase-2.md)).

### D6. Plain SQL through Spring's `JdbcClient` (2026-12-12)

- **Chosen:** every query written out in SQL and run through `JdbcClient`; tables defined in `schema.sql`; rows mapped to Java records by hand.
- **Considered:** JPA/Hibernate (hides the SQL, and automatically writes back any change to a loaded entity, so a stray setter becomes a silent `UPDATE` to the ledger); Spring Data JDBC (`save()` inserts or updates depending on whether the ID is set, a subtle rule for an append-only table).
- **Why:** a reviewer can see in the code that the ledger is only ever inserted into and read (invariant 1). The cost is a few lines of mapping per table.

### D7. Resource-style REST API (2026-12-12, settles O4)

- **Chosen:** resource-style endpoints (`POST /accounts/{accountId}/grants`, `POST /models/{model}/rates`, `POST /usage-events`, `POST /usage-events/{eventId}/corrections`, `POST /accounts/{accountId}/grants/{grantId}/corrections`, `GET .../balance`, `.../statement`, `.../executions/{executionId}`, `GET /models/{model}/rates`). Errors as Spring `ProblemDetail` (400 invalid, 404 unknown, 409 conflict) with a plain explanation. Amounts as JSON numbers read straight into `BigDecimal`. The MCP tools call the same service classes as the controllers. Port 8080 by default, changed with `SERVER_PORT` or `--server.port`. The full sketch is in [design.md](design.md).
- **Considered:** command-style endpoints (`POST /grant`, `POST /report-usage`). They work, but are less familiar to a reviewer and read less like the PRD's nouns.
- **Why:** conventional, maps one-to-one onto the PRD's use cases, and keeps one code path for REST and MCP.

### D8. The balance is always computed from the ledger (2026-12-12, settles O5)

- **Chosen:** no stored balance. The balance is `SUM(amount)` over the account's ledger entries (exact on H2 `DECIMAL`); the statement adds a running balance while listing the entries.
- **Considered:** a stored balance on the account row (an `UPDATE`, row locking and a reconciliation test); a `balance_after` column on each entry (append-only, but each insert must lock the account to read the previous entry).
- **Why:** invariant 4 holds by construction, with no second copy to drift and no locking. Under A3 no write reads the balance first, so nothing needs it stored. A test still adds up the statement in a Java loop and compares it with the balance, including after the many-small-events run.

### D9. Read-only MCP tools, each connection bound to one account by a header (2026-12-12, settles O6)

- **Chosen:** three read-only tools, `get_balance()`, `get_statement()` and `get_execution_cost(executionId)`. None takes an account: the account comes from an `X-Account-Id` header in the connection settings (in `.mcp.json` for Claude Code), read on each request through Spring AI's transport context. A missing header, or one naming an account that does not exist, gives a tool error with a plain message. The tool results include the arithmetic (for example `12,500 × 2 / 1,000 = 25`), so the assistant reads the answer rather than calculating it. Grants, rates and corrections stay on the REST API.
- **Considered:** write tools (beyond FR-06, and the endpoint is unauthenticated); a `list_accounts()` tool (would show every account to whoever asks); the account as a tool argument (restricts nothing); the account in the URL query (works with any client, but less conventional and ends up in logs).
- **Why:** the user should see only their own account. Without authentication (out of scope) that cannot be enforced, but the assistant only ever sees one account, and the PRD's question ("why did *our* balance drop after run-17?") resolves without asking which account. In Phase 2 the header becomes a token the server maps to an account; the tools do not change.
- **Limit, stated in the README:** in Phase 1 the header is trusted, not checked. Anyone who edits the config can name another account. The REST read endpoints are open in the same way.
- **To verify during the build:** that the MCP Inspector can send a custom header (it can send a bearer token; a `--header` option has been proposed for its CLI). One report says a client dropped custom headers on tool calls. If the Inspector or a tested client cannot send the header, fall back to the account in the URL query.

### D10. Exact decimals with a stated limit: rates up to 6 places, amounts up to 9 (2026-12-12, confirms A1)

- **Chosen:** no rounding anywhere. A rate may have at most 6 decimal places; a charge is `tokens × rate ÷ 1,000`, computed by moving the decimal point three places, so it never needs more than 9. Every amount and rate column is `DECIMAL(38, 9)`. A grant, rate or correction with more decimal places than allowed is rejected with an explanation. A guard test stores a 9-decimal value and reads it back exactly. Amounts are shown without trailing zeros (43, not 43.000000000).
- **Considered:** whole tokens rounded per charge (breaks invariant 2 and the many-small-events test); whole tokens with remainders carried forward (complex, and fails invariant 8).
- **Why:** a database column has a fixed scale, and H2 can round a value with more decimal places silently on insert. Stating the limit and rejecting anything beyond it keeps every amount exact.

### D11. Usage without a rate is recorded, and priced when the rate is set (2026-12-12, changes A2)

- **Chosen:** a usage event for a model with no rate is recorded (event ID claimed, model tokens kept) with no charge. "Unpriced" is not a stored status: it is a usage event with no charge entry in the ledger. When the Operator sets a rate for that model (`POST /models/{model}/rates`), the same transaction charges every unpriced event for that model at the new rate, and the response lists the events it priced. Both writes take a lock on the model so that usage arriving while a rate is set is neither missed nor charged twice. Unpriced usage is not in the balance but is shown by the execution cost and the MCP tool ("1 event on model-b is not priced yet: no rate set"). A retry of an unpriced event is still recognised by its event ID.
- **Considered:** rejecting the report (the assumption's default). If the runtime gives up retrying, the usage is lost and nothing records that it happened, which is the PRD's "or not at all when one is lost". Charging zero (gives usage away silently).
- **Why:** nothing that ran is lost, the ledger stays append-only, and every charge still shows the rate used and when it was priced. Adds an estimated 30 to 45 minutes.
- **Effect on A7:** the rate that applies is the one in force when the report is received, or, if there was none, the first rate set afterwards.

### D12. A charge larger than the balance is recorded; the balance may go negative (2026-12-12, confirms A3)

- **Chosen:** the charge is recorded in full and the balance goes negative. The statement and the assistant show it as it is.
- **Considered:** rejecting the report (loses real usage, the problem D11 fixed, and needs a balance lock under simultaneous reports); charging only what is left and recording a shortfall (the ledger no longer says what the run cost, which breaks invariant 8).
- **Why:** the usage has already happened, so the ledger records it. Stopping overspending belongs before a run starts, in the runtime (see [phase-2.md](phase-2.md)).

### D13. Price at the rate in force when the report arrives; record when the usage happened for later (2026-12-12, confirms A7)

- **Chosen:** a usage event is priced at the rate in force when the report is received (or, per D11, the first rate set afterwards). Every rate change is a new row with the time it took effect; earlier rates are kept. Each charge records the rate it used (its ID and per-1,000 prices) and the input and output parts, so past charges are never recalculated and a price change never reprices them. A past charge that was wrong is fixed by a correction.
- **Provision for later:** the usage report accepts an optional `occurredAt` time (ISO-8601 with an offset) from the runtime. It is validated, stored and shown in the execution cost, and counts as part of the report when a retry is compared (A5), but Phase 1 does not price by it. The time the report was received is also stored. With both recorded, a later version can price by when the usage happened, and can find past charges whose rate differs from the one in force at `occurredAt` and issue corrections for them, from recorded data alone.
- **No schema change later:** the Phase 1 schema already holds everything the later rule needs. The usage event has `occurred_at` (nullable) and `received_at`. The rate has `effective_from` (set to the time it was recorded in Phase 1; a later version may allow an earlier time without a new column). The charge entry has the `rate_id` it used, the per-1,000 prices and the input and output parts, and a `pricing_basis` column (always `RECEIVED_AT` in Phase 1; `OCCURRED_AT` later), so every charge says which rule priced it. A repricing fix later is an ordinary correction entry with a reason. Switching rules is a code change only.
- **Considered:** pricing by when the usage happened now. Fairer for reports delayed across a price change, but it adds rules for reports dated before any rate and for rates set "as of" an earlier time, and it trusts the runtime's clock.
- **Why:** matches FR-02's "applies to usage reported afterwards", and the provision keeps the more accurate rule open without changing any recorded data.

### D14. The first usage report for an unknown account creates it (2026-12-12, changes A4)

- **Chosen:** a usage report for an account that does not exist yet creates the account and records the charge; the balance goes negative (D12) until a grant arrives. A malformed account ID (empty, or with characters outside the allowed set) is still rejected as a malformed report. A grant also creates an account (UC-01).
- **Considered:** rejecting the report (the assumption's default). Strict, but if the runtime gives up retrying the usage is lost silently, the gap D11 closed for models.
- **Why:** the model has already run, so the ledger records it. The PRD says usage comes from "a single trusted runtime", so its account IDs are real. A typo in the runtime would create a stray account, visible as one with usage and no grants.

### D15. A repeated event ID: first report wins; different details get a 409 (2026-12-12, confirms A5)

- **Chosen:** the first report is recorded (201). An identical repeat returns the original result marked as a repeat (200), recording nothing. A repeat with different details (account, execution, model, input tokens, output tokens or `occurredAt`) returns 409 with the original report, the fields that differ and an explanation, recording nothing; the conflict is written to the application log only. When two reports arrive at once, the unique constraint on the event ID lets one insert win; the other reads the winner's row and answers 200 or 409 by the same comparison.
- **Considered:** silent first-wins (hides a runtime bug); last-wins (breaks append-only and one charge per event ID).
- **Why:** the account is charged once, as the PRD requires, and the runtime learns that it sent conflicting data. The ledger records money movements, not rejected requests.

### D16. Event IDs are unique across all accounts (2026-12-12, confirms A6)

- **Chosen:** one event ID identifies one usage event across the whole service. A reuse of the same ID for another account is a mismatch under D15 and gets a 409.
- **Considered:** unique only within an account (every lookup and correction would need the account too, with no PRD reason for it).
- **Why:** the PRD's D4 says "a unique event ID" with no qualifier, and FR-05 identifies a charge by its usage event, so `POST /usage-events/{eventId}/corrections` works as sketched.

### D17. What counts as a valid rate (2026-12-12, confirms A8)

- **Chosen:** both the input and the output price are required on every rate change. Zero is allowed (a free or internal model, charged 0 and still shown). Fractional prices are allowed up to 6 decimal places (D10). Negative prices, non-numbers and an empty model name are rejected. Every rejection is a 400 with an explanation and leaves existing rates untouched. A zero rate prices waiting usage (D11) at 0.
- **Considered:** allowing a partial update of one price (needs rules for which earlier price carries over); rejecting zero (a free model would then have usage that can never be priced).
- **Why:** UC-02 asks for incomplete or invalid rates to be rejected, and a negative price would turn usage into credit.

### D18. Rates are quoted in tokens per 1,000 model tokens (2026-12-12, confirms A9)

- **Chosen:** a rate is `{inputPer1000, outputPer1000}`, the unit in the field names.
- **Considered:** per 1,000,000 model tokens (how most AI providers quote, but it does not match the PRD's example); per single model token (hard-to-read numbers that use up decimal places).
- **Why:** the only unit the PRD shows, so the worked example reads one-to-one. With 6 decimal places (D10) the smallest price is one billionth of a token per model token.

### D19. The Operator supplies the grant ID, with the same rules as event IDs (2026-12-12, changes A10, settles A15 for grants)

- **Chosen:** `POST /accounts/{accountId}/grants {grantId, amount}`. The grant ID is required and unique across the service. First wins; an identical repeat returns the original grant (200) and records nothing; a repeat with different details (account or amount) returns 409 and records nothing (as D15, D16). Corrections to a grant use this ID.
- **Considered:** a server-assigned ID (simplest, but a retried grant credits twice); an optional Operator ID with a server fallback (two code paths, and a grant without an ID can still double-credit).
- **Why:** it closes the retried-grant gap by reusing the rule already built for usage events: the same ID never moves money twice. It goes beyond the PRD's FR-01 example, which shows only an amount; the design notes this.

### D20. A correction gives a target amount and carries an Operator-supplied ID (2026-12-12, confirms A11, settles A15 for corrections)

- **Chosen:** `POST /usage-events/{eventId}/corrections` and `POST /accounts/{accountId}/grants/{grantId}/corrections`, body `{correctionId, amount, reason}`. `amount` is the target ("correct to 40"). Each correction is a new ledger entry for the target minus the current effective amount (the original plus every correction so far), so 43 → 40 → 38 shows as −43, +3, +2, each with its reason. The reason is required and cannot be blank. The correction ID follows the same rules as D15 and D19: unique, first wins, identical repeat returns 200 and records nothing, different details return 409. A correction locks the charge or grant it corrects, so two corrections at the same moment cannot both compute from the same starting amount.
- **Considered:** the Operator gives the difference (does not match FR-05's "to 40"); a target without a correction ID (a late retry of an earlier correction would silently undo a later one).
- **Why:** matches FR-05's wording, keeps retries safe, and the statement shows every step.

### D21. Rules for correction amounts (2026-12-12, confirms A12)

- **Chosen:** a correction to 0 is allowed (voids a charge or grant). A correction above the original is allowed (undercharging is a mistake too). A negative target is rejected (400). A target equal to the current effective amount is rejected (400, "nothing to correct"); an identical retry with the same correction ID still returns 200 (D20). A correction of a usage event that is not priced yet (D11) is rejected (409). A correction of an event or grant that does not exist is rejected (404). More than 9 decimal places is rejected (400, D10).
- **Considered:** recording zero-amount corrections (clutter that explains nothing).
- **Why:** every correction on the statement changes the amount for a stated reason, and no correction can turn usage into credit.

### D22. An execution's cost shows the original charges, the corrections and the net (2026-12-12, confirms A13)

- **Chosen:** for each usage event in the execution, the model, the input and output model tokens, the rate used, the arithmetic for each part and the original charge; then each correction with its amount and reason; then the net cost, which is the headline figure because it is what the account paid. Usage not priced yet (D11) is listed separately and is not in the cost. An execution with no usage events for the account gives a plain "no execution" error (UC-04).
- **Considered:** net only (hides that a correction happened, and why); original charges only (FR-06's literal wording, but it disagrees with the balance).
- **Why:** answers both "what did it cost" and "why", and agrees with the statement and the balance.

### D23. Execution IDs are unique only within an account (2026-12-12, confirms A14)

- **Chosen:** an execution is a label on usage events, not a separate record; "run-17 exists for acme" means acme has at least one usage event with that execution ID. Two accounts may each have a run-17; they are separate executions.
- **Several accounts, Phase 1:** a person who handles several accounts adds one MCP server entry per account, each with its own `X-Account-Id` header; the assistant sees one set of tools per account.
- **Several accounts, Phase 2:** the token maps to a user entitled to a set of accounts. The tools gain an optional `accountId`, checked against the entitlements (an account the user does not hold gives "not found"). A `list_my_accounts()` tool returns only the user's accounts. `get_execution_cost` with no account searches only the user's accounts: one match answers, several matches are returned labelled by account. This adds a users table and a user-to-account table and changes no existing table (in keeping with D13's rule).
- **Considered:** unique across all accounts (a new rejection for the runtime that the PRD does not ask for; its only gain is avoiding the "run-17 in two of my accounts" question in Phase 2).
- **Why:** the PRD defines an execution as "one run of an agent on behalf of an account", and with D9 the account always comes from the connection.

### D24. Retried grants and corrections are safe in Phase 1; the cut list changes (2026-12-12, settles A15)

- **Chosen:** A15's gap is closed by D19 (grant IDs) and D20 (correction IDs), which follow the same rule as usage events (D15). CLAUDE.md's cut list no longer names "idempotency keys for grants and corrections". It now reads: 1. MCP tools beyond balance, statement and execution cost; 2. pricing waiting usage when a rate is set (D11), falling back to rejecting usage for a model with no rate; 3. Docker, asking first (D3).
- **Considered:** leaving CLAUDE.md unchanged (it would name something that no longer exists as a separate piece).
- **Why:** the IDs are how grants and corrections are identified, and the duplicate check reuses the usage-event code, so cutting it would save little.

### D25. The statement is ordered by a database-assigned sequence number (2026-12-12, confirms A16)

- **Chosen:** every ledger entry gets the next value of one identity column when it is recorded, and the statement is sorted by it. The recorded time is shown but not used for ordering. Numbers can have gaps (a rejected request may use one before it rolls back); gaps are normal and the order is still stable.
- **Considered:** timestamp with an ID to break ties (same-millisecond entries, clocks that step back); a gap-free number per account (each write would lock the account, the cost D8 avoided).
- **Why:** never ties and never changes once assigned.

### D26. Data survives a restart (2026-12-12, confirms A17)

- Settled by D5: the ledger lives in an H2 file under `./data/`. A fresh database means stopping the service and deleting `./data/`.

### D27. Docker and D11 are cut now, to fit the time box (2026-12-12)

- **Chosen:** the build has 4 hours in all, including design and planning; 2.5 hours remained when this was decided, against an estimate of about 4 hours for the full design. Two items are cut before planning, following CLAUDE.md's cut order:
  - **D11 (pricing waiting usage)** is cut. Usage for a model with no rate is rejected with an explanation and records nothing, as assumption A2 first proposed; the runtime reports it again once a rate is set. D13's "or the first rate set afterwards" and D21's "unpriced" rule no longer apply.
  - **Docker** is cut. A reviewer needs JDK 21. This overrides the "cut only if time runs short" part of D3.
- **Considered:** cutting Docker only and deciding on D11 at a checkpoint (fits only if everything else runs faster than estimated); keeping everything (does not fit).
- **Why:** the anti-goals are wrong numbers and a repo that does not run; neither cut item protects against those. Both stay in [phase-2.md](phase-2.md).

### D28. The second MCP client is VS Code; the URL fallback is not pre-approved (2026-12-12)

- **Chosen:** the "another MCP client" row is tried with VS Code (an `.vscode/mcp.json` with the URL and the `X-Account-Id` header; its chat needs GitHub Copilot signed in). If VS Code cannot be used, the Claude desktop app through the `mcp-remote` bridge is the alternative. If any tested client or the MCP Inspector cannot send the header, the build stops and asks before moving the account into the URL (D9's fallback is not pre-approved).
- **Why:** VS Code is installed on the build machine and supports MCP over HTTP.

### D29. The builder captures the FR-06 exchange and runs the clean-clone check (2026-12-12)

- **Chosen:** the recorded exchange is captured from a real headless Claude Code run (`claude -p` with the FR-06 question) against the running server and saved unedited. The clean-clone check is run by a fresh agent that has not seen this conversation, following the README word for word. The owner reads both results. Code review stays in a separate session the owner runs.

### D30. JSON numbers are strict (2026-12-12, made during the build)

- **Chosen:** Jackson's coercion of scalars and its acceptance of decimals as whole numbers are turned off (`spring.jackson.mapper.allow-coercion-of-scalars=false`, `spring.jackson.deserialization.accept-float-as-int=false`). A token count sent as the string `"12500"` or as `12.5`, or an amount sent as a string, is a 400.
- **Considered:** Jackson's defaults, which accept `"12500"` and silently truncate `12.5` tokens to `12`.
- **Why:** a truncated token count is a wrong charge with no error, which breaks invariant 2 and the PRD's "a malformed report is rejected".

### D31. A repeat returns the original charge with the current balance (2026-12-12, made during the build)

- **Chosen:** an identical retry (D15) returns the original charge, rate and parts, marked as a repeat, with the account's balance as it is now.
- **Considered:** the balance as it was right after the first report. That would need a stored balance per entry, which D8 rules out.
- **Why:** the balance is always computed from the ledger (D8). A retry's balance may differ from the first response's if other entries were recorded in between.

### D32. `occurredAt` is compared as an instant (2026-12-12, made during the build)

- **Chosen:** when a retry is compared with the original (D15), `occurredAt` matches if it is the same moment, even written with another offset (`10:00+02:00` equals `08:00Z`). It is stored and compared to the microsecond, which is what the database keeps.
- **Considered:** comparing the text as sent (a retry through a different client library could then be a false 409).
- **Why:** it is the same report, so it is a repeat.

### D33. A grant correction under the wrong account is a 404 (2026-12-12, made during the build)

- **Chosen:** `POST /accounts/{accountId}/grants/{grantId}/corrections` returns 404 ("No grant 'X' for account 'Y'") when the grant exists but belongs to another account.
- **Considered:** finding the grant by its ID alone and ignoring the account in the path.
- **Why:** the path names the account, so a grant that is not that account's is not found there. It also avoids correcting another account's grant by mistake.

### D34. The demo's IDs end in the account name (2026-12-12, made during the build)

- **Chosen:** `scripts/demo.sh [account]` uses `grant-1-<account>`, `evt-1-<account>` and `corr-1-<account>`, not the fixed `grant-1`, `evt-1`, `corr-1` that design section 10 proposed. The execution is still `run-17`.
- **Considered:** fixed IDs. Event, grant and correction IDs are unique across all accounts (D16, D19, D20), so `scripts/demo.sh another-account` would get 409s.
- **Why:** the demo works for any account on the same database.

### D35. Numbers are limited to 29 digits before the decimal point (2026-12-12, from code review F1)

- **Chosen:** a grant, rate or correction target with more than 29 digits before the decimal point, or a usage report whose charge would have more, is rejected with a 400 ("... is too large"). This is what `DECIMAL(38, 9)` can hold (D10). The check runs before anything is written.
- **Considered:** leaving it to the database, which failed the insert and returned an unexplained 500.
- **Why:** the PRD asks for invalid input to be "rejected with an explanation".

### D36. Docker added after the code review (2026-12-12, reverses the Docker part of D27)

- **Chosen:** a multi-stage `Dockerfile` (build with the Maven wrapper on `eclipse-temurin:21-jdk`, run on `eclipse-temurin:21-jre`) and `docker run -p 8080:8080 -v metering-data:/app/data`. Tried: the demo, the FR-06 question and a restart on the same volume.
- **Why:** the build finished well inside the time box, and code review F3 pointed out that "cut for time" no longer matched the time spent.

### D37. A correction reason is limited to 500 characters (2026-12-12, found after submitting)

- **Chosen:** a correction whose reason is longer than 500 characters is rejected with a 400 ("reason is too long"). This is the length of the `reason` column. The check runs before anything is written.
- **Considered:** leaving it to the database, which failed the insert and returned an unexplained 500. Nothing was recorded either way.
- **Why:** the PRD asks for invalid input to be "rejected with an explanation". This is the same fault as F1 (D35) on the one free-text field, and both the design review and the code review missed it. It was found on the evening of 2026-12-12, after the repository was sent.

## Open questions

None. O1 to O6 were settled in the design session of 2026-12-12 (D2 to D9), and every assumption A1 to A17 is confirmed or changed above. The mapping is in [assumptions.md](assumptions.md).
