#!/usr/bin/env bash
# Prints the version of the product out of a CHANGELOG.md on the standard input: the number in its first heading, or
# "unreleased" (ADR 0007). Fails if the heading is neither.
set -euo pipefail

heading=$(grep -m 1 '^## ' || true)
if [[ $heading == '## Unreleased' ]]; then
  echo unreleased
elif [[ $heading =~ ^'## '([0-9]{1,3}\.[0-9]{1,2}\.[0-9]{1,2})' - '[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]]; then
  echo "${BASH_REMATCH[1]}"
else
  echo "The first heading of CHANGELOG.md has to be '## Unreleased' or such as '## 1.4.0 - 2027-03-01', and is '$heading'." >&2
  exit 1
fi
