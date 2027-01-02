#!/usr/bin/env bash
# The copies of the backups elsewhere: nobody can read one without the key of the owner, the server can only add to them, and one
# that the storage refuses is sent later.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

backups=$ANSWERS/server/backups
outgoing=$ANSWERS/server/outgoing
bucket=http://elsewhere:7070/copies
as_server() { elsewhere x "$COPIES_KEY" "$@"; }
look() { PROJECT=$PROJECT-server SSH_TARGET=here SSH_KEY=none SSH_KNOWN_HOSTS=none ci/look-at-backups.sh >"$ANSWERS/look" 2>&1; }
names() { as_owner "$bucket?prefix=nightly/" | grep -oE '<Key>[^<]*' | sed 's/<Key>//' | sort; }
newest() { find "$backups" -name '*Z-nightly.dump' | sort | tail -n 1; }
wait_for() {
  for _ in $(seq "$1"); do
    if "${@:2}"; then return; fi
    sleep 1
  done
  return 1
}
# Takes the copy <name> out of the bucket. The status is at the end of the answer.
fetch() { as_owner "$bucket/$1" --output - >"$ANSWERS/answer" && head -c $(($(wc -c <"$ANSWERS/answer") - 3)) "$ANSWERS/answer" >"$ANSWERS/copy"; }
decrypt() { docker run --rm --interactive --network none --volume "$1:/copy:ro" --entrypoint age "$PROJECT-backups" --decrypt --identity - /copy <"$ANSWERS/private-key"; }
backup_again() {
  local file
  for file in "$backups"/*Z-nightly.dump "$backups"/*Z-between.dump; do
    if [[ -f $file ]]; then rm "$file"; fi
  done
  wait_for 30 has_backup || fail "nobody makes a backup"
}
has_backup() { [[ -n $(newest) ]]; }
is_elsewhere() {
  local time
  time=$(basename "$(newest)")
  grep -q "^nightly/${time%%-*}-[0-9a-f]\{16\}\.dump\.age$" <<<"$(names)"
}
says() { grep -q "$1" <<<"$(server logs --no-log-prefix copies 2>&1)"; }

for _ in $(seq 30); do
  if look; then break; fi
  sleep 1
done
look || fail "on a new server no backup gets elsewhere: $(cat "$ANSWERS/look")"

# --- One gets there ---

backup_again
wait_for 30 is_elsewhere || { server logs copies >&2; fail "a backup is not elsewhere: $(names)"; }
name=$(names | tail -n 1)
fetch "$name"
decrypt "$ANSWERS/copy" >"$ANSWERS/decrypted" || fail "a copy cannot be decrypted with the key of the owner"
cmp -s "$ANSWERS/decrypted" "$(newest)" || fail "a copy is not the backup that is on the server"
if grep -qa PGDMP "$ANSWERS/copy"; then fail "a copy can be read without a key"; fi
# One byte in the middle.
cp "$ANSWERS/copy" "$ANSWERS/changed"
middle=$(($(wc -c <"$ANSWERS/copy") / 2))
byte=$(od -An -tu1 -j "$middle" -N 1 "$ANSWERS/copy" | tr -d ' ')
# shellcheck disable=SC2059
printf "\\$(printf %03o $(((byte + 1) % 256)))" | dd of="$ANSWERS/changed" bs=1 seek="$middle" conv=notrunc 2>/dev/null
if decrypt "$ANSWERS/changed" >/dev/null 2>&1; then fail "a copy that somebody has changed is decrypted"; fi
ok "a backup gets elsewhere, only the key of the owner opens it, and not if one byte has changed"

# --- What the server can do with them ---

for what in "list $bucket" "read $bucket/$name" "delete $bucket/$name --request DELETE"; do
  read -r -a words <<<"$what"
  status=$(as_server "${words[@]:1}")
  [[ $status == *403 ]] || fail "the key of the server can ${words[0]} copies: $status"
done
is_elsewhere || fail "a copy has gone"
random=${name##*-}
if server logs backups copies 2>&1 | grep -F "${random%%.*}"; then fail "a log has the name of a copy, and the server could overwrite it"; fi
if grep -rF "${random%%.*}" "$outgoing" || find "$outgoing" | grep -F "${random%%.*}"; then fail "the server remembers the name of a copy"; fi
ok "the key of the server can neither list, read nor delete, and nothing on the server knows the name of a copy to overwrite"

inside=$(server ps --quiet copies)
if docker inspect "$inside" --format '{{.Config.Env}}' | grep -E 'PGPASSWORD|BACKUP_PASSWORD|DB_PASSWORD'; then fail "the container for copies has a password of the database"; fi
mounts=$(docker inspect "$inside" --format '{{range .Mounts}}{{.Destination}} {{end}}' | tr ' ' '\n' | grep . | sort | paste -s -d ' ' -)
[[ $mounts == "/copies.sh /metrics /outgoing /usr/local/bin/sleep" ]] || fail "the container for copies sees: $mounts"
if server exec -T copies pg_isready --host db --timeout 3 >/dev/null; then fail "the container for copies reaches the database"; fi
server exec -T backups pg_isready --host db --timeout 3 >/dev/null || fail "pg_isready does not find the database, so this says nothing"
if server exec -T backups curl --silent --max-time 5 --output /dev/null http://elsewhere:7070/; then fail "the container that saves the database has a way out"; fi
server exec -T copies curl --silent --max-time 5 --output /dev/null http://elsewhere:7070/ || fail "curl does not find the storage, so this says nothing"
ok "whoever sends the copies reaches no database, no password of it and no file that is not encrypted, and whoever saves has no way out"

# --- Somebody is in the container for copies ---

# Links under every name that backups.sh uses, to the backup that is there. It must neither write into it nor delete it.
before=$(newest)
sum=$(openssl dgst -sha256 "$before" | sed 's/.* //')
for name in unfinished encrypted nightly between; do
  server exec -T copies sh -c 'rm -rf "/outgoing/$1" && ln -s "$2" "/outgoing/$1"' sh "$name" "/backups/$(basename "$before")"
done
server exec -T copies ln -s /backups /outgoing/nightly-20270101T000000Z-0.dump.age
# A number of the other container with a label, so that both would count.
server exec -T copies sh -c 'echo "carservice_backup_last_seconds{x=\"1\"} 9999999999" >/metrics/x.prom'
touch "$ANSWERS/evening"
mv "$before" "$backups/20270101T000000Z-by-hand.dump"
server exec -T copies sh -c 'for link in unfinished encrypted nightly between; do ln -sf /backups/20270101T000000Z-by-hand.dump "/outgoing/$link"; done'
wait_for 30 has_backup || fail "links in the folder of the copies stop the backups"
wait_for 30 is_elsewhere || fail "links in the folder of the copies stop the copies: $(server logs --tail 5 copies 2>&1)"
[[ $(openssl dgst -sha256 "$backups/20270101T000000Z-by-hand.dump" | sed 's/.* //') == "$sum" ]] || fail "a link in the folder of the copies has destroyed a backup"
server exec -T backups pg_restore --list "/backups/$(basename "$(newest)")" >/dev/null || fail "a link in the folder of the copies has destroyed the new backup"
rm "$backups/20270101T000000Z-by-hand.dump"
server exec -T copies sh -c 'rm -f /outgoing/unfinished /outgoing/encrypted /outgoing/nightly /outgoing/between /metrics/x.prom'
ok "whoever takes over the container for copies cannot destroy a backup"

# --- The storage refuses, and then it hangs ---

waiting() { find "$outgoing/send" -name 'nightly-*.dump.age'; }
is_waiting() { [[ -n $(waiting) ]]; }
gone() { ! is_waiting; }
[[ $(as_owner --request DELETE "$bucket?policy") == 20? ]] || fail "the policy cannot be taken away"
backup_again
wait_for 30 says 'did not take the last nightly backup: 403' || fail "nobody says that the storage refuses: $(server logs copies 2>&1)"
first=$(waiting)
# As if six hours had passed since the last one that arrived.
echo 20270101T000000Z >"$outgoing/send/sent"
is_missed() { ! look; }
wait_for 30 is_missed || fail "copies that do not arrive go unnoticed"
grep -q 'The last backup is not elsewhere' "$ANSWERS/look" || fail "nobody says that the copies are missing: $(cat "$ANSWERS/look")"
server pause elsewhere >/dev/null 2>&1
wait_for 90 says 'did not take the last nightly backup: no answer' || fail "a storage that hangs is waited for without end"
server unpause elsewhere >/dev/null 2>&1
[[ $(waiting) == "$first" ]] || fail "after a failure it is not the same file that waits: $first, $(waiting)"
[[ $(as_owner --request PUT --data-binary @/answers/only-write "$bucket?policy") == 204 ]] || fail "the policy cannot be put back"
wait_for 90 gone || fail "a copy that was refused is not sent again: $(server logs copies 2>&1 | tail -n 3)"
grep -qx "nightly/$(basename "$first" | sed 's/^nightly-//')" <<<"$(names)" || fail "another file has arrived than the one that was refused"
wait_for 30 look || fail "after a copy has arrived, they are still said to be missing: $(cat "$ANSWERS/look")"
ok "a copy that the storage refuses or does not answer for is noticed, and the same file is sent again"

# --- Half of the settings ---

for name in BACKUP_PUBLIC_KEY COPIES_SECRET_KEY; do
  cp "$ANSWERS/server/.env" "$ANSWERS/env"
  sed "s/^$name=.*/$name=/" "$ANSWERS/env" >"$ANSWERS/server/.env"
  if on_server "$ANSWERS/server/releases/r1-1/deploy.sh" r1-1 >"$ANSWERS/deploy" 2>&1; then status=0; else status=$?; fi
  cp "$ANSWERS/env" "$ANSWERS/server/.env"
  [[ $status != 0 ]] || fail "deploy.sh deploys without $name: $(cat "$ANSWERS/deploy")"
  grep -q "missing in .*: $name. All of them, or none" "$ANSWERS/deploy" \
    || fail "deploy.sh takes half of the settings for copies: $(cat "$ANSWERS/deploy")"
  grep -q 'before it changed anything' "$ANSWERS/deploy" || fail "deploy.sh looks at the settings for copies too late"
done
ok "deploy.sh stops if only some of the settings for copies are there"
