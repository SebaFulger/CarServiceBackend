#!/bin/sh
# attacker.sh <addresses> <seconds>: one container with so many addresses, and a process for every five of them.
set -eu
n=1
while [ $n -le "$1" ]; do
  ip address add "198.18.9.$n/16" dev eth0
  # The container before this one may have had it. nginx would go on answering that one for a while.
  arping -q -c 1 -A -I eth0 "198.18.9.$n" >/dev/null || true
  n=$((n + 1))
done
n=1
while [ $n -le "$1" ]; do
  node /load/attacker.mjs "$n" "$((n + 4 < $1 ? n + 4 : $1))" "$2" &
  n=$((n + 5))
done
wait
