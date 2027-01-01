#!/usr/bin/env bash
# Accounts of the people who run the platform. They have nothing to do with the shops (ADR 0009).
#   create-admin.sh <email>                  a new account
#   create-admin.sh --new-password <email>   another password, which also ends the sessions of this account
#   create-admin.sh --remove <email>         switches the account off for good, and ends its sessions
# It asks for the password in the terminal. See docs/runbook.md.
set +x
set -euo pipefail

action=create
case ${1-} in
  --new-password | --remove)
    action=${1#--}
    shift
    ;;
esac
if [[ $# -ne 1 || ${#1} -gt 254 || ! $1 =~ ^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$ ]]; then
  echo "Usage: create-admin.sh [--new-password | --remove] <email>" >&2
  exit 2
fi
# Whoever sends a password through a pipe has it in the history of the shell.
if [[ $action != remove && ! -t 0 ]]; then
  echo "Run this in a terminal, over SSH with: ssh -t" >&2
  exit 2
fi
email=$(tr '[:upper:]' '[:lower:]' <<<"$1")

# shellcheck source=deploy/database.sh
source "$(dirname "${BASH_SOURCE[0]}")/database.sh"
in_accounts() { sql --dbname carservice --set email="$email"; }

known=$(in_accounts <<<"SELECT count(*) FROM platform_admins WHERE email = :'email'")
if [[ $action == create && $known == 1 ]]; then
  echo "$email has an account. For another password: create-admin.sh --new-password $email" >&2
  exit 1
elif [[ $action != create && $known == 0 ]]; then
  echo "$email has no account." >&2
  exit 1
fi

if [[ $action == remove ]]; then
  # For restore.sh, or an older backup would bring the account back. Before the account is gone, and only its random id.
  (umask 077 && in_accounts <<<"SELECT id FROM platform_admins WHERE email = :'email'" >>"$home/removed-admins")
  in_accounts <<<"DELETE FROM platform_admins WHERE email = :'email'"
  echo "$email has no account any more."
  exit
fi

# From here on the password goes only through pipes. Everyone on the server can read the arguments of a program, and Bash
# may write the text after <<< to the disk.
typed() { printf '%s' "$password"; }

# Succeeds if other people had this password in a leak. The service gets five characters of its hash, like from the API.
is_leaked() {
  local hash listed
  hash=$(typed | openssl dgst -sha1 | sed 's/.* //' | tr '[:lower:]' '[:upper:]')
  if ! listed=$(printf 'url = "https://api.pwnedpasswords.com/range/%s"\n' "${hash:0:5}" \
    | curl --config - --fail --silent --max-time 10); then
    echo "Could not ask whether this password has leaked. Try again later." >&2
    exit 1
  fi
  [[ $listed == *"${hash:5}:"* ]]
}

# Prints why nobody should use this password, or nothing.
weakness() {
  local rest word
  rest=$(typed | tr '[:upper:]' '[:lower:]')
  for word in "${email%@*}" carservice password parola admin; do rest=${rest//"$word"/}; done
  if [[ ${#password} -lt 16 ]]; then
    echo "it has less than 16 characters"
  elif [[ $(typed | wc -c) -gt 72 ]]; then
    echo "it has more than 72 bytes, and the rest would not count"
  elif [[ $password == *[[:cntrl:]]* ]]; then
    echo "it has a key in it that is no character, such as an arrow"
  elif [[ $(printf '%s' "$rest" | fold -w 1 | sort -u | wc -l) -lt 6 ]]; then
    echo "it is easy to guess"
  elif is_leaked; then
    echo "it is in a list of leaked passwords"
  fi
}

IFS= read -rsp "New password for $email, at least 16 characters: " password
echo
IFS= read -rsp "The same again: " again
echo
if [[ $password != "$again" ]]; then
  echo "These were two different passwords. Nothing has changed." >&2
  exit 1
fi
weak=$(weakness)
if [[ -n $weak ]]; then
  echo "Take another password: $weak. Nothing has changed." >&2
  exit 1
fi

# The database hashes it, in the way of the API. What that needs is gone with the ROLLBACK. The same strength as for shops,
# so that the time of a sign-in does not tell whether an email has an account.
{
  cat <<'SQL'
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE TEMPORARY TABLE typed (password text);
COPY typed FROM STDIN;
SQL
  typed | od -An -v -tx1 | tr -d ' \n'
  printf '\n%s\n' '\.'
  cat <<'SQL'
SELECT '{bcrypt}' || crypt(convert_from(decode(password, 'hex'), 'UTF8'), gen_salt('bf', 10)) AS hash FROM typed \gset
ROLLBACK;
SQL
  if [[ $action == create ]]; then
    echo "INSERT INTO platform_admins (id, email, password_hash, created_at) VALUES (gen_random_uuid(), :'email', :'hash', now());"
  else
    # The account first. A sign-in with the old password waits for it, and must not leave a session behind.
    cat <<'SQL'
BEGIN;
UPDATE platform_admins SET password_hash = :'hash' WHERE email = :'email';
DELETE FROM platform_admin_sessions WHERE admin_id = (SELECT id FROM platform_admins WHERE email = :'email');
COMMIT;
SQL
  fi
} | in_accounts
echo "$email can sign in at /admin with this password."
