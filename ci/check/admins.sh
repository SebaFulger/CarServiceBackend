#!/usr/bin/env bash
# The accounts of the people who run the platform: create-admin.sh takes only good passwords, shows them to nobody, and
# stores what the API can check.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

admin=marker-admin@leak.test
good='Zmark: opt căprioare\sar "9" garduri'
better="Zmark; zece-berze'n-fum \$HOME"
printf '%s\n' "$admin" "$good" "$better" >>"$ANSWERS/private"

sql() { server exec -T db psql --username postgres --no-align --tuples-only --quiet --set ON_ERROR_STOP=1 carservice --command "$1"; }
accounts() { sql "SELECT count(*) FROM platform_admins WHERE email = '$admin'"; }
sessions() { sql "SELECT count(*) FROM platform_admin_sessions"; }

# Notes what the script starts, with all arguments. In the place of the list of leaked passwords there is one with a single
# entry, so that this check does not need the service.
mkdir "$ANSWERS/admins"
leaked='correct horse battery staple'
hash=$(printf '%s' "$leaked" | openssl dgst -sha1 | sed 's/.* //' | tr '[:lower:]' '[:upper:]')
cat >"$ANSWERS/admins/docker" <<SCRIPT
#!/usr/bin/env bash
echo "docker \$*" >>"$ANSWERS/arguments"
exec "$(type -P docker)" "\$@"
SCRIPT
cat >"$ANSWERS/admins/curl" <<SCRIPT
#!/usr/bin/env bash
echo "curl \$*" >>"$ANSWERS/arguments"
[[ ! -e "$ANSWERS/no-list" ]] || exit 28
cat >>"$ANSWERS/asked"
echo "${hash:5}:42"
SCRIPT
chmod +x "$ANSWERS/admins/"*

# account <first answer> <second answer> <argument>...: what somebody sees is in $ANSWERS/screen.
account() {
  printf '%s\n%s\n' "$1" "$2" >"$ANSWERS/answers"
  shift 2
  PATH=$ANSWERS/admins:$PATH on_server python3 ci/check/terminal.py "$ANSWERS/answers" \
    "$ANSWERS/server/releases/r1-1/create-admin.sh" "$@" 2>&1 </dev/null \
    | tee "$ANSWERS/screen" >>"$ANSWERS/screens"
}
worked() { account "$@" || fail "create-admin.sh ${*:3}: $(cat "$ANSWERS/screen")"; }
# refused <what the script has to say> <what it was> <first answer> <second answer> <argument>...
refused() {
  if account "${@:3}"; then fail "create-admin.sh accepts $2"; fi
  grep -qF -- "$1" "$ANSWERS/screen" || fail "for $2, create-admin.sh says: $(cat "$ANSWERS/screen")"
}

refused 'two different' "two different passwords" "$good" "$better" "$admin"
refused 'less than 16' "15 characters" 'Zmark: 9 cocori' 'Zmark: 9 cocori' "$admin"
refused 'more than 72' "more than 72 bytes" "$good$good$better" "$good$good$better" "$admin"
refused 'no character' "an arrow" "$good"$'\e[D' "$good"$'\e[D' "$admin"
refused 'easy to guess' "the name of the account" 'Marker-Admin-CarService-2026' 'Marker-Admin-CarService-2026' "$admin"
refused 'easy to guess' "a word again and again" abcabcabcabcabcabcabc abcabcabcabcabcabcabc "$admin"
refused 'leaked' "a leaked password" "$leaked" "$leaked" "$admin"
touch "$ANSWERS/no-list"
refused 'Could not ask' "a password that nobody could compare with the leaked ones" "$good" "$good" "$admin"
rm "$ANSWERS/no-list"
refused 'has no account' "a new password for nobody" "$good" "$good" --new-password "$admin"
refused 'Usage' "something that is no email" "$good" "$good" "$admin'--"
if printf '%s\n%s\n' "$good" "$good" | PATH=$ANSWERS/admins:$PATH on_server \
  "$ANSWERS/server/releases/r1-1/create-admin.sh" "$admin" >"$ANSWERS/screen" 2>&1; then
  fail "create-admin.sh takes a password from a pipe"
fi
[[ $(accounts) == 0 ]] || fail "a refused password made an account"
ok "create-admin.sh refuses weak, leaked and mistyped passwords"

