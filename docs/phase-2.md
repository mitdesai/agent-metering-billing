# Phase 2

What I would build next, in order, and why. This answers the PRD's open question Q1: "What are the most valuable additions once the core loop works?"

## How I ranked them

Correctness comes first. This service is not being deployed yet, so the most valuable work is whatever closes a gap in the promise Phase 1 already makes: every agent run charged exactly once, and every number explainable. After that comes what it needs before anyone can rely on it, then what makes it more useful, then refinements.

| Rank | Addition | Kind |
| --- | --- | --- |
| 1 | Stop losing usage | Closes a gap in the Phase 1 promise |
| 2 | Authentication and per-account access | Needed before real use |
| 3 | PostgreSQL instead of an embedded H2 file | Needed before real use |
| 4 | Statement queries that fit an assistant | Keeps FR-06 working as accounts grow |
| 5 | Spend limits checked before a run | New value for the Account Owner |
| 6 | Price usage by when it happened | Refinement |
| 7 | An Operator MCP server | Convenience |
| 8 | Balance snapshots for long ledgers | Performance, not needed yet |

## 1. Stop losing usage

The PRD's problem statement says the same run "gets counted twice when a report is retried, or not at all when one is lost". Phase 1 fixed the first half: a repeated event ID never charges twice. The second half is still open in two places.

**Usage for a model with no rate.** Phase 1 rejects the report (decision D27), so if the runtime gives up retrying, the usage is lost and nothing records that it happened. The fix was designed and agreed (decision D11), then cut to fit the time box. The design: record the event with no charge ("unpriced" is a usage event with no charge entry, not a status column); when a rate is set, the same transaction charges every unpriced event for that model, with a lock on the model so usage arriving at that moment is charged exactly once; show unpriced usage in the execution cost and the statement.

**Reports that never arrive.** Safe retries only help while the runtime keeps retrying. If it crashes before sending a report, the service has no way to know usage is missing. The fix: the runtime declares an execution closed and says how many usage events it sent. The service compares that with what it recorded and flags a shortfall, so a gap is visible to the Operator and to the assistant ("run-17 reported 3 of 4 events").

This is first because it is the only item where Phase 1 can give a wrong answer without anyone seeing it.

## 2. Authentication and per-account access

Phase 1 binds each MCP connection to one account through an `X-Account-Id` header that is trusted, not checked (decision D9), and the REST API is open to any caller, as the PRD allows. Anyone who can reach the service can read any account or grant themselves credit.

Next step: the header becomes a token issued per account and checked by the server, so an Account Owner can only see their own account. The Operator and the Agent Runtime get their own credentials for the write endpoints. The MCP tools already take no account argument, so they do not change.

Two things come with it:

- **Who made each change.** A correction records its reason but not who made it. With credentials, every grant and correction records the Operator behind it, which completes the trail the PRD asks for.
- **Several accounts for one person.** The token maps to a user entitled to a set of accounts. The tools gain an optional `accountId`, checked against the entitlements; `list_my_accounts()` returns only the user's accounts; `get_execution_cost` with no account searches only the user's accounts and labels matches by account when an execution ID exists in more than one (decision D23). This adds a users table and a user-to-account table and changes no existing table.

It also closes a small leak found in code review: the 409 for an event ID reused by another account shows the original report, including the other account's ID.

## 3. PostgreSQL instead of an embedded H2 file

Phase 1 stores the ledger in an embedded H2 file so a reviewer needs nothing installed (decision D5). Losing that file means losing every balance. A production ledger needs a server database: backups, replication, point-in-time recovery, and many writers on more than one machine.

PostgreSQL is the natural target: its `NUMERIC` type is exact, like H2's `DECIMAL`. Phase 1 runs H2 in PostgreSQL compatibility mode with standard SQL, so the move should be mostly a driver, a connection URL and a review of the schema.

## 4. Statement queries that fit an assistant

`get_statement` returns every entry on the account. In code review, an account with 2,000 entries produced a statement of about 464 KB, which is more than an assistant can usefully read in one answer. FR-06 works today because the demo account has three entries.

Next step: a date range and paging on the statement, and a summary tool that totals charges by execution or by model, so "why did the balance drop last week?" is answered from a few lines and the assistant asks for detail only where it needs it.

This sits above spend limits because it protects a Phase 1 requirement, where spend limits add a new one.

## 5. Spend limits checked before a run

Phase 1 records every charge even if it takes the balance negative (decision D12), because the usage has already happened. Nothing stops an account from overspending. To stop it, the runtime would ask before starting a run whether the account may spend: a credit limit, or a hold on an estimated amount that is released when the run is charged.

## 6. Price usage by when it happened

Phase 1 prices a usage event at the rate in force when the report arrives (decision D13), so a report delayed across a price change gets the newer price. Phase 1 already stores the runtime's optional `occurredAt` and the time each report was received. Next step: price by the rate in force at `occurredAt` when it is given, and run a check over past charges that finds any whose rate differs from the one in force at `occurredAt` and proposes a correction for each, with the reason.

It is cheap because the columns exist, and low on the list because it affects only reports delayed across a price change.

## 7. An Operator MCP server

In Phase 1 the Operator grants credit, sets rates and corrects charges through the REST API, and the MCP tools are read-only for the Account Owner (decision D9). If Operators want to do this through an assistant, the right shape is a separate MCP server with Operator credentials, not write tools on the Account Owner's connection. It depends on item 2.

## 8. Balance snapshots for long ledgers

Phase 1 computes the balance by adding up every ledger entry for the account (decision D8). That is exact and cannot drift, but the cost grows with the ledger. In code review a balance read on a 2,000-entry account took about 3 ms, so this is not needed yet. When it is: a periodic snapshot (balance as of entry N), with the live balance computed as the snapshot plus the entries after it, and a check that recomputes from the start and compares.

## Already done

**Docker** was listed here, then added in Phase 1 after the code review (decision D36): a multi-stage `Dockerfile` and `docker run -p 8080:8080 -v metering-data:/app/data`, tried end to end.
