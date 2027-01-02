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

It can only reach its own stack: the people and the attacker are in a network without a way out, and no setting names another address. `up` takes only an empty folder, and `down` deletes only one that `up` has made. `volume.sql` stops in a database that has a shop or an admin, because the password in it is public.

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
- **Limits:** p95 under 300 ms for each operation by itself, less than 0.1 % errors, no job lost or saved twice, and no alert. Not normal requests: PDFs and photos 2 s, CSV 5 s, the list of all shops 1 s. In `long` the large shop has 300 ms for all its requests together, 1 s for each operation and 2 s while a backup is made. Accepted and not solved: it has some fifty times the jobs of a small repair shop.

It says nothing about the way through the internet, which comes on top for a person.

## Measured

On 2027-01-02 in Docker on a Mac with an Apple processor: two of its ten processors for the server, memory as in `deploy/compose.yaml`. **The numbers are those of a Mac.** Times are p95 in ms, of all shops and of the large one.

**The last state that was measured,** API ddb11ff (60b3f4c and the tests) and web app 1a60add, PostgreSQL with 1.5 GB. What was repaired after that is not in it:

| | Requests a second | Errors | All | Large shop |
|---|---|---|---|---|
| The busiest hour, 10 minutes | 53 | 0 | 23 | 141 |
| The same while a backup is made, which takes 52 s | 54 | 0 | 23 | 145 |
| Twice as much, 5 minutes | 107 | 0 | 19 | 156 |
| The busiest hour on a disk with 5,000 reads a second, 5 minutes | 55 | 0 | 24 | 123 |

- While the first three rows were measured, other work ran on the Mac: a second stack and an emulator all the time, tests for five minutes. All numbers are under their limits all the same, so they stand, and a quiet machine would hardly be slower.
- **Every limit was kept, and no job was lost or there twice,** also where one in ten was sent again.
- **No alert fired or began.** At most 0.4 % of the answers took over 300 ms, and `SlowAnswers` needs 5 %. Nobody waited for a connection when Prometheus looked. 5.0 GB of memory were in use at most, with the people and everything else on this machine: of 8 GB that would leave 38 %, and `MemoryOfServer` needs less than 10 %. `DiskNearlyFull` looks at the disk of the Mac here and says nothing.
- **Single operations of the large shop take longer,** up to 491 ms, and up to 1,203 during the backup: the copy for a phone, search in the jobs (888), the numbers of today (670), search everything (532), the list of jobs (401). That shop has 100,000 jobs, some fifty times what a small repair shop has, so 1 s and 2 s are its limits for a single operation: **accepted, not solved.**
- **An index for the text of jobs alone does not help.** Tried with `pg_trgm`: PostgreSQL did not use it, because of how the query is written.

**Where it ends,** measured before, on API 2ab8c97, which gave PostgreSQL 512 MB:

| | Requests a second | Errors | All | Large shop |
|---|---|---|---|---|
| Six times the busiest hour | 291 | 0.01 % | 168 | 571 |
| **Eight times: it breaks** | 359 | 0.05 % | **7203** | 7464 |
| Ten times, with four processors and 1.5 GB for PostgreSQL | 483 | 0 | 23 | 135 |
| **The busiest hour on a disk with 5,000 reads a second** | 44 | **21 %** | **8389** | |

The processor went first, and PostgreSQL had it: 1.75 of the two. Then 190 requests waited for the ten connections to the database. The last row is why PostgreSQL has 1.5 GB now: with 512 MB it read 25 GB from the disk in eight minutes, and now 3.

**The attack** for two minutes, while 50 people work and nothing has swap. Measured on 57a0d86 and web app 90b1436, the first two rows before:

| Addresses | Memory of nginx | People notice | nginx |
|---|---|---|---|
| 20 | 512 MB | 106 requests fail in 25 s | Started again by Docker five times |
| 20 | 512 MB | 8 requests fail in 7 s | Ended twice |
| 20 | 512 MB | 1 request fails | Two workers killed |
| **20** | **1 GB, as it is now** | **Nothing,** p95 32 and 28 ms | **Not killed, twice tried. 970 MB at most** |
| 25, 40 | 1 GB | 300 questions in a minute, all answered | Two workers killed each time |

5 addresses are not noticed with either. The API and the database never noticed anything.

One address costs 48 MB in this attack, so 1 GB is enough for 20 and not for 22. One that does it better costs up to 110 MB (ADR 0006), and then nine are enough. What happens once the memory is gone is a matter of luck, as the first three rows show. **More memory moves the limit, and only the provider of the server can stop a flood.**
