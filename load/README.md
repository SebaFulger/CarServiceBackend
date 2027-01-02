# Load tests

The stack of a server with 500 shops, 100,000 vehicles and 1,000,000 jobs in it, and people who use it. Docker with 10 GB of memory, Bash and 15 GB of disk are enough. Nothing else may run on the machine meanwhile.

```bash
load/run.sh up       # builds both images, starts the stack and fills it: 10 minutes
load/run.sh day      # yes or no: the busiest hour, 8 minutes of it
load/run.sh long     # 15 minutes with a backup in them, then twice as much for 5
load/run.sh ramp     # more and more until it breaks: 15 minutes
load/run.sh flood    # somebody fills the memory of nginx, from 5 and from 20 addresses: 9 minutes
load/run.sh down     # removes all of it
```

`up` a second time keeps the data and changes the server: `SERVER=large` has four processors, `DB_MEMORY=1536m` more memory for PostgreSQL, `DISK_READS=5000` a disk with so many reads in a second.

## On a server

Its own numbers are the only ones that count, so this belongs on the server of staging before shops are on it. The test starts a stack of its own next to the one that is there and publishes no port. Stop the other one first, or both share the memory: `docker compose --project-name carservice stop`, and `start` afterwards. Take the images of the release, and leave one or two processors to the people:

```bash
export SKIP_BUILD=1 SERVER_CPUS=0-2 CLIENT_CPUS=3 API_IMAGE=... WEB_IMAGE=... BACKUPS_IMAGE=...
load/run.sh up && load/run.sh day && load/run.sh flood; load/run.sh down
```

It needs a clone of this repository there. **Nobody has tried it on a server yet.**

## What is measured

- **The server:** `deploy/compose.yaml` with its limits for memory, two processors for all of it together, no swap, HTTPS through nginx. The people, the mail server and the storage have other processors.
- **The data:** `volume.sql`. One shop has a tenth of everything. Rows lie in the order of their time and not shop by shop, as in real life. `VolumeIT` loads a small one with every build, so that no migration breaks it unnoticed.
- **The load:** 12.5 screens in a second, which are 50 requests. 2,500 people are five for each shop. If all of them work in the same hour and open a screen every 3.3 minutes, that is 12.5. A million jobs in five years are 800 on a working day, so this is some fifteen times what the data stands for.
- **The mix,** of a hundred screens: 20 searches, 20 about vehicles, 20 about jobs, 15 for today and the calendar, 10 about customers and what is due, 10 on which something is saved, 5 copies of a phone. And a few PDFs, CSV files and photos. What each screen asks for is in `day.js`, as the web app does it.
- **Addresses:** 554, one for each shop and 55 for the people of the large one. So every limit stays on.
- **Limits:** p95 under 300 ms for each operation by itself, less than 0.1 % errors, no job lost or saved twice. Not normal requests: PDFs and photos 2 s, CSV 5 s, the list of all shops 1 s. `long` asks the same of the large shop by itself.

It says nothing about the way through the internet, which comes on top for a person.

## Measured

On 2027-01-02, release 2ab8c97, in Docker on a Mac with an Apple processor: two of its ten processors for the server, memory as in `deploy/compose.yaml`. Times are p95 in ms, of all shops and of the large one.

| | Requests a second | Errors | All | Large shop |
|---|---|---|---|---|
| The busiest hour, 10 minutes | 48 | 0 | 27 | 180 |
| The same while a backup is made, which takes 51 s | 48 | 0 | 30 | 252 |
| Twice as much, 5 minutes | 98 | 0 | 25 | 235 |
| Six times | 291 | 0.01 % | 168 | 571 |
| **Eight times: it breaks** | 359 | 0.05 % | **7203** | 7464 |
| **A disk with 5,000 reads a second** | 44 | **21 %** | **8389** | |
| The same with 1.5 GB for PostgreSQL instead of 512 MB (1) | 48 | 0 | 23 | 131 |
| The same with 1 GB (1) | 49 | 0.01 % | 26 | 134 |
| Four processors and 1.5 GB for PostgreSQL, ten times as much, fast disk | 483 | 0 | 23 | 135 |

(1) Two operations were over their limit, with few requests: with 1.5 GB the report of 12 months (517, of 8) and the list of all shops (1,266, of 2), with 1 GB only that list (1,028, of 6).

- **No job was lost or there twice** in any of them, also where one in ten was sent again.
- **The processor goes first,** and PostgreSQL has it: 1.75 of the two. Then 190 requests wait for the ten connections to the database. No container ran out of memory: the API had 770 MB of 1 GB at most, nginx 170 of 512 MB.
- **PostgreSQL reads too much from the disk:** 4.1 GB of data and 512 MB of memory are 90 MB or 7,000 reads in every second of the busiest hour. This Mac has a disk that hides it. A small server may not. With 1 GB it was 3 GB in the whole run instead of 25. The larger server did not break at all, but it had more of both, so nobody knows which of the two did it.
- **Too slow in the large shop,** p95 at 50 requests a second, and then with a backup next to it: search in the jobs 698 and 1,323, search everything 399 and 1,257, whom to call 381 and 632, numbers of today 310 and 1,227. Under 300 only without a backup: the list of jobs (272 and 1,173), the copy for a phone (259 and 1,312). With a backup these are 10 to 60 requests each. The report of 12 months is over 300 as well, asked for only a few times.
- **An index for the text of jobs alone does not help.** Tried with `pg_trgm`: PostgreSQL did not use it, because of how the query is written.

**The attack,** while 50 people work and the server has no swap:

| | People notice | nginx |
|---|---|---|
| 5 addresses for 90 s | Nothing: p95 29 ms, no errors | 270 MB |
| 20 addresses for 2 minutes | 7 s in which 8 of 1,467 requests fail, then p95 26 ms | Killed once and started again by Docker, then one worker killed, then 510 MB |

The API and the database did not notice. The site came back while the attack went on.

**What this does not say:** how fast the processors and the disk of a rented server are. That was not measured. So `up`, `day` and `flood` belong on the server itself before shops are on it. The disk matters most.
