#!/usr/bin/env bash
# Accounts need links from emails. They have to arrive, to lead to this site and to work once, here and on the stack of
# a server, whose mail server insists on TLS and a password.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

# link <its page> <command that prints the newest email>: waits for the email, notes the token for logs.sh and prints it.
link() {
  local page=$1 text token
  shift
  for _ in $(seq 40); do
    text=$("$@" 2>/dev/null || true)
    token=$(grep -oE "$page#[A-Za-z0-9_-]+" <<<"$text" | cut -d '#' -f 2 || true)
    if [[ -n $token ]]; then
      tee -a "$ANSWERS/private" <<<"$token"
      return
    fi
    sleep 0.5
  done
  fail "no email with a link to $page. The newest one: $text"
}
newest_to() { curl --silent --fail "http://127.0.0.1:$MAIL_PORT/view/latest.txt?query=to:$1"; }

owner=marker-owner@leak.test
colleague=marker-colleague@leak.test
printf '%s\n' "$owner" "$colleague" >>"$ANSWERS/private"
here=http://localhost:$WEB_PORT

registration='{"email":"'$owner'","language":"RO"}'
# Shop, name and password come from whoever reads the mailbox (ADR 0012).
confirmation() {
  echo '{"token":"'"$1"'","shopName":"Zefirelu","fullName":"Zefirelu","password":"cheie-dinamometrica","language":"RO"}'
}
expect_status 202 "a registration" send "$SITE/api/v1/auth/register" --data "$registration"
token=$(link "$here/confirm-registration" newest_to "$owner")
expect_status 200 "opening the link" send "$SITE/api/v1/auth/register/lookup" --data "{\"token\":\"$token\"}"
grep -q "\"email\":\"$owner\"" "$ANSWERS/body" || fail "the link of a registration does not say whose it is"
expect_status 204 "confirming a registration" send "$SITE/api/v1/auth/register/confirm" --data "$(confirmation "$token")"
expect_status 404 "confirming it again" send "$SITE/api/v1/auth/register/confirm" --data "$(confirmation "$token")"
expect_code "confirming it again" LINK_NOT_VALID
expect_status 200 "a new owner signs in" send "$SITE/api/v1/auth/login" --data "{\"email\":\"$owner\",\"password\":\"cheie-dinamometrica\"}"
signed_in=(--header "Authorization: Bearer $(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$ANSWERS/body")")

invitation="{\"email\":\"$colleague\",\"role\":\"MECHANIC\"}"
expect_status 201 "an invitation" send "$SITE/api/v1/invitations" "${signed_in[@]}" --data "$invitation"
token=$(link "$here/accept-invitation" newest_to "$colleague")
expect_status 204 "accepting an invitation" send "$SITE/api/v1/auth/invitations/accept" \
  --data "{\"token\":\"$token\",\"fullName\":\"Zefirelu\",\"password\":\"cheie-dinamometrica\"}"
expect_status 409 "inviting a colleague again" send "$SITE/api/v1/invitations" "${signed_in[@]}" --data "$invitation"
expect_status 202 "a forgotten password" send "$SITE/api/v1/auth/password-reset" --data "{\"email\":\"$owner\"}"
link "$here/reset-password" newest_to "$owner" >/dev/null
ok "a shop is registered, a colleague joins and a password can be reset through links in emails"

on_server_api() {
  server exec -T api wget -q -O /dev/null --header 'Content-Type: application/json' --post-data "$2" "http://127.0.0.1:8080/api/v1/auth/$1"
}
on_server_api register "$registration" || fail "on a server, nobody can register"
token=$(link https://carservice.test/confirm-registration \
  server exec -T mail wget -q -O - "http://127.0.0.1:8025/view/latest.txt?query=to:$owner")
on_server_api register/confirm "$(confirmation "$token")" || fail "on a server, a registration cannot be confirmed"
ok "with the settings of a server, the email goes through TLS with a password, and its link leads to the domain"
