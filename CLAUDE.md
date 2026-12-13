# Agent Metering & Billing

A time-boxed build (about 4 hours) from a PRD. The service records what AI agent runs consume, charges accounts for it in tokens, and lets an AI assistant answer what was charged and why.

## Read first

1. `docs/prd/agent-metering-billing-prd.pdf`: the requirements. FR-01 to FR-06 are the whole scope. The PRD is kept out of git (see `.gitignore`), so it is only in my local copy.
2. `docs/assumptions.md`: gaps in the PRD and the default chosen for each.
3. `docs/decisions.md`: what is decided and what is still open.

## Stack

- Java 21, Spring Boot 4.2.0, Spring AI 2.1.0 (MCP server over Streamable HTTP), H2 in a file, Maven wrapper.
- `./mvnw test` runs the tests and `./mvnw spring-boot:run` starts the service on port 8080. `docker build` and `docker run` (see the README) do the same without JDK 21. Update this section if that changes.
- Check the current documentation for Spring Boot and the MCP Java SDK before using an API. Do not rely on memory for versions or method names.

## Invariants

Each of these comes from the PRD and each needs a test. Do not weaken one to make something else pass.

1. **The ledger is append-only.** No entry is ever updated or deleted.
2. **Amounts are exact.** `BigDecimal` everywhere an amount or a rate appears. Never `double` or `float`, and no rounding of a charge.
3. **One charge per event ID.** However many times a usage event is reported, including at the same moment, the account is charged once.
4. **The balance equals the sum of the account's ledger entries.** If a balance is stored, a test recomputes it from the history and compares.
5. **A rejected request records nothing.** No partial writes.
6. **A correction is a new entry with a reason.** The original stays on the statement unchanged.
7. **Earlier rates are kept when a rate changes.**
8. **Every charge can be explained from recorded data alone:** the event, the model tokens, and the rate that applied.

The PRD's worked example is the first acceptance test: grant 1,000; rate 2 in and 6 out per 1,000 model tokens; 12,500 in and 3,000 out gives a charge of 43 and a balance of 957; correcting that charge to 40 gives 960.

## How to work here

- **Design choices are mine.** Give options with a recommendation and wait for my decision. Record the outcome in `docs/decisions.md`.
- **Phase 1 only.** Authentication, real money and several currencies are out of scope. Do not add features; put ideas for later in `docs/phase-2.md`.
- **Test first.** Write the failing test, then the code.
- **Keep the code simple and readable.** I will walk through every line with a reviewer. Prefer plain loops and if statements where they read as well as a stream or a lambda. No clever tricks.
- **Review happens in a separate session.** Do not review or approve your own work.
- **Commit only when I ask.** One logical step per commit, so the history reads PRD, design, plan, code, review.

## Where documents go

| File | Contents |
| --- | --- |
| `docs/design.md` | The design, written before any code |
| `docs/plan.md` | The implementation plan |
| `docs/decisions.md` | Decision log |
| `docs/assumptions.md` | PRD gaps and defaults |
| `docs/phase-2.md` | What I would build next and why (the PRD's open question Q1) |

## How a reviewer runs it

I do not know what the reviewer has installed. They may have only Claude Code, a different MCP client, or no assistant at all. The README must cover each case, and each must be tried before the work is called done.

| Reviewer has | What must work |
| --- | --- |
| Only a JDK 21 | `./mvnw spring-boot:run` starts everything. One process, no other install, no API key. |
| No JDK 21, but Docker | A documented Docker command starts the same thing. |
| No assistant | `./mvnw test` passes, and a demo script plays the PRD's worked example through the API and prints the balances (1,000, then 957, then 960). This proves FR-01 to FR-05 without any AI involved. |
| Claude Code | A `.mcp.json` committed in the repo root, so opening Claude Code in the repo offers the server with no manual setup. |
| Another MCP client | The README gives the connection details to paste into that client. |
| No LLM at all | The README shows how to call the tools with the MCP Inspector, and includes a recorded exchange of the FR-06 example question so the result can be seen without running it. |

The README lists the prerequisites exactly and says which port is used and how to change it.

## Time box

If the build runs behind, cut in this order:

1. MCP tools beyond balance, statement and execution cost.
2. Pricing waiting usage when a rate is set (decision D11). If cut, usage for a model with no rate is rejected instead, as assumption A2 first proposed.
3. The Docker path, last, because it is the fallback for a reviewer without JDK 21. Ask before starting it (decision D3).

Grant and correction IDs are not on this list: they are how grants and corrections are identified (decisions D19, D20).

Never cut: the worked-example test, the retry test, the demo script, the `.mcp.json`, and README instructions that work from a clean clone.

## Done means

- All tests pass.
- An AI assistant, asked "why did our balance drop after run-17?", answers with the model tokens and the charge.
- **The clean-clone check passes.** Clone the repo into an empty folder and follow the README word for word, with a fresh database, in a session that has not seen this repo. Every row of the table above that was not cut is tried this way.
