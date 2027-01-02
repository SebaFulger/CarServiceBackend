#!/usr/bin/env bash
# What the owner does once: a pair of keys, a bucket for copies, and a key for the server that may only write into it. The
# runbook has the same policy.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

docker run --rm --network none --entrypoint age-keygen "$PROJECT-backups" >"$ANSWERS/private-key" 2>/dev/null
public=$(sed -n 's/^# public key: //p' "$ANSWERS/private-key")
sed "s/^BACKUP_PUBLIC_KEY=.*/BACKUP_PUBLIC_KEY=$public/" "$ANSWERS/server/.env" >"$ANSWERS/env"
mv "$ANSWERS/env" "$ANSWERS/server/.env"

server up --detach --wait --wait-timeout 60 elsewhere
server exec -T elsewhere versitygw admin --access owner --secret "$COPIES_KEY-of-the-owner" --endpoint-url http://127.0.0.1:7070 \
  create-user --access x --secret "$COPIES_KEY" --role user >/dev/null
cat >"$ANSWERS/only-write" <<'JSON'
{"Version": "2012-10-17", "Statement": [
  {"Effect": "Allow", "Principal": {"AWS": ["x"]}, "Action": ["s3:PutObject"], "Resource": ["arn:aws:s3:::copies/*"]}]}
JSON
[[ $(as_owner --request PUT http://elsewhere:7070/copies) == 200 ]] || fail "the storage for copies makes no bucket"
[[ $(as_owner --request PUT --data-binary @/answers/only-write 'http://elsewhere:7070/copies?policy') == 204 ]] \
  || fail "the storage for copies takes no policy"
