# Design review

A ten-minute read of [design.md](design.md) and [decisions.md](decisions.md) against the PRD, done in a separate session from the one that wrote them (2026-12-12, before planning).

**Result:** no PRD requirement is missing from the design. FR-01 to FR-06 and every non-functional requirement have a rule and a test. What follows are traps for the build and a time risk, not design changes. Items marked *verify* are from memory and must be checked against current documentation or by running them.

## Traps to carry into the plan

| # | Trap | What to do |
| --- | --- | --- |
| R1 | **`BigDecimal.equals` compares scale.** `1000` and `1000.000000000` are not equal, so an identical retry read back from the database would look like a conflict and return 409. The same applies to "target equals the current amount". | Compare amounts with `compareTo` everywhere. Add a retry test where the stored value has trailing zeros. |
| R2 | **Stripping trailing zeros gives scientific notation.** `new BigDecimal("1000.000000000").stripTrailingZeros()` is `1E+3`, and JSON would show `1E+3` for the PRD's 1,000 grant. | Turn on Jackson's write-BigDecimal-as-plain setting (*verify* the property name for the Spring Boot version used), and use `toPlainString()` in the arithmetic text. Assert the literal text `1000`, `957`, `960` in an HTTP test. |
| R3 | **`schema.sql` may not run against a file database.** Spring Boot runs it by default only for embedded databases, and a file-mode H2 is not treated as embedded (*verify*). | Set `spring.sql.init.mode=always`. The schema already uses `create table if not exists`. |
| R4 | **The header and its URL fallback fail the same way.** If the hard part turns out to be reading the HTTP request inside a tool on the server, `/mcp?account=acme` needs that same access and is no fallback. | Time-box the header check to 20 minutes. Decide before starting what happens if it fails; the only fallback that does not depend on request access is `accountId` as a tool argument. |
| R5 | **Two first requests for a new account at once.** Both see no account and both insert; one fails on the primary key. The parallel retry test will hit this if it uses a new account. | Insert the account with "do nothing on conflict" (*verify* H2 PostgreSQL-mode syntax), or catch the duplicate and continue. |
| R6 | **The loser of a duplicate insert.** In H2 the second insert waits for the first to commit, then fails with a duplicate key, or times out waiting. On PostgreSQL a failed statement also aborts the whole transaction. | Catch the duplicate outside the transaction and do the read-and-compare in a new one. Treat a lock timeout the same way, or raise H2's lock timeout. Keep the parallel test to a modest thread count. |
| R7 | **Spring Boot and Spring AI versions must match.** The newest Spring Boot may be ahead of what the released Spring AI MCP starter supports (*verify*). | Generate the project from Spring Initializr with the MCP server dependency selected, so it picks a compatible pair. |
| R8 | **Tests and the running service must use the same database mode.** | Put `MODE=PostgreSQL` on the in-memory test URL too. |
| R9 | **"Latest rate" by timestamp can tie.** Two rate changes in the same millisecond have the same `effective_from`. | Pick the rate in force by highest `id`. |
| R10 | **Headless Claude Code may refuse the tools.** `claude -p` cannot answer a permission prompt, and a project `.mcp.json` server needs approving first (*verify* the flags). | Allow the three tools explicitly on the command line when capturing the FR-06 exchange. |

## Time risk

The design is larger than the time left. If a checkpoint shows the build behind, these go next, in this order, each replaced by a sentence in the README saying it was not done:

1. Trying VS Code as the second client. Keep the config example, labelled "not tried".
2. The MCP Inspector walk-through. Keep a short pointer.
3. `GET /models/{model}/rates`.
4. The parallel-corrections test and the per-type check constraints.

Not to be cut: the worked-example test, the retry test, the demo script, `.mcp.json`, the captured FR-06 exchange, and the clean-clone check.
