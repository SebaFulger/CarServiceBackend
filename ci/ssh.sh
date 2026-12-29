# shellcheck shell=bash
# Gives a script the function remote, which runs a command on a server. SSH_TARGET is user@host, SSH_KEY the private key,
# SSH_KNOWN_HOSTS the known_hosts lines of the server.
: "${SSH_TARGET:?is not set, see docs/runbook.md}"
: "${SSH_KEY:?is not set, see docs/runbook.md}"
: "${SSH_KNOWN_HOSTS:?is not set, see docs/runbook.md}"

secrets=$(mktemp -d)
trap 'rm -rf "$secrets"' EXIT
(umask 077 && printf '%s\n' "$SSH_KEY" >"$secrets/key")
printf '%s\n' "$SSH_KNOWN_HOSTS" >"$secrets/known_hosts"

remote() {
  ssh -i "$secrets/key" -o IdentitiesOnly=yes -o BatchMode=yes -o ServerAliveInterval=15 \
    -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$secrets/known_hosts" "$SSH_TARGET" "$@"
}
