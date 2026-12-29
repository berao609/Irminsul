#!/usr/bin/env bash
set -euo pipefail

PACKAGE="com.irminsul.codex"
TEST_CLASS="com.irminsul.codex.integration.agent.AgentExecutionProcessKillAcceptanceTest"

# Keep the ordinary instrumentation suite intact, but run the process-kill
# phases separately so the OS can terminate the target app between them.
./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.notClass=$TEST_CLASS"

./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS#prepareBoundaries"

# Start the real app process after setup instrumentation exits. The test phase
# records this PID and verifies that force-stop removes it before recovery.
adb shell am start -W -n "$PACKAGE/.MainActivity"
previous_pid=""
for attempt in {1..30}; do
  previous_pid="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  if [[ -n "$previous_pid" ]]; then
    break
  fi
  sleep 1
done
if [[ -z "$previous_pid" ]]; then
  echo "::error::The target Irminsul app process did not start after checkpoint preparation."
  exit 1
fi

echo "Prepared checkpoint state in app process PID $previous_pid."
adb shell am force-stop "$PACKAGE"

remaining_pid=""
for attempt in {1..15}; do
  remaining_pid="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  if [[ -z "$remaining_pid" ]]; then
    break
  fi
  sleep 1
done
if [[ -n "$remaining_pid" ]]; then
  echo "::error::Android force-stop did not terminate the target process (PID $remaining_pid)."
  exit 1
fi

echo "Android confirmed that the prepared Irminsul process was terminated."
./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS#verifyBoundaries" \
  "-Pandroid.testInstrumentationRunnerArguments.previousProcessId=$previous_pid"
