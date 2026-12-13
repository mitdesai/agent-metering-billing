# FR-06: recorded exchange

Recorded on 2026-12-12 from a real headless Claude Code run against this service, with a fresh database after `scripts/demo.sh` (decision D29). Nothing below is edited: the tool calls, tool results and the answer are copied from the run's `stream-json` output by a script.

**Command** (from the repository root, service running on port 8080):

```bash
claude -p "Why did our balance drop after run-17?" --mcp-config .mcp.json --strict-mcp-config \
  --allowedTools mcp__metering__get_balance mcp__metering__get_statement mcp__metering__get_execution_cost
```

The recording run also passed `--output-format stream-json --verbose`, so the tool calls and results could be copied out; the README's command gives the same answer as plain text.

**Question:** Why did our balance drop after run-17?

**Tool call:** `mcp__metering__get_execution_cost` with `{"executionId": "run-17"}`

**Tool call:** `mcp__metering__get_statement` with `{}`

**Tool result:**

```json
{"accountId":"acme","executionId":"run-17","events":[{"eventId":"evt-1-acme","model":"model-a","inputTokens":12500,"outputTokens":3000,"inputPer1000":2,"outputPer1000":6,"inputPart":25,"outputPart":18,"charge":43,"occurredAt":null,"receivedAt":"2026-12-13T01:55:02.068412Z","arithmetic":"12500 input × 2 / 1000 = 25; 3000 output × 6 / 1000 = 18; charge 43"}],"corrections":[{"seq":3,"type":"CORRECTION","amount":3,"recordedAt":"2026-12-13T01:55:02.118458Z","eventId":null,"executionId":"run-17","model":"model-a","grantId":null,"correctionId":"corr-1-acme","corrects":"evt-1-acme","reason":"wrong rate applied","runningBalance":null}],"originalTotal":43,"netCost":40}
```

**Tool result:**

```json
{"accountId":"acme","lines":[{"seq":1,"type":"GRANT","amount":1000,"recordedAt":"2026-12-13T01:55:02.022262Z","eventId":null,"executionId":null,"model":null,"grantId":"grant-1-acme","correctionId":null,"corrects":null,"reason":null,"runningBalance":1000},{"seq":2,"type":"CHARGE","amount":-43,"recordedAt":"2026-12-13T01:55:02.068412Z","eventId":"evt-1-acme","executionId":"run-17","model":"model-a","grantId":null,"correctionId":null,"corrects":null,"reason":null,"runningBalance":957},{"seq":3,"type":"CORRECTION","amount":3,"recordedAt":"2026-12-13T01:55:02.118458Z","eventId":null,"executionId":"run-17","model":"model-a","grantId":null,"correctionId":"corr-1-acme","corrects":"evt-1-acme","reason":"wrong rate applied","runningBalance":960}],"balance":960}
```

**Answer:**

The balance dropped because run-17 used model tokens on `model-a`, and that usage was charged at the rate in effect at the time. A later correction gave part of the charge back.

**The charge (usage event `evt-1-acme`)**

| | Model tokens | Rate (per 1,000) | Tokens charged |
|---|---|---|---|
| Input | 12,500 | 2 | 25 |
| Output | 3,000 | 6 | 18 |
| **Total** | | | **43** |

**Account `acme` statement**

| # | Entry | Amount | Balance |
|---|---|---|---|
| 1 | Grant `grant-1-acme` | +1,000 | 1,000 |
| 2 | Charge for run-17 (`evt-1-acme`) | −43 | 957 |
| 3 | Correction `corr-1-acme` to `evt-1-acme`. Reason: "wrong rate applied" | +3 | 960 |

So run-17 first cost 43 tokens, taking the balance from 1,000 to 957. The correction refunded 3, so run-17 now costs 40 net. The current balance is **960**.

The original 43 charge is still on the statement. The correction is a separate entry with its own reason.

These numbers come from the local metering server through its MCP tools (`get_execution_cost` and `get_statement`). They match the PRD's worked example, so this database looks like it holds the demo or test data, not real usage.
