#!/usr/bin/env bash
set -uo pipefail

PACKAGE="com.irminsul.codex"
TEST_CLASS="com.irminsul.codex.integration.agent.AgentExecutionProcessKillAcceptanceTest"
PROCESS_ID_MARKER="process-kill-setup.pid"
failure_count=0

record_failure() {
  failure_count=$((failure_count + 1))
  echo "::error::$1"
}

run_phase() {
  local label="$1"
  shift
  echo "::group::$label"
  if "$@"; then
    echo "$label: passed"
  else
    local status=$?
    record_failure "$label exited with status $status"
  fi
  echo "::endgroup::"
}

# A failure in the ordinary suite must not prevent independent recovery phases
# from running. Every phase contributes to the final nonzero result.
run_phase "ordinary Android instrumentation suite" \
  ./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.notClass=$TEST_CLASS"

# Start the foreground service only after instrumentation has exited.
# It creates Room checkpoints itself and persists its PID after the DB writes.
service_component="$PACKAGE/com.irminsul.codex.integration.agent.ProcessKillAcceptanceHoldService"
run_phase "start checkpoint-writing app service" \
  adb shell am start-foreground-service -n "$service_component"

prepared_pid=""
live_pids=""
for attempt in {1..30}; do
  prepared_pid="$(adb shell run-as "$PACKAGE" cat "files/$PROCESS_ID_MARKER" 2>/dev/null | tr -d '\r\n' || true)"
  live_pids="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
  if [[ "$prepared_pid" =~ ^[1-9][0-9]*$ ]] && [[ " $live_pids " == *" $prepared_pid "* ]]; then
    break
  fi
  sleep 1
done
if [[ ! "$prepared_pid" =~ ^[1-9][0-9]*$ ]] || [[ " $live_pids " != *" $prepared_pid "* ]]; then
  record_failure "Checkpoint-writing service PID was not alive: marker='$prepared_pid', package PIDs='$live_pids'."
fi
previous_pid="$prepared_pid"
if [[ -z "$previous_pid" ]]; then
  previous_pid="0"
fi

if ! adb shell am force-stop "$PACKAGE"; then
  record_failure "Android force-stop command failed for the Irminsul package."
fi

remaining_pid=""
for attempt in {1..15}; do
  remaining_pid="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  if [[ -z "$remaining_pid" ]]; then
    break
  fi
  sleep 1
done
if [[ -n "$remaining_pid" ]]; then
  record_failure "Android force-stop did not terminate the target process (PID $remaining_pid)."
fi

run_phase "process-kill recovery verification" \
  ./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS#verifyBoundaries" \
  "-Pandroid.testInstrumentationRunnerArguments.previousProcessId=$previous_pid"

if (( failure_count > 0 )); then
  echo "Android instrumentation phases failed: $failure_count"
  exit 1
fi

echo "All ordinary and process-kill Android instrumentation phases passed."
