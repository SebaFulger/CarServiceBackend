# Load tests

The whole stack of a server with 500 shops, 100,000 vehicles and 1,000,000 jobs in it, and people who use it. Docker, Bash and about 15 GB of disk are enough.

```bash
load/run.sh up       # builds both images, starts the stack, fills it: 10 minutes
load/run.sh day      # yes or no: the busiest hour, 8 minutes of it
load/run.sh long     # 15 minutes with a backup in them, then twice as much for 5
load/run.sh ramp     # more and more, until it breaks: 15 minutes
load/run.sh flood    # somebody fills the memory of nginx from 5 and from 20 addresses: 9 minutes
load/run.sh down     # removes all of it
```

`SERVER=large` gives the stack four processors instead of two. `RATE` is the number of screens in a second. Nothing else may run on the machine meanwhile.
