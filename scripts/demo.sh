#!/usr/bin/env bash
# Plays the PRD's worked example through the REST API and prints the balance after each step:
# 1000 after the grant, 957 after run-17 is charged, 960 after the charge is corrected to 40.
#
# Usage: scripts/demo.sh [account]        (default account: acme)
# The service must be running. Set BASE_URL if it is not on http://localhost:8080.
set -euo pipefail

ACCOUNT="${1:-acme}"
BASE_URL="${BASE_URL:-http://localhost:8080}"

post() {
  curl -sf -X POST "$BASE_URL$1" -H 'Content-Type: application/json' -d "$2" > /dev/null
}

balance() {
  # The response is {"accountId":"...","balance":<number>}; print just the number.
  curl -sf "$BASE_URL/accounts/$ACCOUNT/balance" | sed -E 's/.*"balance":(-?[0-9.]+).*/\1/'
}

if ! curl -s -o /dev/null "$BASE_URL/accounts/$ACCOUNT/balance"; then
  echo "The service is not answering at $BASE_URL. Start it with ./mvnw spring-boot:run first." >&2
  exit 1
fi

status=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/accounts/$ACCOUNT/balance")
if [ "$status" = "200" ]; then
  echo "Account '$ACCOUNT' already has entries, so the demo would only repeat them." >&2
  echo "Stop the service, delete ./data, start it again; or run: scripts/demo.sh <another-account>" >&2
  exit 1
fi

echo "1. Operator grants 1,000 tokens to $ACCOUNT"
post "/accounts/$ACCOUNT/grants" '{"grantId":"grant-1-'"$ACCOUNT"'","amount":1000}'
echo "   Balance after grant: $(balance)"

echo "2. Operator sets model-a: 2 tokens per 1,000 input, 6 per 1,000 output"
post "/models/model-a/rates" '{"inputPer1000":2,"outputPer1000":6}'

echo "3. Agent Runtime reports evt-1-$ACCOUNT for run-17: 12,500 input and 3,000 output model tokens"
post "/usage-events" '{"eventId":"evt-1-'"$ACCOUNT"'","accountId":"'"$ACCOUNT"'","executionId":"run-17","model":"model-a","inputTokens":12500,"outputTokens":3000}'
echo "   Balance after run-17: $(balance)"

echo "4. Agent Runtime retries the same report (same event ID)"
post "/usage-events" '{"eventId":"evt-1-'"$ACCOUNT"'","accountId":"'"$ACCOUNT"'","executionId":"run-17","model":"model-a","inputTokens":12500,"outputTokens":3000}'
echo "   Balance after the retry: $(balance)"

echo "5. Operator corrects the charge to 40, reason \"wrong rate applied\""
post "/usage-events/evt-1-$ACCOUNT/corrections" '{"correctionId":"corr-1-'"$ACCOUNT"'","amount":40,"reason":"wrong rate applied"}'
echo "   Balance after correction: $(balance)"

echo
echo "Statement for $ACCOUNT:"
curl -sf "$BASE_URL/accounts/$ACCOUNT/statement"
echo
