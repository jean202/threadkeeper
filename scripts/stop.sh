#!/usr/bin/env bash
# Stops what the LaunchAgents started: the web, postgres, then the API. Both
# the terminal and the web's 끄기 button run this; the button runs it from
# inside the API, which is why the API goes last -- unloading it kills its
# children, this script included. The next login loads the agents again.
#
# No `set -e`: a step that fails (an agent already unloaded, an API started by
# hand) must not keep the later ones from running.
set -uo pipefail

PROJECT_DIR="${THREADKEEPER_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
DOMAIN="gui/$(id -u)"

log() {
  echo "[$(date '+%F %T')] $*"
}

log "stopping web..."
launchctl bootout "$DOMAIN/com.threadkeeper.web" || log "web agent was not loaded"

log "stopping postgres..."
docker compose -f "$PROJECT_DIR/docker-compose.yml" stop postgres || log "postgres did not stop"

log "stopping api..."
launchctl bootout "$DOMAIN/com.threadkeeper.api" || log "api agent was not loaded"
