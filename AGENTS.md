# AGENTS.md

## Containers and health checks

- Every container reaps its children: set `init: true` on every long-running compose service to prevent zombie processes.
- Health check intervals come from env: `interval: ${HEALTHCHECK_INTERVAL:-30s}`, with a `start_period` and `start_interval: 5s` so first readiness is quick. Testing and staging set `HEALTHCHECK_INTERVAL=5m` so frequent probes do not starve small servers.