# post <path> <token or nothing> <JSON>: asks the API of this server and prints its answer. An error is in $ANSWERS/refusal.
post() {
  server exec -T api sh -c 'cat >/tmp/body && wget -q -O - --header "Content-Type: application/json" ${2:+--header "Authorization: Bearer $2"} \
    --post-file /tmp/body "http://127.0.0.1:8080/api/v1$1"; status=$?; rm /tmp/body; exit $status' sh "$1" "$2" <<<"$3" 2>"$ANSWERS/refusal"
}
get() {
  server exec -T api wget -q -O - --header "Authorization: Bearer $2" "http://127.0.0.1:8080/api/v1$1" 2>"$ANSWERS/refusal"
}
credentials() { python3 -c 'import json, sys; print(json.dumps({"email": sys.argv[1], "password": sys.argv[2]}))' "$1" "$2"; }
sign_in() { post /admin/sessions '' "$(credentials "$admin" "$1")" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p'; }
lists_shops() { get /admin/shops "$1" >"$ANSWERS/shops"; }
# not_let_in <what is wrong> <command>...
not_let_in() {
  if "${@:2}" >/dev/null; then fail "$1"; fi
  grep -q ' 401' "$ANSWERS/refusal" || fail "instead of a 401: $(cat "$ANSWERS/refusal")"
}

worked "$good" "$good" 'Marker-Admin@leak.test'
token=$(sign_in "$good") || fail "the API does not accept the password of a new account: $(cat "$ANSWERS/refusal")"
echo "$token" >>"$ANSWERS/private"
lists_shops "$token" || fail "a new account cannot see which shops there are"
refused 'has an account' "a second account for the same email" "$better" "$better" "$admin"
[[ $(sessions) == 1 ]] || fail "a refused account ended a session"
worked "$better" "$better" --new-password "$admin"
not_let_in "after a new password, the old sessions go on" lists_shops "$token"
not_let_in "after a new password, the old one still works" sign_in "$good"
token=$(sign_in "$better") || fail "the API does not accept a new password: $(cat "$ANSWERS/refusal")"
echo "$token" >>"$ANSWERS/private"
lists_shops "$token" || fail "nobody can use the platform area with a new password"

# What the account is for. The owner of this shop has the same password, because only its hash is at hand.
shop=00000000-0000-7000-8000-0000000000ad
owner=marker-suspended@leak.test
echo "$owner" >>"$ANSWERS/private"
sql "INSERT INTO shops (id, name, currency, time_zone, status, version, created_at, updated_at)
     VALUES ('$shop', 'Zefirelu', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now(), now());
     INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
     SELECT '$shop', '$shop', '$owner', 'Zefirelu', password_hash, 'OWNER', true, 0, now(), now()
     FROM platform_admins WHERE email = '$admin'"
owner_token=$(post /auth/login '' "$(credentials "$owner" "$better")" | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p') \
  || fail "the owner of a shop cannot sign in: $(cat "$ANSWERS/refusal")"
echo "$owner_token" >>"$ANSWERS/private"
get /vehicles "$owner_token" >/dev/null || fail "the owner of a shop cannot work: $(cat "$ANSWERS/refusal")"
not_let_in "the session of a shop opens the platform area" lists_shops "$owner_token"
not_let_in "the session of a platform admin opens a shop" get /vehicles "$token"
post "/admin/shops/$shop/suspend" "$token" '{"reason":"A check","version":0}' >"$ANSWERS/shop" \
  || fail "a platform admin cannot suspend a shop: $(cat "$ANSWERS/refusal")"
grep -q '"state":"SUSPENDED"' "$ANSWERS/shop" || fail "after suspend, a shop is not SUSPENDED: $(cat "$ANSWERS/shop")"
not_let_in "in a suspended shop people go on working" get /vehicles "$owner_token"
version=$(sql "SELECT version FROM shops WHERE id = '$shop'")
post "/admin/shops/$shop/reactivate" "$token" '{"reason":"A check","version":'"$version"'}' >"$ANSWERS/shop" \
  || fail "a platform admin cannot let a shop back in: $(cat "$ANSWERS/refusal")"
grep -q '"state":"ACTIVE"' "$ANSWERS/shop" || fail "after reactivate, a shop is not ACTIVE: $(cat "$ANSWERS/shop")"
post /auth/login '' "$(credentials "$owner" "$better")" >/dev/null || fail "after a suspension nobody can sign in: $(cat "$ANSWERS/refusal")"
ok "a platform admin can suspend a shop and let it back in, and neither can use the session of the other"

worked '' '' --remove "$admin"
not_let_in "an account that was removed still works" lists_shops "$token"
not_let_in "an account that was removed can sign in" sign_in "$better"
[[ $(accounts) == 0 ]] || fail "create-admin.sh --remove leaves the account in the database"
[[ $(sql "SELECT count(*) FROM pg_extension WHERE extname = 'pgcrypto'") == 0 ]] || fail "create-admin.sh leaves an extension behind"
ok "an account can be made, get another password and be removed, and the API accepts it only as long as it is there"

for secret in "$good" "$better" "$(printf '%s' "$good" | od -An -v -tx1 | tr -d ' \n')"; do
  if grep -qF -- "$secret" "$ANSWERS/screens" "$ANSWERS/arguments"; then fail "create-admin.sh shows a password"; fi
done
if grep -vqE '^url = "https://api.pwnedpasswords.com/range/[0-9A-F]{5}"$' "$ANSWERS/asked"; then fail "create-admin.sh sends more than the start of a hash"; fi
grep -q '^docker compose' "$ANSWERS/arguments" || fail "nobody has noted what create-admin.sh starts"
ok "no password is on the screen, in the arguments of a program or sent to somebody"
