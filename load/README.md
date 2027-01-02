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

## What is measured

- **The server:** `deploy/compose.yaml` with its limits for memory, two processors for all of it together, no swap, HTTPS through nginx. The people, the mail server and the storage have other processors.
- **The data:** `volume.sql`. One shop has a tenth of everything. Rows lie in the order of their time and not shop by shop, as in real life. `VolumeIT` loads a small one with every build, so that no migration breaks it unnoticed.
- **The load:** 12.5 screens in a second, which are 50 requests. 2,500 people are five for each shop. If all of them work in the same hour and open a screen every 3.3 minutes, that is 12.5. A million jobs in five years are 800 on a working day, so this is some fifteen times what the data stands for.
- **The mix,** of a hundred screens: 20 searches, 20 about vehicles, 20 about jobs, 15 for today and the calendar, 10 about customers and what is due, 10 on which something is saved, 5 copies of a phone. And a few PDFs, CSV files and photos. What each screen asks for is in `day.js`, as the web app does it.
- **Addresses:** 554, one for each shop and 55 for the people of the large one. So every limit stays on.
- **Limits:** p95 under 300 ms for each operation by itself, less than 0.1 % errors, no job lost or saved twice. Not normal requests: PDFs and photos 2 s, CSV 5 s, the list of all shops 1 s. `long` asks the same of the large shop by itself.

It says nothing about the way through the internet, and each answer is some 10 to 50 ms slower for a person.
