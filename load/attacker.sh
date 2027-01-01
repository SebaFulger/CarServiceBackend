#!/bin/sh
# attacker.sh <addresses> <seconds>: one container with so many addresses, and a process for every five of them.
set -eu
n=1
while [ $n -le "$1" ]; do
  ip address add "198.18.9.$n/16" dev eth0
  n=$((n + 1))
done
n=1
while [ $n -le "$1" ]; do
  node /load/attacker.mjs "$n" "$((n + 4))" "$2" &
  n=$((n + 5))
done
wait
