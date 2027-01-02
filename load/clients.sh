#!/bin/sh
# Gives this container an address for each shop, and the large one a tenth of all: its people sit in many places. k6 takes
# them in turn for its virtual users, and day.js knows by their number which shop each is from.
set -eu
addresses=554
n=0
while [ $n -lt $addresses ]; do
  host=$((n + 257))
  ip address add "198.18.$((host / 256)).$((host % 256))/16" dev eth0
  # The container of the run before had the same. Otherwise nginx answers that one for half a minute.
  arping -q -c 1 -A -I eth0 "198.18.$((host / 256)).$((host % 256))" >/dev/null &
  n=$((n + 1))
done
last=$((addresses + 256))
exec k6 run --quiet --local-ips "198.18.1.1-198.18.$((last / 256)).$((last % 256))" /load/day.js
