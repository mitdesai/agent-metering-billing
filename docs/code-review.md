# Code review

Done on 2026-12-12 in a separate session from the one that wrote the code, against commit `769a9d9`. The reviewer cloned the repository into an empty folder, ran it there, probed it over HTTP and MCP, and read every file under `src/main`.

**Result:** the build meets FR-01 to FR-06 and every invariant held under probing. No wrong number, lost event or double charge was found. Five things should be fixed before submitting (F1 to F5); three are minor (F6 to F8).

## What was checked and held

| Check | Result |
| --- | --- |
| `./mvnw test` from a clean clone | 53 of 53 pass |
| `scripts/demo.sh` on a fresh database | 1000, 957, 957 after the retry, 960; a second run stops with its message |
| 1,000 small events sent 16 at a time (37 input and 11 output model tokens at rates 0.000007 and 0.123456) | Balance 8.641725, equal to a hand calculation with exact decimals |
| One event reported 200 times, 20 at once, on an account that did not exist yet | One 201, 199 repeats; charged once |
| One grant sent 100 times, 20 at once | One 201, 99 repeats; credited once |
| 30 corrections to the same charge at once | One recorded; the rest refused as "nothing to correct" |
| Retry with the amount written `1.000` against a stored `1` | Treated as a repeat, not a conflict |
| Correction rules: to zero, above the original, negative, blank reason, unknown event, grant under the wrong account, correction ID reused | Each as designed |
| Statement added up against the balance after all of the above | Equal |
| Rate change | Earlier rate kept; earlier charges still show the rate they used |
| Malformed input: bad JSON, empty body, string or fractional token counts, too many decimal places, missing fields | 400 with an explanation; nothing recorded |
| Usage for a model with no rate, on a new account | 400; the account is not created |
| MCP tools called directly: balance, execution cost, unknown execution, missing header, unknown account | Correct answers and plain error messages |
| No `update` or `delete` against the ledger tables; no `double`, `float` or rounding in `src/main` | None found |

**Do the tests fail when the code is wrong?** The build log says the invariant tests were written after the code and never seen failing. The reviewer broke the code three ways in a scratch copy and ran the suite each time:

| Deliberate break | Tests that failed |
| --- | --- |
| Round each charge part to whole tokens | 2, including the many-small-events test |
| Make a correction also overwrite the original charge row | 13, including "earlier ledger rows never change" |
| Turn the repeat rule off for grants | 5, including the three grant retry tests |

## To fix before submitting

| # | Finding | Fix |
| --- | --- | --- |
| F1 | **A number too large for the database returns 500.** A grant of `1e40` gives an unexplained Internal Server Error; a very large rate multiplied by a large token count would do the same. Nothing is recorded, but the PRD says such input is "rejected with an explanation". | Reject an amount or rate with more than 29 digits before the decimal point, and a charge that would exceed it, with a 400 and a plain message. Add a test. |
| F2 | **The MCP tools advertise themselves as destructive.** `tools/list` returns `readOnlyHint: false` and `destructiveHint: true` for all three tools. These are the library defaults. The design calls the tools read-only, and clients use these hints to decide whether to ask before calling. | Set the annotations on each tool: read-only, not destructive, idempotent, closed world. Check the exact syntax against the Spring AI version in use. Assert it in the MCP test. |
| F3 | **"Cut for time" does not match the time spent.** The README says Docker, the VS Code trial and the MCP Inspector trial were cut for time, and also that 2 hours 15 minutes of 4 were used. A reviewer will see both. | With the time left, do the Inspector trial and the Docker path, or say honestly why they were left out. |
| F4 | **The time in the README does not match the commit history.** The README says about 2 hours 15 minutes. The commits run from 16:12 to 17:58, which is 1 hour 46 minutes. | State the time from the first commit to the last, then add the review and fixes that follow. |
| F5 | **Decisions made during the build are not in the repository.** The build log is in `.superpowers/`, which git ignores. Strict JSON numbers, a retry returning the current balance, `occurredAt` compared as an instant, a grant correction under the wrong account returning 404, and the demo's account-suffixed IDs are all visible in behaviour but explained nowhere. | Add them to `docs/decisions.md` as numbered entries. |

**Also open, for the owner and not the builder:** `docs/phase-2.md` is a list of eight candidates and says "the order is settled at the end". It has not been. The PRD's only open question (Q1) asks which additions are most valuable, and assigns it to the builder. The file needs a ranked answer with the reasoning.

## Minor

| # | Finding |
| --- | --- |
| F6 | An MCP tool error carries its message twice in the result content. |
| F7 | A request to `/mcp` with no session ID returns a JSON body that includes a Java stack trace. This comes from the MCP library's own error handling, not from this code. |
| F8 | The 409 for an event ID reused by another account shows the original report, including the other account's ID. Acceptable while the runtime is the only trusted caller; worth a line under authentication in Phase 2. |
