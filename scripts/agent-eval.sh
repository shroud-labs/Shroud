#!/usr/bin/env bash
# R5 agent eval: runs AgentEvalTest on the connected device/emulator against the real Anthropic API
# and reports the pass rate. Costs real money (about $0.10–0.40 per case on Opus).
#
#   scripts/agent-eval.sh                      # build, install, run all cases
#   scripts/agent-eval.sh --no-build           # reuse the installed APKs
#   scripts/agent-eval.sh --cases a,b --tags fix,style
#   scripts/agent-eval.sh --report FILE.json   # only print the report of an earlier run
#
# The key is read from ~/.config/shroud/anthropic_key (override with SHROUD_ANTHROPIC_KEY_FILE) and
# piped into the app's private storage; the test deletes it as soon as it reads it. It never goes
# through instrumentation arguments (they reach logcat). Results land in build/agent-eval/.
set -euo pipefail

APP=com.shroudlabs.shroud
RUNNER=com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
KEY_FILE=${SHROUD_ANTHROPIC_KEY_FILE:-$HOME/.config/shroud/anthropic_key}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
OUT_DIR=$ROOT/build/agent-eval

build=1
cases=""
tags=""
report_only=""
while [[ $# -gt 0 ]]; do
  case $1 in
    --no-build) build=0 ;;
    --cases) cases=$2; shift ;;
    --tags) tags=$2; shift ;;
    --report) report_only=$2; shift ;;
    -h|--help) sed -n '2,13p' "$0"; exit 0 ;;
    *) echo "Unknown option $1" >&2; exit 2 ;;
  esac
  shift
done

report() {
  jq -r '
    def pct(a; b): if b == 0 then 0 else (a * 1000 / b | round) / 10 end;
    .results as $r
    | ($r | map(select(.passed)) | length) as $passed
    | "Agent eval  model=\(.model)  template=\(.templateRef[0:7])  started=\(.startedAt)",
      "",
      ($r[] | "\(if .passed then "PASS" else "FAIL" end)  \(.id)  (\(.seconds)s, $\(.costUsd * 100 | round / 100), fixes \(.fixAttempts))"
        + (if .passed then "" else "\n      " + (.failures | join("\n      ")) end)),
      "",
      "By tag:",
      ($r | map(. as $c | .tags[] | {tag: ., passed: $c.passed}) | group_by(.tag)[]
        | "  \(.[0].tag): \(map(select(.passed)) | length)/\(length)"),
      "",
      "Pass rate: \($passed)/\($r | length) = \(pct($passed; $r | length))%",
      "Cost: $\($r | map(.costUsd) | add // 0 | . * 100 | round / 100)   Time: \($r | map(.seconds) | add // 0 | . / 60 | floor) min",
      (if .aborted then "\nINCOMPLETE RUN, do not compare it: \(.aborted)" else empty end)
  ' "$1"
}

if [[ -n $report_only ]]; then
  report "$report_only"
  exit 0
fi

command -v jq >/dev/null || { echo "jq is required" >&2; exit 1; }
[[ -s $KEY_FILE ]] || { echo "No Anthropic key at $KEY_FILE" >&2; exit 1; }
adb get-state >/dev/null

if [[ $build == 1 ]]; then
  (cd "$ROOT" && ./gradlew -q :app:installDebug :app:installDebugAndroidTest)
fi

adb shell "run-as $APP sh -c 'mkdir -p files && rm -f files/agent-evals/results.json && cat > files/anthropic_key'" < "$KEY_FILE"

args=(-e class "$APP.AgentEvalTest")
[[ -n $cases ]] && args+=(-e evalCases "$cases")
[[ -n $tags ]] && args+=(-e evalTags "$tags")

echo "Running the agent eval on $(adb get-serialno). Follow progress with: adb logcat -s AgentEval"
set +e
adb shell am instrument -w "${args[@]}" "$RUNNER" | tail -n 5
set -e
adb shell am force-stop "$APP.test" || true
adb shell "run-as $APP rm -f files/anthropic_key" || true

mkdir -p "$OUT_DIR"
result=$OUT_DIR/$(date +%Y%m%d-%H%M%S).json
if ! adb shell "run-as $APP cat files/agent-evals/results.json" > "$result" || ! jq -e . "$result" >/dev/null 2>&1; then
  echo "No results were written (see the instrumentation output above)." >&2
  rm -f "$result"
  exit 1
fi
echo
report "$result"
echo
echo "Full results (summaries, changed files): $result"
jq -e '.aborted' "$result" >/dev/null && exit 3 || true
