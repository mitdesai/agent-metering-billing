# Phase 2

What I would build next, and why. This answers the PRD's open question Q1. Items are added as they come up during the build; the order is settled at the end.

## Candidates

### PostgreSQL instead of an embedded H2 file

Phase 1 stores the ledger in an embedded H2 file so a reviewer needs nothing installed (decision D5). A production ledger needs a server database: backups, replication, point-in-time recovery, and many writers on more than one machine. Losing the H2 file means losing the ledger.

PostgreSQL is the natural target: its `NUMERIC` type is exact, like H2's `DECIMAL`. Phase 1 runs H2 in PostgreSQL compatibility mode with standard SQL, so the move should be mostly a driver, a connection URL and a review of the schema.

### Balance snapshots for long ledgers

Phase 1 computes the balance by adding up every ledger entry for the account (decision D8). That is exact and cannot drift, but the cost grows with the ledger. Next step: a periodic snapshot (balance as of entry N), with the live balance computed as the snapshot plus the entries after it, and a check that recomputes from the start and compares.

### Authentication and per-account access

Phase 1 binds each MCP connection to one account through an `X-Account-Id` header that is trusted, not checked (decision D9), and the REST API is open to any caller, as the PRD allows. Next step: the header becomes a token issued per account and checked by the server, so an Account Owner can only see their own account; the Operator and Agent Runtime get their own credentials for the write endpoints. The MCP tools already take no account argument, so they do not change.

A person who handles several accounts: the token maps to a user entitled to a set of accounts. The tools gain an optional `accountId`, checked against the entitlements; `list_my_accounts()` returns only the user's accounts; `get_execution_cost` with no account searches only the user's accounts and labels matches by account when an execution ID exists in more than one (decision D23). This adds a users table and a user-to-account table and changes no existing table.

### An Operator MCP server

In Phase 1 the Operator grants credit, sets rates and corrects charges through the REST API, and the MCP tools are read-only for the Account Owner (decision D9). If Operators want to do this through an assistant, the right shape is a separate MCP server with Operator credentials, not write tools on the Account Owner's connection.

### Spend limits checked before a run

Phase 1 records every charge even if it takes the balance negative (decision D12), because the usage has already happened. To stop overspending, the runtime would ask before starting a run whether the account may spend (a credit limit, or a hold on an estimated amount that is released when the run is charged).

### Price usage by when it happened

Phase 1 prices a usage event at the rate in force when the report arrives (decision D13), so a report delayed across a price change gets the newer price. Phase 1 already stores the runtime's optional `occurredAt` and the time each report was received. Next step: price by the rate in force at `occurredAt` when it is given, and run a check over past charges that finds any whose rate differs from the one in force at `occurredAt` and proposes a correction for each, with the reason.

### Record usage for a model with no rate, and price it when the rate is set

Designed and agreed (decision D11), then cut for time (D27). Phase 1 rejects usage for a model with no rate, so if the runtime gives up retrying, the usage is lost and nothing records it: the PRD's "or not at all when one is lost". The design: record the event with no charge ("unpriced" = a usage event with no charge entry, no status column); when a rate is set, the same transaction charges every unpriced event for that model, with a lock on the model so concurrent usage is charged exactly once; show unpriced usage in the execution cost and statement.

### Docker

Done in Phase 1 after the code review (decision D36): a multi-stage `Dockerfile` and `docker run -p 8080:8080 -v metering-data:/app/data`, tried end to end. No longer a Phase 2 candidate.
