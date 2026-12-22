# The service

Runs on the Mac. It stores jobs, starts Pi for each run, shows the owner what Pi wants to do, and does it once the owner agrees. Pi itself can't change anything.

- `src/runs.ts` starts one Pi process for each run and watches its limits.
- `src/pi/process.ts` is that process. It has only the tools its role lists.
- `src/approvals.ts` holds proposals, decisions and actions. An action starts at most once.
- `src/actions/` is everything the service can do. `src/tools/` is everything Pi can read.
- `config.example.json` shows the config. The real one is `~/.config/pi-launcher/config.json`, with keys in `keys.json` beside it. Both must be readable by you only.

It needs Node 25, and uses its TypeScript support directly, so there is no build step.

```bash
npm ci
npm run check
npm test
npm run test:kill
```

The last one kills the service 50 times at random moments. It takes about half a minute.

## Try it by hand

This starts the real service with a scripted model, in a temporary folder. It costs nothing.

```bash
PORT=4399 node test/demo.ts
```

In another terminal:

```bash
URL=http://127.0.0.1:4399; AUTH="Authorization: Bearer test-token-test-token-test-token-0001"; JSON="Content-Type: application/json"
```

Make a job and run it:

```bash
JOB=$(curl -s $URL/v1/jobs -H "$AUTH" -H "$JSON" -d '{"title":"Errands","role":"desk","prompt":"Milk, plumber, vet"}' | jq -r .id); curl -s -X POST $URL/v1/jobs/$JOB/run -H "$AUTH" | jq '{id, status}'
```

A second later, milk is on the list already, because that can be undone. The two notes are waiting for you:

```bash
CARD=$(curl -s $URL/v1/approvals -H "$AUTH" | jq '.[0]'); echo "$CARD" | jq '{status, fromPi, items: [.items[] | {title, lines, level}]}'
```

Say yes to both:

```bash
echo "$CARD" | jq '{digest, approve: [.items[].id]}' | curl -s $URL/v1/approvals/$(echo "$CARD" | jq -r .id)/decide -H "$AUTH" -H "$JSON" -d @- | jq '{status, items: [.items[].status], followUp}'
```

Pi carries on in the same conversation:

```bash
sleep 1; curl -s $URL/v1/runs -H "$AUTH" | jq '.[0] | {kind, status, result}'
```

Take the milk off again:

```bash
RUN=$(echo "$CARD" | jq -r .run); ITEM=$(curl -s $URL/v1/runs/$RUN -H "$AUTH" | jq -r '.items[] | select(.canUndo) | .id'); curl -s -X POST $URL/v1/items/$ITEM/undo -H "$AUTH" | jq '{title, lines, status}'
```
