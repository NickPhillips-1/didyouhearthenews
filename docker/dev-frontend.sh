#!/bin/sh
# ng serve against the mounted source. --poll covers Docker Desktop bind mounts,
# which do not emit filesystem events.
set -eu
cd /src

hash=$(sha256sum package-lock.json | awk '{print $1}')
stamp=node_modules/.lockhash
if [ ! -x node_modules/.bin/ng ] || [ ! -f "$stamp" ] || [ "$(cat "$stamp")" != "$hash" ]; then
  echo "Installing UI dependencies..."
  npm ci
  echo "$hash" > "$stamp"
fi

echo "Starting UI on :4200"
exec npx ng serve --host 0.0.0.0 --port 4200 --poll 2000 --proxy-config proxy.conf.docker.json
