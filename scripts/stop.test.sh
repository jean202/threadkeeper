#!/usr/bin/env bash
# Tests for stop.sh. launchctl, docker and id are replaced with fakes on PATH
# that record their arguments, so nothing real is stopped.
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
STOP="$SCRIPT_DIR/stop.sh"

passed=0
failed=0

check() {
  local label="$1" expected="$2" actual="$3"
  if [ "$expected" = "$actual" ]; then
    passed=$((passed + 1))
    echo "  ok   $label"
  else
    failed=$((failed + 1))
    echo "  FAIL $label"
    echo "         expected: $expected"
    echo "         actual:   $actual"
  fi
}

# Writes fakes into $1/bin. A fake fails when its full command line matches
# FAKE_FAIL, which lets a test make one step fail and see the rest still run.
make_fakes() {
  local dir="$1"
  mkdir -p "$dir/bin"
  for cmd in launchctl docker; do
    cat > "$dir/bin/$cmd" <<EOF
#!/usr/bin/env bash
line="$cmd \$*"
echo "\$line" >> "$dir/calls"
[ -n "\${FAKE_FAIL:-}" ] && [ "\$line" = "\$FAKE_FAIL" ] && exit 1
exit 0
EOF
    chmod +x "$dir/bin/$cmd"
  done
  printf '#!/usr/bin/env bash\necho 501\n' > "$dir/bin/id"
  chmod +x "$dir/bin/id"
}

run_stop() {
  local dir="$1"
  PATH="$dir/bin:$PATH" THREADKEEPER_DIR="$dir/project" "$STOP" >/dev/null 2>&1
}

echo "stop.sh"

dir="$(mktemp -d)"
make_fakes "$dir"
run_stop "$dir"
check "exits 0" "0" "$?"
check "stops web, then postgres, then the api last" \
  "launchctl bootout gui/501/com.threadkeeper.web
docker compose -f $dir/project/docker-compose.yml stop postgres
launchctl bootout gui/501/com.threadkeeper.api" \
  "$(cat "$dir/calls")"
rm -rf "$dir"

# Already stopped, or the web was never loaded: the rest must still happen.
dir="$(mktemp -d)"
make_fakes "$dir"
FAKE_FAIL="launchctl bootout gui/501/com.threadkeeper.web" run_stop "$dir"
check "keeps going when the web agent is not loaded" "3" "$(wc -l < "$dir/calls" | tr -d ' ')"
rm -rf "$dir"

# The api goes last because unloading it kills this script, so a postgres
# failure must not skip it either.
dir="$(mktemp -d)"
make_fakes "$dir"
FAKE_FAIL="docker compose -f $dir/project/docker-compose.yml stop postgres" run_stop "$dir"
check "still stops the api when postgres fails to stop" \
  "launchctl bootout gui/501/com.threadkeeper.api" \
  "$(tail -n 1 "$dir/calls")"
rm -rf "$dir"

echo
echo "$passed passed, $failed failed"
[ "$failed" -eq 0 ]
