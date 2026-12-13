#!/usr/bin/env bash
# Runs the hosted MCP server on the real published data and measures what hosting it takes:
# time until it answers, memory held, screening latency, and a reload of changed data under
# traffic (which must not fail a single screening). Writes a Markdown report to standard output.
#
#   sieve-mcp/hosted-smoke.sh sieve-mcp/target/sieve-mcp.jar [heap, e.g. 1600m]
#
# Needs a JDK (jcmd), curl and jq. Downloads the search index from sieveaml.org, or copies the
# snapshot directory named by SMOKE_DATA_DIR.
set -euo pipefail

JAR=$1
HEAP=${2:-1600m}
PORT=18080
DATA=$(mktemp -d)
LOG=$(mktemp)
URL=http://127.0.0.1:$PORT

if [ -n "${SMOKE_DATA_DIR:-}" ]; then
  cp -r "$SMOKE_DATA_DIR"/. "$DATA"/
else
  curl -sfL --compressed -o "$DATA/search-index.json" https://sieveaml.org/data/search-index.json
  curl -sfL --compressed -o "$DATA/sources.json" https://sieveaml.org/data/sources.json || true
fi
INDEX_MB=$(( $(stat -c %s "$DATA/search-index.json") / 1024 / 1024 ))

# Prints "<status> <seconds> <ok|error>"; a tool error (such as "still indexing") counts as failed
mcp() {
  local out
  out=$(curl -s -w '\n%{http_code} %{time_total}' -X POST "$URL/mcp" \
    -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' \
    -d "$1")
  local tail=${out##*$'\n'}
  if [[ "$out" == *'"isError":true'* ]]; then echo "$tail error"; else echo "$tail ok"; fi
}
screen() {
  mcp "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"screen_name\",\"arguments\":{\"name\":\"$1\"}}}"
}
rss_mb() { echo $(( $(ps -o rss= -p "$PID") / 1024 )); }
live_heap_mb() {
  jcmd "$PID" GC.run > /dev/null
  jcmd "$PID" GC.heap_info | grep -oE 'used [0-9]+K' | head -1 | grep -oE '[0-9]+' | awk '{print int($1/1024)}'
}

START=$(date +%s%N)
SIEVE_MCP_REFRESH_HOURS=0.01 SIEVE_MCP_RATE_PER_MINUTE=100000 SIEVE_MCP_BURST=100000 \
JAVA_TOOL_OPTIONS="-Xmx$HEAP -XX:+UseG1GC -XX:+UseStringDeduplication -XX:+ExitOnOutOfMemoryError" \
  java -jar "$JAR" --port $PORT --data-dir "$DATA" > "$LOG" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true' EXIT

READY=""
for i in $(seq 1 600); do
  if curl -sf "$URL/health" > /dev/null 2>&1; then READY=yes; break; fi
  kill -0 $PID 2>/dev/null || break
  sleep 0.5
done
READY_S=$(( ($(date +%s%N) - START) / 1000000 ))
if [ -z "$READY" ]; then
  echo "The server did not become healthy. Log:"; tail -40 "$LOG"; exit 1
fi
HEALTH=$(curl -s "$URL/health")
RSS_READY=$(rss_mb)
LIVE_READY=$(live_heap_mb)

NAMES=("Viktor Dubrovin" "Vladimir Putin" "Kim Jong Un" "Ali Khamenei" "Gazprombank" \
  "Rosneft" "John Smith" "Maria Garcia" "Bank Melli" "Hezbollah" "Sovcomflot" "Wagner Group" \
  "Igor Sechin" "Alisher Usmanov" "Roman Abramovich" "Jane Doe" "Huawei" "Tornado Cash" \
  "Mohammed Ali" "Oleg Deripaska")
TIMES=$(mktemp)
for n in "${NAMES[@]}"; do screen "$n" >> "$TIMES"; done
FAILED=$(awk '$1 != 200 || $3 != "ok"' "$TIMES" | wc -l)
read -r P50 P95 MAX < <(awk '{print $2*1000}' "$TIMES" | sort -n | awk '{a[NR]=$1} END {print a[int(NR*0.5)+0], a[int(NR*0.95)+0], a[NR]}')

# Changed data under traffic: the old snapshot must keep answering until the new one is indexed
sed -i -E '0,/"generatedAt" *: *"[^"]*"/s//"generatedAt":"reload-test"/' "$DATA/search-index.json"
sleep 62  # past the 0.01 h (1 min) refresh age, so the first screening below starts the reload
RELOAD_START=$(date +%s)
DURING=$(mktemp)
PEAK_RSS=0
for i in $(seq 1 1200); do
  screen "Viktor Dubrovin" >> "$DURING"
  r=$(rss_mb); [ "$r" -gt "$PEAK_RSS" ] && PEAK_RSS=$r
  if curl -s "$URL/health" | grep -q reload-test; then break; fi
  sleep 0.25
done
RELOAD_S=$(( $(date +%s) - RELOAD_START ))
RELOADED=$(curl -s "$URL/health" | grep -q reload-test && echo yes || echo no)
DURING_N=$(wc -l < "$DURING")
DURING_FAILED=$(awk '$1 != 200 || $3 != "ok"' "$DURING" | wc -l)
sleep 5
LIVE_AFTER=$(live_heap_mb)
RSS_AFTER=$(rss_mb)
BUILD_MS=$(grep -oE 'Matching indexes built \[records=[0-9]+, ms=[0-9]+' "$LOG" | grep -oE 'ms=[0-9]+' | head -1 | cut -d= -f2)

cat <<MD
### Hosted MCP server on real data (heap cap $HEAP)

| Measure | Value |
| --- | ---: |
| Search index size | ${INDEX_MB} MB |
| Records | $(echo "$HEALTH" | jq .records) (data of $(echo "$HEALTH" | jq -r .generatedAt)) |
| Start to healthy (data loaded and indexed) | ${READY_S} ms |
| Index build | ${BUILD_MS:-?} ms |
| Live heap after start (after full GC) | ${LIVE_READY} MB |
| Process memory (RSS) after start | ${RSS_READY} MB |
| Screening latency, ${#NAMES[@]} names: p50 / p95 / max | ${P50} / ${P95} / ${MAX} ms |
| Failed screenings | ${FAILED} |
| Reload of changed data finished | ${RELOADED}, about ${RELOAD_S} s after the first question that saw it |
| Screenings during the reload / failed | ${DURING_N} / ${DURING_FAILED} |
| Peak process memory during the reload | ${PEAK_RSS} MB |
| Live heap / RSS after the reload | ${LIVE_AFTER} / ${RSS_AFTER} MB |
MD
echo
echo '```'
grep -E 'Snapshot|indexes built|WARN|ERROR' "$LOG" | head -20
echo '```'
[ "$FAILED" -eq 0 ] && [ "$DURING_FAILED" -eq 0 ] && [ "$RELOADED" = yes ]
