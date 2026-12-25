#!/bin/bash
# Installs the service on this Mac from a committed version, never from the working tree.
#   scripts/install-service.sh          install what is committed now, and restart the service
#   scripts/install-service.sh back     go back to the version before
#   (~/.local/bin/pi-launcher hands-off on|off: look only, so nothing real is sent or changed)
#   scripts/install-service.sh remove   stop it and take it off this Mac. Your data stays.
# If the new version doesn't answer within 30 seconds, it goes back by itself.
set -euo pipefail
cd "$(dirname "$0")/.."
NAME=com.ryderdavid.pi-launcher
HOME_DIR="$HOME/.local/share/pi-launcher"
APPS="$HOME_DIR/app"
PLIST="$HOME/Library/LaunchAgents/$NAME.plist"
LOG="$HOME/Library/Logs/pi-launcher.log"
COMMAND="$HOME/.local/bin/pi-launcher"
CONFIG="$HOME/.config/pi-launcher/config.json"
NODE=/opt/homebrew/bin/node
DB="$HOME_DIR/launcher.db"
me="gui/$(id -u)"
# Starts this Mac's background jobs with one set of macOS permissions (~/Code/studio-launcher). It only accepts the
# exact command below: after changing it, take a new snapshot there. Without it the service starts by itself.
LAUNCHER="$HOME/Applications/Studio Launcher.app/Contents/MacOS/studio-launcher"
through=""; [ -x "$LAUNCHER" ] && through="<string>$LAUNCHER</string><string>$NAME</string><string>--</string>"

stop() {
  launchctl bootout "$me/$NAME" 2>/dev/null || true
  for _ in $(seq 40); do launchctl print "$me/$NAME" >/dev/null 2>&1 || return 0; sleep 0.25; done
  echo "The service didn't stop." >&2; return 1
}
start() { launchctl bootstrap "$me" "$PLIST"; }
answers() { # the version that must answer
  for _ in $(seq 60); do
    [ "$("$COMMAND" version 2>/dev/null || true)" = "$1" ] && return 0
    sleep 0.5
  done
  return 1
}
use() { ln -sfn "$APPS/$1" "$APPS/next.link" && mv -fh "$APPS/next.link" "$APPS/current"; }
current() { [ -L "$APPS/current" ] && basename "$(readlink "$APPS/current")" || true; }
layout() { /usr/bin/sqlite3 "$1" "PRAGMA user_version;"; }
go_back() { # to this version. The database goes back too, but only if the newer version changed its layout.
  stop
  if [ -f "$APPS/$1/database-after.db" ] && [ "$(layout "$DB")" != "$(layout "$APPS/$1/database-after.db")" ]; then
    [ -f "$DB" ] && mv -f "$DB" "$HOME_DIR/backups/replaced-$(date +%Y%m%d-%H%M%S).db"
    rm -f "$DB-wal" "$DB-shm"
    cp "$APPS/$1/database-after.db" "$DB"
    # What was about to happen then may have happened since. It is shown as "to check", and never done twice.
    /usr/bin/sqlite3 "$DB" "UPDATE items SET unknown_of=CASE status WHEN 'undoing' THEN 'undo' ELSE 'do' END, status='unknown', not_before=NULL, reason='The service went back to an older version, so check whether this happened.' WHERE status IN ('approved','executing','undoing');"
  fi
  use "$1"; start
  answers "$1" && echo "Back on $1."
}

mkdir -p "$APPS" "$HOME_DIR/backups"; chmod 700 "$HOME_DIR"
case "${1:-install}" in
  back)
    before=$(cat "$APPS/before" 2>/dev/null || true)
    [ -n "$before" ] && [ -d "$APPS/$before" ] || { echo "There is no version to go back to."; exit 1; }
    go_back "$before"; rm -f "$APPS/before"; exit ;;
  remove) stop; rm -f "$PLIST" "$COMMAND"; echo "Removed. Your data is still in $HOME_DIR."; exit ;;
  install) ;;
  *) echo "Use: install-service.sh [back|remove]"; exit 1 ;;
esac

[ -z "$(git status --porcelain service catalog)" ] || { echo "Commit the service first."; exit 1; }
version="$(sed -n 's/^pi.version=//p' gradle.properties)-$(git rev-parse --short HEAD)"
old=$(current)
if [ ! -d "$APPS/$version" ]; then
  new="$APPS/$version.new"; rm -rf "$new"; mkdir -p "$new"
  git archive HEAD service catalog | tar -x -C "$new"
  rm -rf "$new/service/test"
  (cd "$new/service" && npm ci --omit=dev --ignore-scripts --no-audit --no-fund --silent)
  echo "$version" > "$new/service/VERSION"
  mv "$new" "$APPS/$version"
fi

mkdir -p "$(dirname "$COMMAND")"
cat > "$COMMAND" <<SH
#!/bin/sh
exec $NODE --disable-warning=ExperimentalWarning "$APPS/current/service/src/main.ts" "\$@"
SH
chmod 755 "$COMMAND"
cat > "$PLIST" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$NAME</string>
  <key>ProgramArguments</key><array>$through<string>$NODE</string><string>--disable-warning=ExperimentalWarning</string><string>$APPS/current/service/src/main.ts</string><string>serve</string></array>
  <key>WorkingDirectory</key><string>$HOME_DIR</string>
  <key>EnvironmentVariables</key><dict><key>PATH</key><string>/opt/homebrew/bin:/usr/bin:/bin</string></dict>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>10</integer>
  <key>ExitTimeOut</key><integer>20</integer>
  <key>StandardOutPath</key><string>$LOG</string>
  <key>StandardErrorPath</key><string>$LOG</string>
</dict></plist>
XML
plutil -lint -s "$PLIST"

stop
[ -f "$LOG" ] && [ "$(stat -f %z "$LOG")" -gt 10000000 ] && mv -f "$LOG" "$LOG.1"
# The service is stopped, so the copy is whole. It belongs to the version that wrote it.
if [ -f "$DB" ]; then
  /usr/bin/sqlite3 "$DB" "PRAGMA wal_checkpoint(TRUNCATE);" >/dev/null
  copy="$HOME_DIR/backups/$(date +%Y%m%d-%H%M%S)-${old:-first}.db"; cp "$DB" "$copy"; chmod 600 "$copy"
  [ -n "$old" ] && [ "$old" != "$version" ] && cp "$copy" "$APPS/$old/database-after.db"
fi
use "$version"; start
if answers "$version"; then
  echo "Running $version."
  [ -n "$old" ] && [ "$old" != "$version" ] && echo "$old" > "$APPS/before"
  # Keeps this version, the one before it, and the last ten copies of the database.
  for dir in "$APPS"/*/; do d=$(basename "$dir"); case "$d" in current|"$version"|"$(cat "$APPS/before" 2>/dev/null)") ;; *) rm -rf "${APPS:?}/$d" ;; esac; done
  ls -t "$HOME_DIR"/backups/*.db 2>/dev/null | tail -n +11 | while read -r f; do rm -f "$f"; done
else
  echo "$version doesn't answer. The last lines of its log:"; tail -5 "$LOG" | cut -c1-300
  if [ -n "$old" ] && [ "$old" != "$version" ]; then go_back "$old"; else stop; fi
  exit 1
fi
