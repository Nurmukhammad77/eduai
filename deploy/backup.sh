#!/usr/bin/env bash
# Daily database backup (installed as /usr/local/bin/eduai-backup, run by cron at 03:30).
# Restore example:  sudo -u postgres pg_restore -d eduai --clean /var/backups/eduai/eduai-2026-12-01.dump
set -euo pipefail
DIR=/var/backups/eduai
mkdir -p "$DIR"
FILE="$DIR/eduai-$(date +%F).dump"
sudo -u postgres pg_dump -Fc eduai > "$FILE.tmp"
mv "$FILE.tmp" "$FILE"
chmod 600 "$FILE"
find "$DIR" -name 'eduai-*.dump' -mtime +14 -delete
