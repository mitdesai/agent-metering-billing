# Decision log

Technical and product decisions for this build, newest last. Each entry says what was chosen, what else was considered, and why. Product gaps in the PRD and their defaults are in [assumptions.md](assumptions.md); when one is confirmed or changed, it gets an entry here.

## Decided

### D1. Java 21 with Spring Boot (2026-12-10)

- **Chosen:** Java 21, Spring Boot, built with the Maven wrapper so a reviewer needs only a JDK.
- **Considered:** Go (a single binary is the easiest thing to run, but it has no built-in decimal type) and Python (quickest to write).
- **Why:** it is the language I am most fluent in, so the four hours go to the problem and not the syntax. `BigDecimal` gives exact amounts, which the PRD's accuracy requirement depends on. There is an official MCP SDK for Java.

## Open, to settle in the design session

These are not decided. The note beside each is where I am leaning, not a commitment.

| # | Question | Leaning |
| --- | --- | --- |
| O1 | How the AI assistant reaches the service. | An MCP server. The PRD says the Account Owner asks "their AI assistant", which reads as the owner's own assistant calling in. |
| O2 | MCP transport: stdio, or HTTP served by the same process as the API. | HTTP from the same process. The reviewer starts one thing and any MCP client connects to a URL. With stdio the client has to launch the Java process itself, which needs a built jar and a path on the reviewer's machine, and it would run beside the API as a second process on the same database file. |
| O3 | Storage. | An embedded database file, so nothing has to be installed (see A17). Which one is open. |
| O4 | Shape of the service API for the Operator and the Agent Runtime. | Not yet considered in detail. |
| O5 | Whether the balance is stored or always computed from the ledger. | The PRD allows either, as long as a stored balance can be checked against the history. |
| O6 | Which MCP tools the assistant gets, and whether any of them can write. | Read-only: balance, statement, execution cost. Operator actions stay on the API. |
