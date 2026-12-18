#!/bin/sh
# Recompile mounted source and ask Spring DevTools to restart. Bind mounts on
# Docker Desktop do not emit filesystem events, so this polls.
set -eu
cd /src

snapshot() {
  find src/main pom.xml -type f -printf '%T@ %p\n' | sort | sha256sum | awk '{print $1}'
}

echo "Starting API on :8080"
mvn spring-boot:run \
  -Dspring-boot.run.jvmArguments="-Dspring.devtools.restart.poll-interval=2s -Dspring.devtools.restart.quiet-period=1s -Dspring.devtools.restart.trigger-file=.restart -Dspring.devtools.livereload.enabled=false" &
app_pid=$!

cleanup() {
  kill "$app_pid" 2>/dev/null || true
  wait "$app_pid" 2>/dev/null || true
}
trap 'cleanup; exit 0' INT TERM

echo "Waiting for the API to listen..."
i=0
while [ "$i" -lt 180 ]; do
  if bash -c 'echo >/dev/tcp/127.0.0.1/8080' 2>/dev/null; then
    break
  fi
  if ! kill -0 "$app_pid" 2>/dev/null; then
    wait "$app_pid"
    exit $?
  fi
  i=$((i + 1))
  sleep 2
done

if ! bash -c 'echo >/dev/tcp/127.0.0.1/8080' 2>/dev/null; then
  echo "API did not open port 8080." >&2
  cleanup
  exit 1
fi

prev=$(snapshot)
while kill -0 "$app_pid" 2>/dev/null; do
  sleep 2
  now=$(snapshot)
  if [ "$now" != "$prev" ]; then
    echo "API source changed. Compiling..."
    if mvn -DskipTests compile && [ -d target/classes ]; then
      touch target/classes/.restart
      echo "API restart requested."
    else
      echo "API compile failed. The running API was left as-is."
    fi
    prev=$(snapshot)
  fi
done
wait "$app_pid"
