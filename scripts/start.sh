#!/usr/bin/env bash
set -euo pipefail

# Derive the repo root from this script's own location so the script works from
# any checkout. THREADKEEPER_DIR still overrides it if you keep the code
# somewhere else.
PROJECT_DIR="${THREADKEEPER_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
cd "$PROJECT_DIR"

log() {
  echo "[$(date '+%F %T')] $*"
}

# Before the long-running process takes over stdout, so the rotation is not
# fighting a live writer. A failure here must not stop the service starting.
"$PROJECT_DIR/scripts/rotate-logs.sh" || log "log rotation failed, continuing"

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

log "waiting for docker daemon (up to 180s)..."
for _ in $(seq 1 90); do
  if docker info >/dev/null 2>&1; then
    log "docker ready"
    break
  fi
  sleep 2
done

if ! docker info >/dev/null 2>&1; then
  log "docker not available, aborting"
  exit 1
fi

log "starting postgres (waiting until healthy)..."
docker compose up -d --wait postgres

# Container healthcheck passing doesn't guarantee the host-side port mapping
# is ready yet -- on a cold boot Docker Desktop's vpnkit can take an extra
# 30-60s to finish wiring localhost:5432. Probe from the host to be sure.
log "probing host-side localhost:5432 (up to 120s)..."
for _ in $(seq 1 60); do
  if (echo >/dev/tcp/127.0.0.1/5432) 2>/dev/null; then
    log "postgres reachable from host"
    break
  fi
  sleep 2
done

if ! (echo >/dev/tcp/127.0.0.1/5432) 2>/dev/null; then
  log "postgres still not reachable from host, aborting (LaunchAgent will retry)"
  exit 1
fi

# The app finds scripts/ and the bridge from its working directory's parent, so
# it runs from threadkeeper-api/ as bootRun did.
cd threadkeeper-api

# Run the built jar rather than `gradlew bootRun`, which kept the wrapper JVM
# and Gradle's build JVM alive next to the app -- about 500MB for nothing.
# Gradle only runs when the jar is missing or older than the sources.
JAR=build/libs/threadkeeper-api.jar
if [ ! -f "$JAR" ] || [ -n "$(find src/main build.gradle.kts settings.gradle.kts -newer "$JAR" -print -quit)" ]; then
  log "building $JAR..."
  if ./gradlew --no-daemon bootJar; then
    # Gradle leaves an up-to-date jar untouched; without this a touched but
    # unchanged source would send every start back through Gradle.
    touch "$JAR"
  elif [ -f "$JAR" ]; then
    log "build failed, starting the previous jar"
  else
    log "build failed and there is no jar to start, aborting"
    exit 1
  fi
fi

# java -jar ignores the JDK 17 toolchain in build.gradle.kts, and /usr/bin/java
# takes the newest JDK installed. Prefer SDKMAN's 17, the one the toolchain
# resolved to, then any 17 macOS knows about.
JAVA_17=$(find "$HOME/.sdkman/candidates/java" -maxdepth 1 -name '17.*' 2>/dev/null | sort -V | tail -1 || true)
JAVA_17=${JAVA_17:-$(/usr/libexec/java_home -v 17)}

log "starting threadkeeper-api on $JAVA_17..."
# The same flags bootRun passed. exec so launchd's KeepAlive watches the JVM.
exec "$JAVA_17/bin/java" -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8 -jar "$JAR"
