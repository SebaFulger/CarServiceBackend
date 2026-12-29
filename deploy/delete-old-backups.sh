#!/usr/bin/env bash
# Deletes every file in /backups that is 30 days old, whoever made it. compose.yaml keeps this running.
set -euo pipefail

days=30
while :; do
  find /backups -type f -mmin +$((days * 24 * 60)) -print -delete
  # A file that was copied back to this server looks new, so the time in its name counts too.
  oldest=$(date -u -d "@$(($(date +%s) - days * 24 * 3600))" +%Y%m%dT%H%M%SZ)
  find /backups -type f -name '[0-9]*T[0-9]*Z-*' | while read -r file; do
    if [[ ${file##*/} < $oldest ]]; then
      echo "$file"
      rm -f -- "$file"
    fi
  done
  sleep 3600
done
