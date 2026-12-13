# Assumptions

The PRD ([docs/prd/agent-metering-billing-prd.pdf](prd/agent-metering-billing-prd.pdf)) leaves a number of product decisions open. This file lists each gap, the default I chose, and why. Anything here can be changed; the point is that the choice is visible.

**Status:** proposed defaults, written before the design session. Each one is confirmed or changed there, and the outcome is recorded in [decisions.md](decisions.md).

## What the PRD settles

Listed so the open items below are easier to tell apart.

- The balance is in tokens, one currency. Real money, invoices, tax and several currencies are out of scope.
- Authentication and access control are out of scope. Users and systems are trusted.
- Every usage event carries a unique event ID supplied by the Agent Runtime (decision D4 in the PRD). A repeat of the same event ID must not charge twice.
- Nothing is changed or deleted in place. A correction is a new entry beside the original.
- The balance must be recomputable from the recorded history alone. A stored balance is allowed if it can be checked against that history.
- The worked example is consistent: 12,500 input at 2 per 1,000 is 25, 3,000 output at 6 per 1,000 is 18, the charge is 43, the balance goes from 1,000 to 957, and a correction to 40 adds 3 back for 960.

## Open product decisions

| # | Gap in the PRD | Default | Reason |
| --- | --- | --- | --- |
| A1 | Whether a token is divisible. 100 model tokens at 2 per 1,000 is 0.2 tokens, and the PRD's example only uses numbers that divide evenly. | Keep every amount exact as a decimal. Never round a charge. | The accuracy requirement says "amounts are exact" with "no drift", and its test is many small events compared against a hand calculation. Any per-event rounding fails that test. |
| A2 | Usage reported for a model that has no rate. | Reject the report with an explanation and record nothing. | UC-02 says a rate is what makes usage on a model chargeable. The runtime already retries, so it can report again once the rate is set. The cost of this choice is that the usage is not captured until then. |
| A3 | A charge larger than the balance. | Record the charge and let the balance go negative. | The usage has already happened. Refusing the report would lose a real event, which is one of the pains in the problem statement. |
| A4 | Usage reported for an account that does not exist. | Reject. Accounts are created by their first grant. | UC-03's precondition is that the account exists; UC-01 says a grant can create it. |
| A5 | The same event ID arrives with a different payload. | The first report wins. Return the original charge and flag the conflict to the caller. | "Reporting the same event more than once never changes the outcome after the first time." |
| A6 | Whether an event ID is unique globally or per account. | Global. | D4 calls it "a unique event ID" with no qualifier. |
| A7 | Which rate applies to an event. | The rate in force when the report is received. | FR-02 says a rate "applies to usage reported afterwards", and a usage event carries no timestamp of its own. |
| A8 | Whether a rate can be zero, fractional or negative. | Zero and fractional are allowed (a free model, or 0.5 tokens per 1,000). Negative is rejected. | "Invalid" is not defined. A negative price would turn usage into credit. |
| A9 | The unit a rate is quoted in. | Tokens per 1,000 model tokens, as in the PRD's example. | The only unit the PRD shows. |
| A10 | How a grant is identified when it is corrected. | Give every grant an ID when it is recorded, and return it. | FR-05 allows correcting a grant but the PRD gives grants no identifier. |
| A11 | A second correction to the same charge. | Each correction is a new entry. Its amount is the difference between the new target and the current effective amount. | Keeps every entry append-only and keeps the statement adding up. |
| A12 | Whether a correction can take a charge to zero. | Yes; that is how a charge is voided. A negative target is rejected. | A correction "to 0" is the natural way to cancel a wrong charge. |
| A13 | What an execution's cost is after a correction. | Show the original charges, the corrections, and the net. | FR-06 defines cost as the total of the charges and does not mention corrections. Showing all three answers "what did it cost and why" honestly. |
| A14 | Whether an execution ID is unique globally or per account. | Per account. | An execution is "one run of an agent on behalf of an account". |
| A15 | Retried grants and corrections. | Not idempotent in the first pass; named as a gap. An optional idempotency key if time allows. | The PRD gives only usage events an ID. A retried grant would credit twice, so this is a real gap and a Phase 2 candidate. |
| A16 | "A stable order" for the statement. | A sequence number assigned when each entry is recorded. | Timestamps can tie; a sequence cannot. |
| A17 | Whether data survives a restart. | Yes, in an embedded database file. | "Self-contained" and "runs from a short README" rule out a separate database server, but a ledger that forgets on restart is not a ledger. |
