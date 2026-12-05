#!/usr/bin/env bash
set -euo pipefail

fail() { printf '%s\n' "$*" >&2; exit 1; }

if [[ $# != 2 || ( $1 != --check && $1 != --install ) ]]; then
  fail "Usage: bash install.sh --check|--install /path/to/extracted-artifact"
fi
mode=$1
bundle=$(cd -- "$2" && pwd)
templates=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)

[[ -f "$bundle/app.jar" && -f "$bundle/app.jar.sha256" && -f "$bundle/COMMIT" ]] ||
  fail "Artifact must contain app.jar, app.jar.sha256 and COMMIT"
[[ $(wc -l < "$bundle/app.jar.sha256") -eq 1 ]] &&
  grep -Eq '^[[:xdigit:]]{64}  app[.]jar$' "$bundle/app.jar.sha256" ||
  fail "Invalid checksum manifest"
[[ $(wc -l < "$bundle/COMMIT") -eq 1 ]] &&
  grep -Eq '^[[:xdigit:]]{40}$' "$bundle/COMMIT" || fail "Invalid commit identifier"
if command -v sha256sum > /dev/null; then
  (cd -- "$bundle" && sha256sum --check app.jar.sha256) || fail "Artifact checksum mismatch"
else
  (cd -- "$bundle" && shasum -a 256 --check app.jar.sha256) || fail "Artifact checksum mismatch"
fi
[[ $mode == --install ]] || exit 0

[[ $(id -u) -eq 0 ]] || fail "Installation requires sudo on the Linux server"
java=/usr/lib/jvm/java-21-openjdk/bin/java
if [[ ! -x $java && -x /usr/lib/jvm/java-21-openjdk-amd64/bin/java ]]; then
  java=/usr/lib/jvm/java-21-openjdk-amd64/bin/java
fi
[[ -x $java ]] || fail "Install the Java 21 headless runtime (Manjaro or Ubuntu amd64) first"
"$java" -version 2>&1 | grep -Eq 'version "21[.]' || fail "Java 21 is required"
systemctl is-active --quiet postgresql.service || fail "Prepare and start PostgreSQL first"
command -v curl > /dev/null || fail "Install curl first"

install -d -m 755 /etc/teza /opt/teza/backend
config=/etc/teza/backend.env
if [[ ! -f $config ]]; then
  install -m 600 "$templates/.env.example" "$config"
  fail "Created /etc/teza/backend.env. Set both passwords on the server, then rerun installation."
fi
grep -Eq '^POSTGRES_PASSWORD=.+$' "$config" || fail "Set POSTGRES_PASSWORD in the server configuration"
grep -Eq '^EDITOR_PASSWORD=.+$' "$config" || fail "Set EDITOR_PASSWORD in the server configuration"
grep -qx 'SERVER_ADDRESS=127.0.0.1' "$config" || fail "This private deployment requires SERVER_ADDRESS=127.0.0.1"
port=$(sed -n 's/^SERVER_PORT=//p' "$config")
[[ $port =~ ^[0-9]{1,5}$ ]] && (( 10#$port >= 1 && 10#$port <= 65535 )) || fail "Invalid SERVER_PORT"
chown root:root "$config"
chmod 600 "$config"

if ! getent passwd teza > /dev/null; then
  useradd --system --user-group --home-dir /nonexistent --shell /usr/bin/nologin teza
fi
install -m 644 "$bundle/app.jar" /opt/teza/backend/app.jar.next
unit=$(mktemp)
trap 'rm -f -- "$unit"' EXIT
sed "s|/usr/lib/jvm/java-21-openjdk/bin/java|$java|" \
  "$templates/teza-backend.service" > "$unit"
install -m 644 "$unit" /etc/systemd/system/teza-backend.service
systemctl daemon-reload
systemctl stop teza-backend.service
if [[ -f /opt/teza/backend/app.jar ]]; then
  cp -- /opt/teza/backend/app.jar /opt/teza/backend/app.jar.previous
fi
mv -- /opt/teza/backend/app.jar.next /opt/teza/backend/app.jar
install -m 644 "$bundle/COMMIT" /opt/teza/backend/COMMIT
systemctl enable teza-backend.service
systemctl start teza-backend.service

for attempt in {1..30}; do
  if curl --fail --silent --connect-timeout 1 --max-time 2 \
      "http://127.0.0.1:$port/actuator/health/readiness" > /dev/null; then
    printf 'Backend ready. Commit: '
    cat -- /opt/teza/backend/COMMIT
    exit 0
  fi
  sleep 2
done
fail "Readiness failed. Inspect: sudo journalctl -u teza-backend -n 100. Database migrations are NOT rolled back."
