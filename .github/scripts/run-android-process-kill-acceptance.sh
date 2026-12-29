#!/usr/bin/env bash
set -euo pipefail

PACKAGE="com.irminsul.codex"
TEST_CLASS="com.irminsul.codex.integration.agent.AgentExecutionProcessKillAcceptanceTest"
PROCESS_ID_MARKER="process-kill-setup.pid"

# Keep the ordinary instrumentation suite intact, but run the process-kill
# phases separately so the OS can terminate the target app between them.
./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.notClass=$TEST_CLASS"

./gradlew connectedDebugAndroidTest --no-daemon \
  "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS#prepareBoundaries"

# Re-open the app UI in the same process that wrote the checkpoints. A new
# PID here means the setup process already died and this run cannot prove that
# force-stop killed the process which held the prepared execution state.
adb shell am start -W -n "$PACKAGE/.MainActivity"
prepared_pid="$(adb shell run-as "$PACKAGE" cat "files/$PROCESS_ID_MARKER" 2>/dev/null | tr -d '\r')"
current_pid="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
if [[ -z "$prepared_pid" || "$prepared_pid" != "$current_pid" ]]; then
  echo "::error::The checkpoint-writing app process did not survive setup instrumentation; refusing to count a later process kill as acceptance."
  exit 1
fi
previous_pid="$prepared_pid"

echo "Prepared checkpoint state in the original app process PID $previous_pid."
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
