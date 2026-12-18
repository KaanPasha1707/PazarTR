#!/usr/bin/env bash
# Wipe the PazarTR database, rebuild the schema from db/*.sql and load fresh synthetic data.
# Usage: bash scripts/reset-db.sh
set -euo pipefail
cd "$(dirname "$0")/.."

docker compose down -v
docker compose up -d db

echo -n "waiting for PostgreSQL"
for _ in $(seq 1 60); do
    if [ "$(docker inspect -f '{{.State.Health.Status}}' pazartr-db)" = "healthy" ]; then
        echo " ok"
        break
    fi
    echo -n "."
    sleep 2
done

docker compose --profile tools run --rm seed
echo "=== RESET DONE ==="
