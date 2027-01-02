# Runbook

How to run CarService on a server: set it up, deploy, go back, restore, and find out what is wrong. To run it on your
own machine, see `README.md`.

A release is three images with one tag, such as `r42-1`: the API, nginx with the web app, and the one that makes the backups.
GitHub builds them, tests them together and publishes them. A server is one machine with Docker. Everything about it is in `/opt/carservice`:

| Path | What it is |
|---|---|
| `.env`, `api.env` | Settings and secrets |
| `releases/<tag>/` | The files of each release: `compose.yaml`, `deploy.sh`, monitoring, and `deploy.log` of the last deploy of all |
| `backups/` | The database of every night for 30 days, of every four hours for 3, and from before each of the last deploys |
| `metrics/` | When the last backup and the last copy were made, for the alerts, in a folder for each |
| `outgoing/` | `send/` has the next copy for the bucket elsewhere, encrypted. Usually there are only two notes |
| `releases.log` | What was deployed when, and whether it worked |
| `removed-admins` | Ids of accounts of the platform that were removed, so that no restore brings one back |
| `db/` | A script that PostgreSQL runs once, on an empty database |

**Tried on a test server on 2026-12-29:** deploying, going back, backups, restoring, replacing the signing key and the
database passwords, renewing certificates, and Prometheus with Grafana, but these two by themselves and not as part of a
deploy. **Not tried yet,** because it needs accounts or a real server: everything on GitHub, the stores of Apple and
Google, `docker login`, Let's Encrypt itself, and the tunnel to Grafana. `ci/check.sh` tries the backups and their copies, `restore.sh`,
`discard-unknown-files.sh`, `create-admin.sh`, the alerts, the deletion of old backups and emails over TLS in every run, but they
have not run on a server yet.

## What the owner has to create

Nothing of this can be in the repository. The steps are in the two sections after this one.

| What | Where it goes |
|---|---|
| A server with an x86-64 processor for staging, and one for production | |
| A domain for each, with an A record and **no AAAA record** | `SITE_DOMAIN` in `.env` on the server |
| Two deploy keys, so that each repository can read the other one | `WEB_REPO_KEY` in the API's repository, `API_REPO_KEY` in the web repository, each under Actions **and** under Dependabot |
| Protection of `main` and three environments on GitHub, see [Once: GitHub](#once-github) | Settings of both repositories |
| An SSH key for each server | Secret `SSH_KEY` in the environments `staging` and `production` of the API's repository |
| The address and the host key of each server | Variables `HOST` and `KNOWN_HOSTS` in the same environment |
| A personal access token (classic) with only `read:packages` | `docker login` on each server |
| Passwords and a signing key | `.env` and `api.env` on each server |
| An account with an email provider in the EU, see [Email](#email) | `SPRING_MAIL_...`, `APP_MAIL_FROM` in `api.env` |
| A mailbox that someone reads every day, see [An owner has lost the account](#an-owner-has-lost-the-account) | `APP_MAIL_SUPPORT` in `api.env` |
| If customers should get messages, a lawyer's yes to their words, and an address for them at the provider above, see [Messages to customers](#messages-to-customers) | `APP_MESSAGES_FROM` in `api.env` |
| If they should get them by SMS too, an account at SMSAPI, and a decision about what it may cost: 44 EUR a day at most, as it is set | `APP_SMS_...` in `api.env` |
| For photos and documents, storage in the EU, see [Files](#files) | `APP_STORAGE_...`, `APP_SCANNER` in `api.env`, `WEB_FILES_ORIGIN` in `.env` |
| **A bucket for copies of the backups,** at another company than the server, and a pair of keys, see [Copies elsewhere](#copies-elsewhere) | `BACKUP_PUBLIC_KEY`, `COPIES_...` in `.env`. The private key goes in the password manager and on paper, and never on a server |
| **Emails about alerts,** a mail server for them, and a service outside that notices when the whole server is gone, see [Alerts](#alerts) | `ALERTS_...` in `.env` |
| If wanted, two Sentry projects. **First name the company in `APP_LEGAL_ERRORREPORTS`,** or the privacy policy does not say who gets the data | `API_SENTRY_DSN`, `WEB_SENTRY_DSN` in `.env` |
| For the phone apps, accounts at Apple and Google and three keys, see [The phone apps](#the-phone-apps) | Secrets in the environment `apps` and variables in the API's repository, `WEB_APP_ID`, `WEB_APPLE_TEAM`, `WEB_ANDROID_CERTIFICATE` in `.env` |
| If the apps should get notifications, one more key from each of the two, see [Notifications](#notifications) | `APP_PUSH_...` in `api.env` |

Without `HOST` in the environment `staging`, a release is published and a notice says that it was not deployed. Without a mail server nothing
can be deployed. Without a storage everything works except uploads.

**The owner's GitHub account needs a second factor.** Whoever can write to the API's repository can deploy to production.

## Once: GitHub

Each repository needs a key that opens the other one, and only for reading:

```bash
ssh-keygen -t ed25519 -N '' -C 'CarService CI, reads the web repository' -f web_repo_key
ssh-keygen -t ed25519 -N '' -C 'CarService CI, reads the API repository' -f api_repo_key
```

| Public half: Settings, Deploy keys, without write access | Private half: Settings, Secrets and variables |
|---|---|
| `web_repo_key.pub` in the web repository | `WEB_REPO_KEY` in the API's repository |
| `api_repo_key.pub` in the API's repository | `API_REPO_KEY` in the web repository |

A pull request from Dependabot sees only the secrets under Dependabot. Without the key its checks fail in the first
step. Delete the four files afterwards.

### Protect `main` and the keys

**Before the first merge to `main`, and before any key of a server or a store is on GitHub.** A push to `main` publishes a
release, and a workflow on any branch can read the secrets of the repository. Not tried yet: only the owner can change these
settings.

1. **`main`, in both repositories.** Settings, Rules, Rulesets, New ruleset, New branch ruleset:

   | Field | Value |
   |---|---|
   | Ruleset name, Enforcement status | `main`, **Active** (it is Disabled at first) |
   | Bypass list | Empty |
   | Target branches | Add target, Include default branch |
   | Restrict deletions, Block force pushes | On |
   | Require a pull request before merging | On, with 0 approvals: nobody can approve their own |
   | Require status checks to pass | On. Add each name below. They can be found once they have run |

   | Repository | Checks |
   |---|---|
   | API | `Choose the web commit`, `API`, `Web app`, `Scan`, `Full stack`, `Months in two shops` |
   | Web | `Choose the API commit`, `Web app`, `Scan`, `Full stack`, `Months in two shops`, `Android` |

   **Add all of them, not only the last ones.** If one fails, GitHub skips those that wait for it, and takes a check that was
   skipped for one that passed. Leave out `Scan the images of others`: it fails for what only their makers can repair.
2. **Environments, in the API's repository only.** Settings, Environments, New environment, three times: `staging`,
   `production` and `apps`. If one is there already, a workflow has made it, **without any rule:** open it. In each, under
   Deployment branches and tags, choose "Selected branches and tags", then Add deployment branch or tag rule, Ref type
   Branch, `main`. Take away "Allow administrators to bypass configured protection rules". **No required reviewers:** the
   workflow Backups uses `staging` and `production` every morning and would wait for them.

   | Environment | Secrets | Variables |
   |---|---|---|
   | `staging`, `production` | `SSH_KEY` | `HOST`, `KNOWN_HOSTS`, see [Once: a server](#once-a-server) |
   | `apps` | `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD`, `APPLE_API_KEY`, `APPLE_API_KEY_ID`, `APPLE_API_ISSUER`, see [The phone apps](#the-phone-apps) | |

   Put none of these under Secrets and variables of the repository, where every branch could read them. `WEB_REPO_KEY` and
   `GOOGLE_SERVICES_JSON` stay there: the first only reads what is public and is needed in pull requests, and everybody finds
   the second in the app.
3. **People from outside, in both repositories.** Settings, Actions, General, under "Approval for running fork pull request
   workflows from contributors": "Require approval for all external contributors", and Save. Under Workflow permissions:
   "Read repository contents and packages permissions".
4. **Try it before the first key is there.** GitHub does not say in so many words that the rule about `main` also holds for a job
   with `deployment: false`, and ours have that. On a branch of its own, add this file, and nothing else:

   ```yaml
   # .github/workflows/try.yml
   name: Try the environments
   on: push
   permissions: {}
   jobs:
     try:
       strategy:
         fail-fast: false
         matrix:
           name: [staging, production, apps]
           deployment: [true, false]
       runs-on: ubuntu-24.04
       environment:
         name: ${{ matrix.name }}
         deployment: ${{ matrix.deployment }}
       steps:
         - run: echo "This must never run."
   ```

   **All six jobs have to fail without running a step,** and say that the branch is not allowed. If those with `false` run, put no
   key there: first take `deployment: false` out of `backups.yml` and `apps.yml`. Then the morning check is listed as a
   deployment, which is only untidy. Delete the branch afterwards, without merging it.
5. **Look at the result,** signed in to `gh` as the owner. Each environment has to say `main`, and the rules have to be
   `deletion`, `non_fast_forward`, `pull_request` and `required_status_checks`:

   ```bash
   for name in staging production apps; do
     gh api "repos/<owner>/<repository of the API>/environments/$name/deployment-branch-policies" --jq '.branch_policies[].name'
   done
   gh api repos/<owner>/<repository>/rules/branches/main --jq '.[].type'    # for both
   ```

**Both repositories have to stay public,** or the account needs GitHub Pro. On the free plan GitHub ignores environments and
these rules in a private repository, and the workflows stop without their keys. Logs and the files of a run are public too.

## Once: a server

You need a machine with an **x86-64** processor, 8 GB of memory and 80 GB of disk, with Ubuntu or Debian and
[Docker from its own packages](https://docs.docker.com/engine/install/). The images are built for x86-64 only and do not
run on ARM.

All containers together may take 4.9 GB, and the rest is for the system. The database has 1.5 GB of that: with less, a million
jobs do not fit into its cache, and a slow disk then makes a fifth of all requests fail. With a million jobs a backup has 500 MB,
and there are about 60 of them. **A server with 4 GB is enough to try it or for a handful of shops,** but when every container
takes all it may, the system ends one of them, and `MemoryOfServer` can be true in normal work.

1. Point the domain to the server with an A record. **No AAAA record:** over IPv6 Docker hides the address of the
   client, and everyone would share one limit.
2. Open the ports 22, 80 and 443 in the firewall of the provider. Docker goes around a firewall on the machine itself.
3. Make the user and the folder. Whoever is in the group `docker` controls the whole machine.

   ```bash
   sudo useradd --create-home --shell /bin/bash --groups docker deploy
   sudo install -d -o deploy -g deploy -m 750 /opt/carservice
   ```

4. Make a key for the deploys, on your own computer. **Put the file `deploy_key` into the password manager before anything else.** GitHub
   never shows a secret again, and without the file nobody can deploy by hand when GitHub is away.

   ```bash
   ssh-keygen -t ed25519 -N '' -C 'CarService CI, deploys' -f deploy_key
   ```

   Its text is also `SSH_KEY` in the environment `staging` or `production`, and `HOST` is `deploy@` and the address of the server.
   Once it is in both places, delete `deploy_key` from the computer: whoever has it controls the server.

   The public half, `deploy_key.pub`, goes on the server, with `restrict` in front of it. The key can then run commands and
   nothing else: no terminal, no tunnel. SSH refuses keys in a folder that belongs to somebody else, so these make it as it has to be:

   ```bash
   sudo install -d -o deploy -g deploy -m 700 /home/deploy/.ssh
   sudo install -o deploy -g deploy -m 600 /dev/null /home/deploy/.ssh/authorized_keys    # empties it, so only the first time
   echo 'restrict ssh-ed25519 AAAA... CarService CI, deploys' | sudo tee -a /home/deploy/.ssh/authorized_keys
   ```

5. Let people in only with a key of their own. Add yours to the same file in the same way, but without `restrict`, and to the one of the
   user with `sudo`. Sign in with it once as both.

   **Then open a second session as the user with `sudo` and leave it open until the end of this step.** If something is wrong, it is the
   only way back in without the console of the provider.

   ```bash
   sudo tee /etc/ssh/sshd_config.d/00-carservice.conf >/dev/null <<'CONF'
   PasswordAuthentication no
   KbdInteractiveAuthentication no
   PermitRootLogin prohibit-password
   CONF
   sudo sshd -t && sudo systemctl reload ssh
   ```

   The name begins with `00` because the first file that names a setting wins, and some providers bring one that allows passwords.
   Now sign in once more in a new window. If that does not work, delete the file in the session that is still open and reload again.
   The proof is what the server itself says, and that it asks for no password:

   ```bash
   sudo sshd -T | grep -E '^(passwordauthentication|kbdinteractiveauthentication|permitrootlogin) '   # no, no, without-password
   ssh -o PubkeyAuthentication=no deploy@<server>                                                     # Permission denied (publickey)
   ```

   The console of the provider goes on working with a password, for the day when a key is lost.
6. Put the line that this prints in `KNOWN_HOSTS`, and the file `known_hosts` next to `deploy_key` in the password manager. Compare its fingerprint with the one the server shows on the
   console of the provider, so that nobody can stand in between.

   ```bash
   ssh-keyscan -t ed25519 <server> | tee known_hosts
   ssh-keygen -lf known_hosts                             # here
   ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub       # on the server
   ```

7. As `deploy`, sign in to the registry (not tried yet). The password is a personal access token (classic) with only
   `read:packages`, from an account that can see the repository.

   ```bash
   docker login ghcr.io
   ```

8. Bring the two files with settings to the server, and fill them in there. Each line says in the file what it is, and how to make the
   value. **Only on a new server:** the first two commands replace what is there. From a clone of the API's repository, on your own
   computer:

   ```bash
   scp deploy/.env.example deploy@<server>:/opt/carservice/.env
   scp deploy/api.env.example deploy@<server>:/opt/carservice/api.env
   ssh -t deploy@<server> 'cd /opt/carservice && chmod 600 .env api.env && nano .env api.env'
   ```

   **Then put a copy of both into the password manager.** They are in no backup, and without them a lost server cannot be built again.

9. [Deploy](#deploy). The server has no release yet, so the first one comes from GitHub, or by hand from a clone. For a first try, use the test address of Let's Encrypt that `.env.example` names, so that a mistake does not
   use up the limits of the real one. Browsers do not trust its certificate, and `deploy.sh` says that it skips that
   check. The section about certificates says how to change to the real one.

## Deploy

**A deploy takes the site away for about ten seconds, and for up to a minute or two if the release changes PostgreSQL or its settings.**
In the evening it disturbs nobody.

**Staging** gets every release by itself: after a merge to `main`, and after "Run workflow" of CI on `main`. Press that
after a merge in the web repository, because it does not start a release. The weekly run only tests and scans.

**Production:** first give the release a version. In `CHANGELOG.md` of the API's repository turn `## Unreleased` into a number
and the day, such as `## 1.4.0 - 2027-03-01`, and merge that. The first number rises when people have to do something, such as
an update of the apps that is enforced, the second with something new, the third with repairs. Then open Actions, Production,
Run workflow, and type the tag of the release that this merge has made, twice. The tag and its version are on the summary page
of the CI run. **A release that is still "Unreleased" is refused.** Whoever changes something next puts a new `## Unreleased`
on top.

**By hand,** on the server, if its files are already in `releases/`:

```bash
/opt/carservice/releases/r42-1/deploy.sh r42-1
```

If they are not there, as on a new server, from a clone of the API's repository, on a machine that is signed in to the registry
(`docker login ghcr.io`, as on a server). `deploy_key` and `known_hosts` are in the password manager, see step 4 of
[Once: a server](#once-a-server). Delete both files afterwards:

```bash
revision=$(ci/release-revision.sh ghcr.io/<owner> r42-1) &&
  git switch --detach "$revision" &&
  SSH_TARGET=deploy@<server> SSH_KEY="$(cat deploy_key)" SSH_KNOWN_HOSTS="$(cat known_hosts)" ci/deploy-over-ssh.sh r42-1
```

A deploy downloads the images, saves the database, replaces the API and then nginx, and asks the site for a page and
whether the API reaches its database. While the API starts again, requests get a 502: 8 seconds in the test. PostgreSQL keeps running,
unless the release brings a newer one or other settings for it, such as more memory. Then its container is made anew as well, and
the site is away for 30 to 40 seconds with a million jobs in our test, perhaps twice as long on a small server. The data
is in a volume and stays. The pages are slower for some minutes, until the cache is full again.

If the download fails, the release needs a setting that `api.env` does not have, or Alertmanager does not take the `ALERTS_...`,
nothing has changed. After any other failure it stops, shows which containers run, and prints the commands that show the logs and
that go back. The logs themselves are not in its output, because everybody can read that on GitHub. Running it again is always safe.
It waits for the API and nginx only. If another container does not keep running, the last lines say which. A backup that is missing
does not stop a deploy, because that may be the deploy that repairs it.

### The release that is running

Many steps here end with "deploy the release that is running once more". It is the last line with `deployed` in
`/opt/carservice/releases.log`, where a line has the time in UTC, the tag, what happened and the version:

```text
2027-03-01T18:22:05Z r41-1 deployed 1.3.2
2027-03-08T19:04:41Z r42-1 deployed 1.4.0
```

These find it and deploy it once more. On the server, as `deploy`:

```bash
cd /opt/carservice && tag=$(awk '$3 == "deployed" { last = $2 } END { print last }' releases.log) && echo "$tag"
releases/$tag/deploy.sh "$tag"
```

If the very last line says `failed`, a deploy has stopped half way. Look at that first: run the one that failed again, or go back.

## Go back to an earlier release

**Before you begin:**

- **Once the phone apps are in a store,** do not go back further than the release from which the newest ones were built. They
  may ask for things that an older API does not have, and nobody can take an app back from the phones. The list of runs of the
  workflow Apps names that release.
- **Never run the scripts in `src/main/resources/db/rollback`.** They delete data, see below. Nothing has to be undone in the database.
- **After a release from before migration 17,** jobs that are saved meanwhile do not say what kind of work they were, also after
  going forward again. Customers may then be reminded of an oil change that has just been done. Tell the owners to open these
  jobs then and tick the work under "Ce s-a făcut". An older release than migration 19 sends no messages to customers.

**Production:** run the workflow Production with the older tag. **Staging** has no workflow for this, so there it is done on the server.
The next merge to `main`, and "Run workflow" of CI, bring the newest release to staging again.

On either server:

```bash
cat /opt/carservice/releases.log
/opt/carservice/releases/r41-1/deploy.sh r41-1
```

**This also works after a migration.** Migrations only add, and what is no longer used goes one release later. So the
release before runs on the newer database, and nothing has to be undone there.

The older release does not show what it does not know, and nothing of that is lost: after a second deploy of the newer one
it is there again.

**Do not run the scripts in `src/main/resources/db/rollback` to go back.** They undo a migration on a developer's machine
and delete what it brought. The one of migration 8, for example, deletes all lines of work, templates, states and
warranties of every shop. Only the totals stay. The one of migration 9 forgets which files there are: they stay in the storage, nothing deletes them
any more, and the bucket has to be emptied by hand. The one of migration 16 forgets who has deleted their account, and the
next restore would bring them back. The one of migration 17 deletes which types of work every job was, the intervals of the
templates and what each vehicle needs next. The one of migration 18 deletes the calendar of every shop, days off, opening
hours and settings. The one of migration 19 deletes what customers were told, so after going forward again they would be told
once more, unless every shop is held as `restore.sh` does it. The one of migration 25 switches on again everything that was switched
off in `/admin`. The one of migration 26 deletes who has accepted the terms and when, which is the proof of the contract: save
`terms_acceptances` first. The one of migration 27 loses nothing that anybody typed: only which waiting emails were refused, and when
the mail server last took one. If there is ever no other way, save the database first and ask the
owner.

**Going back further than one release, or after a migration that damaged data,** may need the backup from before the
deploy. Restoring it loses everything that was entered since. Ask the owner first.

## Back up and restore

The container `carservice-backups-1` saves the database every four hours, a little after 01, 05, 09, 13, 17 and 21 UTC. Every
deploy saves it too, just before it changes anything. The names have the time in UTC:

| File | When | Kept |
|---|---|---|
| `<time>-nightly.dump` | The first one after 01:00, and as soon as a new server starts | 30 days |
| `<time>-between.dump` | The others | 3 days |
| `<time>-before-r42-1.dump` | `r42-1` arrives, also when it comes back after another release. The one from the first deploy of a server is empty, and `restore.sh` refuses it | The last five |
| `<time>-again-r42-1.dump` | `r42-1` is deployed again right after itself, for example after a failure | The last five |
| `<time>-restore.dump` | A restore, see [Restore](#restore) | The last five |

**Every file in this folder is deleted after 30 days,** whoever made it, because people who were erased have to be gone
from backups too (ADR 0011). The same container looks every 15 minutes, and its log names what it deleted. To save the
database now, in a folder that only `deploy` can read:

```bash
cd /opt/carservice &&
  docker exec carservice-db-1 pg_dump -U postgres -Fc carservice > "backups/$(date -u +%Y%m%dT%H%M%SZ)-by-hand.dump"
```

**If a backup fails,** the container tries again every 15 minutes. After 6 hours without a new one it becomes `unhealthy`.
Every morning the workflow Backups on GitHub asks each server for this, for the last copy elsewhere and for [alerts](#alerts),
and fails if one is missing or the server does not answer. **GitHub then sends an email** to the
person who last changed the schedule in `.github/workflows/backups.yml`. That person has to have emails switched on in GitHub
under Settings, Notifications, Actions. Not tried yet. To look by yourself:

```bash
docker ps --all --filter name=carservice-backups-1 --filter name=carservice-copies-1
docker logs --tail 20 carservice-backups-1; docker logs --tail 20 carservice-copies-1
```

Usually the disk is full, or PostgreSQL has another password than `BACKUP_PASSWORD` in `.env`, see
[Replace a secret](#replace-a-secret). After the repair, `docker restart carservice-backups-1` makes the backup at once.
It is also stopped while a restore runs, and stays stopped until one has finished. If only the copies are missing, the log says
what the storage has answered: `403` is the key or the policy of the bucket, `404` the name of the bucket, `no answer` the
address or the network. After the repair, `docker restart carservice-copies-1` sends the file that waits.

### Restore

**Before you begin:**

- **All shops go back to the time of the backup,** not only the one that asks. What anybody entered since is lost. Tell them first.
- **The site is away meanwhile:** two minutes with a million jobs in our test. Tell the shops a quarter of an hour. Afterwards everybody has to
  sign in again.
- **Repair a team before the restore, not after it.** It also keeps what a thief has done to a team, see [An owner has lost the
  account](#an-owner-has-lost-the-account).
- **If a release did the damage, first go back to the one before it** by running that one's `deploy.sh`. The restore
  starts whatever release is there, and the bad one would damage the restored data again.
- **Never restore data of production on staging** without `APP_MESSAGES_SENDCRON=-` in its `api.env`, deployed before the restore,
  and with `APP_SMS_PROVIDER` empty. Otherwise real customers get messages from staging. Leave both like that as long as the data is there.
- **It can be undone for 30 days:** the script first saves what is there as `<time>-restore.dump`. Run it again with that file, and everything is
  as before, but what was entered after the restore is lost. Only the last five of these files stay.

**Choose the file by its time. All times here are in UTC:** in Romania it is two hours later in winter and three in summer. So 14:00 in a
shop is 12:00 here in January, and 11:00 in July.

```bash
cd /opt/carservice && cat releases.log && ls backups/
```

- **A deploy did the damage:** find its line in the first list, and take the newest file from before it in the second. That is the one this
  deploy has made itself, with `before` in its name.
- **Somebody deleted or spoiled something:** the first list does not help. Ask when it was there for the last time, and take the newest
  `between` or `nightly` file from before the moment when it went. The log of the shop, "Jurnal", often has that moment.

**If that lies more than three days back,** there is only one file for each night.

Then run the script of [the release that is running](#the-release-that-is-running):

```bash
/opt/carservice/releases/r41-1/restore.sh /opt/carservice/backups/<file>.dump
```

It reads the whole file first, and refuses half a one. Then it stops the API, saves what is there now, replaces the
database, ends all sessions and starts the API again. **If it fails, run it again,** also with another file: until it says
that the backup is in place, nobody knows what is in the database.

**People, accounts and shops that were erased come back with an older backup, but not for long.** The script carries the list of who
was erased, the table `erasures`, over from the database it replaces. The API erases them again in the next night. To do
that, it needs a release that knows the table, and accounts in it. If the script stops because `erasures` does not exist
or `ck_erasures_kind` is violated, deploy a newer release and run it again. In the morning after that night, look whether
[a shop has no owner any more](#a-shop-has-no-owner-after-a-restore).

**Shops keep the state they had last.** One that was closed or suspended after the backup is so again, with the same day on
which everything is deleted, and one that was opened again stays open. The same goes for
messages that we have stopped or allowed again, and for features that were switched off in `/admin`. The script says how many it has changed. If it says
that the backup is from before shops could be closed, look at them yourself in `/admin`.

**Photos and documents stay as they are.** Files that the backup does not know, because they were sent after it, are deleted
30 days after the restore. The script takes their keys from the database it replaces and says how many there are. If the
restore is undone before that, every file is still there.

**No customer gets a message twice.** What waited in the backup is dropped, and what is due at that moment is noted and not
sent, because it may have left after the backup. So some customers are not told once. They are on the page "De sunat" of
their shop: tell the owners to look there. This is also done when a restore is undone. Never restore with `pg_restore` by
hand and start the API on it: it would write to all of them again.

**What was stopped after the backup stays stopped.** The script carries this over from the database it replaces, and says for
how many: the kinds of messages that a shop has switched off, customers who said no, have another address now or were archived,
addresses that a provider has refused, and share links and invitations that have ended. What was switched on or agreed to after
the backup is not carried over, so shops have to do that again. Tell the owners to look at their settings.

**Whoever lost access or rights after the backup does not get them back.** That holds for colleagues who were removed,
deactivated or given a role with fewer rights. Everybody signs in with the password and the email of now. More rights that
somebody got after the backup are gone, and whoever joined after it has to be invited again: tell the owners. Only if a shop
would be left without any owner, the last one it had is an owner again, also if they joined after the backup. What they had ahead of them in the calendar is for
nobody then, and their days off are gone.

**If the database is lost together with its server,** see [below](#the-server-and-its-database-are-both-lost).

[The accounts of the platform](#accounts-for-the-platform) that were removed stay so, and the
others keep the password of now. Those that were made after the backup have to be made again. If there is none left, the
script says so.

To see that it worked, sign in, and compare these numbers with what the shops expect:

```bash
docker exec carservice-db-1 psql -U postgres carservice -c "SELECT (SELECT count(*) FROM shops) AS shops,
  (SELECT count(*) FROM vehicles) AS vehicles, (SELECT max(updated_at) FROM vehicles) AS last_change"
```

If the database is gone altogether, or on a new server, deploy first, which makes an empty one, and then restore the
same way.

**The extensions.** Migration 18 needs `btree_gist`, for the calendar. It comes with the image of PostgreSQL, and the role
`carservice` may create it although it is no superuser. On a database of another provider look before the deploy whether
this has a line, because without it the API does not start: `SELECT * FROM pg_available_extensions WHERE name = 'btree_gist'`.
After a restore this extension and `unaccent` belong to `postgres` and no longer to `carservice`. The API does not notice.
Migrations never alter or drop an extension; if that is ever needed, do it by hand as `postgres`.

### Copies elsewhere

The files above are on the same disk as the database. They help after a mistake, a bad release or a damaged table. They do
**not** help if the disk breaks, the server is deleted, the account at the provider is lost, or someone breaks in. So each
backup is also encrypted and sent to a bucket elsewhere (ADR 0028). **Without the six settings there are no copies,** and every
deploy says so. At most four hours of work are lost then, and those since the last copy.

**Not tried yet with a real provider,** only with a storage of our own that speaks the same language.

1. **The pair of keys, on your own computer** and not on a server. `age` is on [github.com/FiloSottile/age](https://github.com/FiloSottile/age)
   and in the packages of most systems:

   ```bash
   age-keygen -o carservice-copies.key
   ```

   The line `age1...` that it prints is `BACKUP_PUBLIC_KEY`. Put the whole file in the password manager **and print it on paper,**
   then delete it. Without it all copies are worth nothing, and nobody can make it again.
2. **A bucket only for copies,** in the EU, private, with versioning off, and at another company than the server. Not the one
   for photos. It needs a contract for personal data too.
3. **A rule that deletes** (lifecycle): everything under `nightly/` after **28 days,** everything under `between/` after **3.**
   The server cannot delete anything there, so without this rule erased people stay in it for good. A storage counts from
   the midnight after the upload, and a copy that was refused at first can arrive a day late. So 28 days are never more than 30.
4. **A key for the server that may only write.** In the words of S3, with the name of the bucket and of the user:

   ```json
   {"Version": "2012-10-17", "Statement": [{"Effect": "Allow", "Principal": {"AWS": ["<user>"]},
     "Action": ["s3:PutObject"], "Resource": ["arn:aws:s3:::<bucket>/*"]}]}
   ```

   Some providers have a tick for "write only" instead. **If one has neither, take another provider:** whoever breaks into the
   server could delete all copies.
5. Fill in all six in `.env` and deploy. `COPIES_ENDPOINT` is `https://` and the name of the storage, without the bucket. Within
   some minutes the log of `carservice-copies-1` says that a backup is elsewhere too. Then look into the bucket.
6. Run the drill below. Only after that there are copies.

**Another pair of keys:** change `BACKUP_PUBLIC_KEY` and deploy. The newest backup is sent once more, for the new key. Keep the
old private key for 30 days, because the older copies need it.

### The drill

**Once a quarter, and before the first shop.** It is the only proof that the key in the drawer is the right one. It needs a
computer with Docker, a clone of the API's repository at the commit of [the release that is running](#the-release-that-is-running), the newest copy, downloaded from the bucket at
the provider, and the private key:

```bash
ci/drill.sh 20270105T010012Z-9f2c0a7d5e3b1f84.dump.age carservice-copies.key
```

It starts an empty stack that nothing can leave, decrypts the copy, restores it as on a server, compares the numbers of shops,
vehicles and jobs and the last change with those in the file, looks that nobody is there who was erased, and removes everything. **After a restore on the server** people who were erased are
back until 00:30 UTC of the next night, and the drill stops for a copy from that time. Take the copy of the night after it.
At the end it prints a line for `docs/restore-drills.md`. Commit it. Then look into the bucket: nothing under `nightly/` may be
older than 30 days, and nothing under `between/` older than 4. Delete the copy and the key from the computer.

### If the old database cannot be read

`restore.sh` first saves what is there, because it has to know who was erased and who said no since the backup. If the disk or
a table is damaged, it stops and says so. The API stays stopped. Look at the disk first (`df -h /`), and run the script again.
If that does not help, put the damaged database aside. **Do not delete it:** perhaps a part can still be read.

```bash
docker exec carservice-db-1 psql -U postgres -c 'ALTER DATABASE carservice RENAME TO carservice_damaged'
```

Everything that the script would have carried over is now as it was at the time of the backup. So before you restore, put the
two lines of step 1 in [The server and its database are both lost](#the-server-and-its-database-are-both-lost) in `api.env`,
run `restore.sh`, deploy the same release again, and go through step 3 there.

What you can still read helps with that, such as the table of who was erased:

```bash
docker exec carservice-db-1 psql -U postgres carservice_damaged -c 'SELECT * FROM erasures'
```

**Delete the damaged one within 30 days,** because people who were erased may still be in it:
`docker exec carservice-db-1 psql -U postgres -c 'DROP DATABASE carservice_damaged'`.

### A shop has no owner after a restore

`restore.sh` gives a shop back the last owner it had. So this happens only if the old database was lost or could not be read,
or if the address of that owner belongs to another account in the backup. The script then says how many shops have no owner.
And an owner who has deleted their account is erased again in the night, which only the log of the API says, so look on the
morning after as well:

```bash
docker logs carservice-api-1 2>&1 | grep 'has no owner any more after a restore'
```

The team can go on working, but nobody can invite, change roles or close the shop. **`/admin` cannot repair this.** It shows
the shop and how much it uses, can suspend it and open it again, and has no way to see its people or to give a role.
That is only possible in the database, and only for somebody whom an owner from before the restore stands behind.

The line of the log has the `<shop_id>`. This lists all such shops:

```bash
docker exec carservice-db-1 psql -U postgres carservice -c "SELECT DISTINCT shop_id FROM users AS u WHERE NOT EXISTS (
  SELECT FROM users AS o WHERE o.shop_id = u.shop_id AND o.role = 'OWNER' AND o.active AND o.deleted_at IS NULL)"
```

1. Who were the owners? If the restore could save the database that it replaced, this shows them. The columns are id, shop,
   email, role, active and the time of removal. Owners of then have `OWNER`, `t` and `\N`:

   ```bash
   docker exec -i carservice-db-1 pg_restore --data-only --table users --file - \
     < /opt/carservice/backups/<time>-restore.dump | grep -F '<shop_id>' | cut -f 1-3,6,7,11
   ```

2. Who is in the team now?

   ```bash
   docker exec -it carservice-db-1 psql -U postgres carservice
   ```

   ```sql
   SELECT id, email, role, active FROM users WHERE shop_id = '<shop_id>' AND deleted_at IS NULL;
   ```

3. If an owner of then is in this list with the same id, give the role back. It has to say `UPDATE 1`. Then tell them to
   sign in again:

   ```sql
   UPDATE users SET role = 'OWNER', active = true, version = version + 1, updated_at = now()
    WHERE id = '<user_id>' AND shop_id = '<shop_id>' AND deleted_at IS NULL;
   ```

   If none of them is, because they joined after the backup, write to their addresses from step 1 and ask who of the team
   of now shall get the role. That one can invite the others again on the page "Echipă". If the team of now is empty too,
   there is no way that we have tried: ask the owner of the platform.

Write down whom you gave the role and what proved it. The log of the shop does not have it.

### Somebody was on the server

If somebody could run commands there, or had `deploy_key`, the server cannot be trusted any more, and nothing on it can be repaired.
What they could do: read the whole database, **the backups of 30 nights next to it,** which also have people who were erased since,
and all keys in `.env` and `api.env`. They could not read, change or delete the copies elsewhere. **But they could add one,** under any time in
its name, that decrypts like ours and has accounts of their own in it.

1. Switch the server off at the provider, or cut it from the network there. Do not delete it: it shows what has happened.
2. When did it begin? Look at the log of the provider, at `releases.log`, and at who signed in (`last`, `journalctl -u ssh`). If nobody can
   say, take the earliest day that is possible.
3. In the console of the bucket take the newest copy **whose day of upload is before that.** Go by the day that the storage shows, and
   never by the day in the name, which is only what the sender has written.
4. Set up a new server as in [The server and its database are both lost](#the-server-and-its-database-are-both-lost), **but with new
   secrets everywhere:** each password and key in `.env` and `api.env`, [the signing key](#replace-a-secret) without keeping the old one, the keys at the
   providers of email, SMS, files, copies, notifications and Sentry, `SSH_KEY`, and the token for the registry. Revoke the old ones at each provider.
5. Make a new pair of keys for the copies. Look into the bucket for files that were uploaded after the day of step 2, and delete them.
6. Everybody needs a new password: the thief has the hashes. Nothing here does that for all at once. Ask the owners to have their team use
   "Ai uitat parola?", and [give the accounts of the platform](#accounts-for-the-platform) new passwords yourself.
7. **This is a breach of personal data.** The shops have to hear of it without delay, as the processing agreement says, and they have
   72 hours to tell the authority. Ask the lawyer on the same day.

### The server and its database are both lost

What is left is the newest [copy elsewhere](#copies-elsewhere), its private key, the two files with settings in the password
manager, and the bucket with the photos.

1. Set up a new server, see [Once: a server](#once-a-server), with the old `.env` and `api.env`. **Before the first deploy
   add these lines to `api.env`.** They hold the job that erases every night at 00:30 UTC, and all messages to customers,
   until step 3 is done:

   ```text
   APP_ERASURE_CRON=-
   APP_MESSAGES_SENDCRON=-
   ```

   Then deploy the release that ran last. If nobody knows its tag, take the newest one from the page of CI on GitHub.
2. Download the newest copy from the bucket, `between/` or `nightly/`, and decrypt it on your own computer, so that the private
   key never comes to a server. Then copy it there and restore it as above:

   ```bash
   age --decrypt --identity carservice-copies.key <time>-<letters>.dump.age >"$(date -u +%Y%m%dT%H%M%SZ)-copy.dump"
   scp *-copy.dump deploy@<server>:/opt/carservice/backups/
   ```

   The name has the time of now, because a file that says it is older than 30 days is deleted within minutes. Delete the one on
   your computer.
3. **People who were erased after this backup are back, and nothing here knows who they were.** Ask each owner whom they
   have erased since then, and have them do it again. Whoever has deleted their own account since then has it again, with
   the old password, and has to delete it once more: ask the owners who that was. **Colleagues who were removed since then are
   back too, with their old password,** and share links that were deleted work again. Ask the owners to look at the team first.

   **Customers who have stopped the messages since then would get them again.** Nothing here knows who they were. Ask each
   owner who has said no since then, and have them take the consents back on the pages of these customers. The same goes for
   kinds of messages that they had switched off, and for customers with a new phone or email.

   A shop that was closed or suspended since then is open again, and one whose messages we have stopped writes again: ask, and
   look at your emails.

   **A shop that was opened again since then is closed, and the job erases it for good as soon as its 30 days are over.** This
   lists every closed shop, the most urgent first:

   ```bash
   docker exec -it carservice-db-1 psql -U postgres carservice
   ```

   ```sql
   SELECT s.id, s.name, s.closed_at, s.closed_at <= now() - interval '30 days' AS erased_in_the_next_night,
          (SELECT string_agg(u.email, ', ') FROM users u
            WHERE u.shop_id = s.id AND u.role = 'OWNER' AND u.deleted_at IS NULL) AS owners
     FROM shops s WHERE s.closed_at IS NOT NULL ORDER BY s.closed_at;
   ```

   Whoever wanted a shop back has written to `APP_MAIL_SUPPORT`, so look there first, then ask the owners. Open in
   `/admin` those that were open. **Only then take both lines out of `api.env` and deploy the same release again.** Do not
   wait for longer than a week: until then nobody is erased whose time has come. If the lines were forgotten in step 1, add
   them now and deploy again: the first one has to be there before 00:30 UTC.
4. Files that were sent after the backup are in the bucket, but no page shows them and nothing will ever delete them. The
   key of the API cannot list the bucket. So make another one at the provider that can only list it. On your own computer,
   write it in a file `bucket.env`:

   ```text
   AWS_ACCESS_KEY_ID=...
   AWS_SECRET_ACCESS_KEY=...
   AWS_REGION=...
   ```

   Then make the list. Afterwards delete the file, and the key at the provider:

   ```bash
   docker run --rm --env-file bucket.env amazon/aws-cli:2.33.0 s3api list-objects-v2 --endpoint-url https://<storage> \
     --bucket <bucket> --query 'Contents[].[Key]' --output text >bucket.txt
   ```

5. Copy the list to the server and hand it to the script of [the release that is running](#the-release-that-is-running):

   ```bash
   scp bucket.txt deploy@<server>:/opt/carservice/
   ssh deploy@<server> /opt/carservice/releases/r41-1/discard-unknown-files.sh /opt/carservice/bucket.txt
   ```

   It says how many of the files the database does not know. **There should be few of them,** those from the days between
   the backup and the loss. They are deleted 30 days later. If it is most of them, the wrong backup was restored: restore
   the right one within these 30 days, and its files stay. Then run the script again, with the same list.

## Replace a secret

**Change it in the password manager too, on the same day.** After the loss of a server its files come from there, and with an old one the old
secret would be back, also one that has leaked.

1. Make the new value, and write it into the password manager next to the old one:

   ```bash
   openssl rand -hex 24       # a password of ours, in .env
   openssl rand -base64 32    # the signing key, in api.env
   ```

   Those of a provider come from the provider.
2. Do what the table says, **before you change the file.** A password of PostgreSQL is changed there first.
3. Change the file on the server, as `deploy`: `nano /opt/carservice/.env` or `nano /opt/carservice/api.env`.
4. Deploy [the release that is running](#the-release-that-is-running) once more. Only what uses the value starts again.
5. Look whether it works, and remove the old value at the provider and in the password manager.

| Secret | Before the file is changed |
|---|---|
| Signing key | Move `APP_JWT_KEYS_0_ID` and `_SECRET` in `api.env` to `APP_JWT_KEYS_1_`, and put a new pair in their place, **with a name that was never used before,** such as the date `2026-12-29`. Nobody is signed out. After 15 minutes remove the old pair and deploy again. **If the key has leaked,** remove it at once: the web app asks for a new token by itself |
| `DB_PASSWORD` | Tell PostgreSQL: `docker exec -it carservice-db-1 psql -U postgres -c '\password carservice'`. **Then change the file and deploy within a minute or two,** because the API cannot open new connections until then. PostgreSQL starts again too |
| `POSTGRES_PASSWORD` | The same with `\password postgres` |
| `BACKUP_PASSWORD` | The same with `\password backup`. PostgreSQL starts again too |
| `GRAFANA_PASSWORD` | Nothing |
| `ALERTS_SMTP_PASSWORD`, `ALERTS_HEARTBEAT_URL` | Make a new one at the provider. Remove the old one after the deploy, and try it as in [Alerts](#alerts) |
| `COPIES_ACCESS_KEY`, `COPIES_SECRET_KEY` | Make a second key at the provider. Remove the old one after the deploy |
| `BACKUP_PUBLIC_KEY` | Nothing, see [Copies elsewhere](#copies-elsewhere). **If the private key has leaked,** whoever has it can read every copy that they can get: delete the copies for the old one in the bucket after the first new one has arrived |
| `SPRING_MAIL_PASSWORD` | Make a second password at the provider. Remove the old one after the deploy. An email that could not be sent is tried again for a day |
| `APP_STORAGE_ACCESS_KEY`, `APP_STORAGE_SECRET_KEY` | Make a second key at the provider. Remove the old one after the deploy, but not in the first five minutes: addresses of files that were given out before stop working with it |
| `APP_SMS_TOKEN` | Make a second token at SMSAPI. Remove the old one there after the deploy. **If it has leaked,** remove it first, because whoever has it sends at our cost: until the deploy no SMS leaves, and each is tried again for a day |
| `APP_PUSH_APNS_KEY`, `APP_PUSH_FCM_CREDENTIALS` | Make a second key as in [Notifications](#notifications), for Apple with its new `APP_PUSH_APNS_KEY_ID`. Remove the old one at Apple or Google after the deploy. **If it has leaked,** remove it first: until the deploy phones get no notifications, and nothing else is missing |
| `ANDROID_KEYSTORE`, `APPLE_API_KEY` | No deploy, see [If a key of the apps is lost or leaked](#if-a-key-of-the-apps-is-lost-or-leaked) |
| The password of a platform admin | No deploy, see [Accounts for the platform](#accounts-for-the-platform) |
| Deploy keys, SSH keys | No file and no deploy. Make the new one as above, add its public half, replace the secret, for a server `SSH_KEY` in its environment and `deploy_key` in the password manager, then remove the old public half |

## Certificates

nginx gets the certificate for `SITE_DOMAIN` from Let's Encrypt when it starts and renews it by itself. It needs port 80
from outside. To see which one is in use:

```bash
openssl s_client -connect <domain>:443 -servername <domain> </dev/null 2>/dev/null | openssl x509 -noout -issuer -dates
```

If there is none, look at what nginx says about it:

```bash
docker logs carservice-web-1 2>&1 | grep -i acme
```

After trying the test address of Let's Encrypt, remove its certificate along with the setting:

```bash
docker rm --force carservice-web-1
docker volume rm carservice_certificates
/opt/carservice/releases/<tag>/deploy.sh <tag>
```

## Email

Registering, inviting a colleague, a forgotten password and a new address all need an email with a link. A release does
not start without the settings of a mail server. **Not tried yet with a real provider.**

1. Make an account with a provider in the EU that sends single emails, not newsletters, and sign its contract for
   processing personal data. Switch off its tracking of opened emails and clicked links: it would replace our links with
   its own, and the provider would see each token.
2. Add the DNS records that it names for your domain. Without them the emails end up as spam:

   | Record | What it says |
   |---|---|
   | SPF, a TXT record of the domain | Who may send for it |
   | DKIM, usually a CNAME or TXT record under `_domainkey` | The key that signs the emails |
   | DMARC, a TXT record of `_dmarc` | What to do with others. Begin with `v=DMARC1; p=none; rua=mailto:<you>` |

3. Put its address, user name and password in `api.env`, and a sender at that domain in `APP_MAIL_FROM`. The port is 587.
   The API insists on STARTTLS and a password, so port 465 and a server without TLS do not work.
4. Deploy, register a shop with an address of your own, and look at the headers of the email: `spf`, `dkim` and `dmarc`
   have to say `pass`.

If emails do not arrive, look at the log of the API and at what waits. This shows no address:

```bash
docker exec carservice-db-1 psql -U postgres carservice \
  -c "SELECT id, kind, attempts, created_at, due_at, sent_at FROM outgoing_emails ORDER BY created_at DESC LIMIT 20"
```

| What you see | What it means |
|---|---|
| `sent_at` is empty | The mail server refuses or does not answer. The API tries again at `due_at`, for a day, so nothing is lost while you repair it |
| `sent_at` has a time, `attempts` is not 0 | The mail server has taken it: look in the account of the provider. Or there was nothing to send, such as a new password for an address without an account. Or the mailbox does not exist, and nobody tries again: then the log has `could not be sent: SendFailedException 550` with the id |
| `sent_at` has a time, `attempts` is 0 | Dropped, because the address got three of this kind within an hour. The links in those still work |
| No row | It was more than a day ago. The log of the API says `Gave up` if it was never sent |

Once the mail server works again, this sends at once what waits:

```bash
docker exec carservice-db-1 psql -U postgres carservice \
  -c "UPDATE outgoing_emails SET due_at = now() WHERE sent_at IS NULL"
```

## Messages to customers

Shops tell their customers about appointments, papers that expire and work that is due, by email or SMS (ADRs 0023 to 0025).
A shop has to switch each kind on, and a customer has to agree. The words are ours and no shop can change them. **Not tried
yet with a real provider, and a lawyer has to read the words before the first one goes to a real person.**

**Email.** At the provider of [Email](#email) add an address of its own, such as `mesaje@<domain>`, with the same records in
the DNS, and put it in `APP_MESSAGES_FROM`. Then a complaint about a message does not hurt the emails with passwords.

**SMS.** Without `APP_SMS_PROVIDER` none is sent, and everything else works. **Nothing has been sent to a real provider yet.**

1. Open an account at SMSAPI, sign its contract for personal data, and ask where its servers are. **Pay in advance, and leave
   automatic payments off:** the balance is the last limit.
2. Have the name of the sender and the domain of the site registered there. That takes about four weeks. Until then the
   operators replace the name and may drop messages with a link.
3. Make a token that may only send. In `api.env`:

   | Variable | What it is |
   |---|---|
   | `APP_SMS_PROVIDER` | `smsapi` |
   | `APP_SMS_TOKEN` | The token. No other container gets it, and no log has it |
   | `APP_SMS_SENDER` | The registered name |
   | `APP_MESSAGES_SMSPERSHOP` | If not 100: how many parts a shop may send in a month |
   | `APP_MESSAGES_SMSPERNEWSHOP` | If not 10: the same for its first 14 days together. Registering is free, so a few new shops could use up the SMS of all others |
   | `APP_MESSAGES_SMSPERDAY` | If not 1000: how many all shops together may send in 24 hours |

   Deploy [the release that is running](#the-release-that-is-running) once more. Without token or name the API does not start, and it names the variable. `mail`, which
   the stack of a developer uses, does not work on a server.
4. **Before there is money in the account, try what happens without it.** Send yourself a message, which SMSAPI has to refuse
   with error 103. Pay, and wait for the next try. If the log then says error 53 and no SMS arrives, tell the developers before
   any shop uses it: such messages would be noted as sent.
5. Send one to a phone of each network, and open the link in it.

**What it costs at most.** SMSAPI takes about 0.044 EUR for a part, without VAT (end of 2026), and a message has one or two.

| Limit | Parts | EUR, without VAT |
|---|---|---|
| A shop, in a month | 100 | 4.40 |
| All shops, in 24 hours | 1,000 | 44 |
| So all shops, in a month of 31 days | 31,000 | 1,364 |

Beyond a limit customers get an email if they agreed to that. The others are on the list of whom to call. If it is the limit of
all shops, reminders of papers and work wait until there is room. To change a limit, change the variable and deploy again. 0
sends none.

**To see what happened** in the last seven days. This shows no name, number or address:

```bash
docker exec carservice-db-1 psql -U postgres carservice \
  -c "SELECT channel, status, reason, count(*), max(created_at) AS last FROM customer_messages
      WHERE created_at > now() - interval '7 days' GROUP BY 1, 2, 3 ORDER BY 1, 2, 3"
```

| `status` | What it means |
|---|---|
| `WAITING` | It leaves at the next chance: from 9 to 20 on the clock of the shop, reminders from 10, on Sundays only about appointments. If the provider refuses for now, it is tried again for a day |
| `SENT` | The provider has taken it. Whether it arrived only the account of the provider knows |
| `UNKNOWN` | **It was handed over and there was no clear answer.** It may have arrived or not, and nobody can know from here. It is marked so before it is sent, so for some seconds this is normal, and it also stays if the API was stopped in that moment. It is **never sent again, and nobody should make it wait again by hand:** the customer could get it twice. The shop sees "Nu știm dacă a ajuns" and calls |
| `FAILED` | The address was refused, or the provider did for a whole day |
| `SKIPPED` | It was not sent, and `reason` says why. `RESTORED`: the database was restored. `NOT_ALLOWED`: the shop is suspended, or we have stopped its messages. None: one of us dropped it, as below |

### Stop all messages at once

Sign in at `/admin`, switch off "Messages to customers" and say why. It counts within 10 seconds, and the emails about accounts go
on. Nothing that waits is lost: it leaves when you switch it on again, if it is still true by then. To stop only SMS, switch off
"SMS": customers who agreed to email get that. See [Switch a feature off](#switch-a-feature-off).

**Until then the shops have to call in two places,** and the pages say so: whose inspection, insurance or work is due is under
"De sunat", and **whoever has an appointment is only in the calendar.** If the pause lasts longer than a day, write that to the
owners. What changes in appointments meanwhile is not announced afterwards: a customer whose appointment was cancelled hears
nothing, and one whose appointment was moved only gets the reminder of the day before. Only the page of that appointment says
that somebody has to call.

If what waits must not leave at all, drop it **before** you switch messages on again:

```bash
docker exec carservice-db-1 psql -U postgres carservice \
  -c "UPDATE customer_messages SET status = 'SKIPPED', reason = NULL WHERE status = 'WAITING'"
```

Without a reason the shops read "Nu a plecat. Sună clientul.", which is what they should do. **Never write a reason here:** each
says something that is not true, such as `STOPPED`, that the customer wants no more messages.

**If nobody can sign in at `/admin`,** add `APP_MESSAGES_SENDCRON=-` to `/opt/carservice/api.env` and deploy [the release that is running](#the-release-that-is-running) once more. It takes about a minute. Then the alert `MessagesWait` is true, which is right: somebody should remember it.

### SMS do not arrive

This shows what SMSAPI has answered since the last deploy. There is never a number or a text in it:

```bash
docker logs carservice-api-1 2>&1 | grep -oE 'SMSAPI (did not take|said neither)[^"]*|No answer from SMSAPI: [A-Za-z]*' | sort | uniq -c
```

| What it says | What it means | What to do |
|---|---|---|
| `did not take an SMS: error 103` | **No money left** | Pay. Each message is tried again for a day, after 5 minutes and then longer, so nothing is lost until then. Whoever also agreed to email gets one meanwhile |
| `error 101` or `105` | The token is wrong or revoked, or the account allows other addresses than that of this server | Correct it there, or replace the token, see [Replace a secret](#replace-a-secret). Tried again for a day too |
| `error 14` or `94` | The name of the sender, or the link, is not registered yet | Ask SMSAPI. Until then empty `APP_SMS_PROVIDER` |
| `error 13`, `57` or `59` | This number is wrong, blocked, or has refused messages at SMSAPI | Nothing. Nobody in this shop writes to it again, and the shop sees that it has to call |
| Another error | It was refused, and is tried again | The number is explained in section 18 of https://www.smsapi.com/docs |
| `No answer from SMSAPI: ConnectException` or `HttpConnectTimeoutException` | Nothing has left, and it is tried again | Can the server reach `api.smsapi.com`? See below |
| `No answer from SMSAPI:` with another name, `said neither yes nor no`, `error 201` or `999` | **SMSAPI hangs, or answers something that we do not understand.** The message may have left, so it is `UNKNOWN` and never sent again. SMS then wait for 5 minutes, and one tries again. Emails go on | See whether they report a disturbance. If it lasts for more than half an hour, empty `APP_SMS_PROVIDER`: every try is one more customer of whom nobody knows whether they were told |

**When SMSAPI hangs, only the alert `MessagesWithoutAnswer` is raised, and not `MessagesWait`.** The messages behind the one that
got no answer have a later time, so to the second alert nothing is late. It is raised when SMSAPI refuses: no money, a wrong
token, or no connection.

**If the network limits what the server may reach,** let it reach `api.smsapi.com` on port 443. Nothing in our stack limits
that. The API uses this name only, and no second address. It also needs the mail server on port 587, `api.pwnedpasswords.com`,
and if they are set the storage, `api.push.apple.com`, `fcm.googleapis.com`, `oauth2.googleapis.com` and Sentry, all on port 443.
To see whether it can, which is right if it prints any answer with HTTP in it:

```bash
docker exec carservice-api-1 wget -S -O /dev/null https://api.smsapi.com/ 2>&1 | head -n 3
```

### A shop sends nonsense

It cannot write a text. But the name of the shop, the names of its types of work, the days in its papers and who has agreed
come from it, and all shops share one sender: complaints about one of them hurt all. This shows who sends the most:

```bash
docker exec -it carservice-db-1 psql -U postgres carservice
```

```sql
SELECT s.id AS shop_id, s.name, m.kind, m.channel, count(*), count(*) FILTER (WHERE m.status = 'FAILED') AS refused
  FROM customer_messages m JOIN shops s ON s.id = m.shop_id
 WHERE m.created_at > now() - interval '7 days' AND m.channel <> 'PHONE' GROUP BY 1, 2, 3, 4 ORDER BY 5 DESC LIMIT 20;
```

`/admin` shows for each shop, of the last 30 days, how many messages and SMS were sent, how many addresses were refused, and how
many customers have stopped the messages.

1. In `/admin` search for the shop and stop its messages (`blockShopMessages` in the contract), with a reason. Everything else
   goes on working for it. What waits is not sent, and the shop reads that it has to call these customers. The owners see in
   their settings that we have stopped the messages, and the reason in their log. **They cannot undo it.** A restore keeps it.
2. Write to them what is wrong, such as a type of work with an odd name, a wrong year in many papers, or consents that were
   ticked for everybody. Without a yes of the customer the shop breaks the law, and so may we.
3. Once it is repaired, allow the messages again in `/admin` (`allowShopMessages`). What is due then and was not written down
   before is sent at once, so look first whether it is really repaired.
4. Did a complaint reach the provider? Answer it there, and say what you have done.

## The phone apps

The workflow **Apps** builds both apps from the commit of the web app in a release, for one server. **An app cannot be moved
to another server later,** and its version has to rise with every upload to a store. Without the keys below it builds
unsigned apps, which prove that they build and cannot go into a store. **Nothing of this has run on GitHub or in a store yet.**

**What it costs.** GitHub's free plan has 12 USD a month for private repositories. A minute of macOS costs 0.062 USD, and
building and signing the iPhone app takes about fifteen: close to one dollar for each run. Android is a few cents.

### Once: accounts and keys

**The name `ro.carservice.app` cannot change after the first upload.** Decide about it before.

| What | Where to get it | Where it goes in the API's repository |
|---|---|---|
| Addresses of the server | `https://` and `SITE_DOMAIN`, and `WEB_FILES_ORIGIN`, from its `.env` | Variables `STAGING_ORIGIN`, `STAGING_FILES_ORIGIN`, `PRODUCTION_ORIGIN`, `PRODUCTION_FILES_ORIGIN` |
| Key for uploads to Google Play | Made below | Environment `apps`, secrets `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD` |
| Team ID of Apple | [developer.apple.com](https://developer.apple.com/account), Membership details | Variable `APPLE_TEAM` of the repository, not of the environment |
| Key for App Store Connect, with the role Admin | App Store Connect, Users and Access, Integrations, Team Keys. The file can be downloaded once | Environment `apps`, secrets `APPLE_API_KEY` (the whole text of the file), `APPLE_API_KEY_ID`, `APPLE_API_ISSUER` |
| If Android should get notifications, `google-services.json` | Firebase, project settings, with an app for `ro.carservice.app` and one for `ro.carservice.app.staging` | Secret `GOOGLE_SERVICES_JSON` (the whole text) |
| If wanted, a Sentry project for the apps | **First `APP_LEGAL_ERRORREPORTS` in `api.env` has to name the company, and that has to be deployed,** also if the server itself uses no Sentry. Nothing on the server can know what an app sends | Variable `APP_SENTRY_DSN` |
| The number of the app in the App Store, once it has one | App Store Connect, App Information, Apple ID | Variable `APP_STORE_ID`. Only the app for production gets it |

The key for Google is made once, on your own computer, with Java:

```bash
keytool -genkeypair -keystore upload.p12 -storetype PKCS12 -alias upload -keyalg RSA -keysize 4096 \
  -validity 10000 -dname CN=CarService
base64 <upload.p12 | tr -d '\n' >upload.txt
```

It asks for a password, which is `ANDROID_KEYSTORE_PASSWORD`. The text in `upload.txt` is `ANDROID_KEYSTORE`. Keep
`upload.p12`, its password and Apple's key in the password manager, then delete the files.

Then add the app by hand at both. For staging it is an app of its own, with `.staging` at the end of the name:

- **Apple:** first under Certificates, Identifiers & Profiles an identifier for `ro.carservice.app`, with the capabilities
  Associated Domains and Push Notifications. Xcode makes the certificate and the profile, but not this. Then the app in App
  Store Connect, under Apps.
- **Google:** in the Play Console, Create app. The first upload tells it the name and the key.

### Build and publish a version

1. Deploy a release to production. The workflow asks the server which one runs, and stops if it is another.
2. In the API's repository open Actions, Apps, Run workflow. Give it the tag of that release, the new version, such as
   `1.4.0`, and the server. The version is the one of that release.
3. The files are at the bottom of the page of the run, for 14 days. The free plan keeps 500 MB for everything, and a run
   takes a good part of it. If a job says that the storage is full, delete the files of older runs on their pages:

   | File | What to do with it |
   |---|---|
   | `android-1.4.0-signed` | Play Console, Test and release, Internal testing, Create new release. From there it can be promoted to production |
   | `ios-1.4.0-signed` | Open the `.ipa` in Apple's app Transporter on a Mac, and deliver it. After some minutes it is in TestFlight |
   | `android-1.4.0-unsigned` | Has `CarService-debug.apk`, which runs on any Android phone without a store |
   | `ios-1.4.0-unsigned` | The archive before signing. No phone takes it |

4. Try it on a phone of each kind.
5. **Only for the first version for production:** copy the contract of its release, as below, and merge it. From then on
   CI refuses changes that this app could not bear.
6. Hand it in for review.

If a job that signs fails, repair the key and choose "Re-run failed jobs": the apps are not built again.

### The contract of the oldest app

`openapi-oldest-app.yaml` is what the API promised to the oldest app that is let in. CI compares `openapi.yaml` with it and
fails if something goes away, gets narrower or is newly required. The file cannot be missing by mistake after it was on
`main` once, but **nothing notices if nobody ever copies it.**

| When | From which release |
|---|---|
| Before the first version for production is handed in for review. Again if that version never reaches anyone and another one takes its place | The one it was built from |
| After `APP_CLIENTS_MINIMUM` was raised on production, and only once it will not be lowered again | The one from which the version that is now the minimum was built |

The list of runs of the workflow Apps names the release of each version. In the API's repository, on a new branch:

```bash
git fetch origin
revision=$(ci/release-revision.sh ghcr.io/<owner> r42-1) &&
  git show "$revision:openapi.yaml" >openapi-oldest-app.yaml &&
  ci/oldest-app.sh
```

**Never copy it at another time to make CI pass.** The apps on the phones would break. Keep the old field or value next to
the new one, or raise the minimum first.

### Links in emails that open the apps

Put these in `.env` on the server and deploy [the release that is running](#the-release-that-is-running) once more. Until then the links open the web app, which
has the same pages:

| Variable | What it is |
|---|---|
| `WEB_APP_ID` | `ro.carservice.app`, on staging `ro.carservice.app.staging` |
| `WEB_APPLE_TEAM` | The Team ID |
| `WEB_ANDROID_CERTIFICATE` | The SHA-256 fingerprint of the certificate **with which Google signs the app,** from the Play Console under App signing. It is not that of `upload.p12` |

Both files have to be there. Apple's own copy, which the phones read, can be a day old:

```bash
curl https://<domain>/.well-known/assetlinks.json https://<domain>/.well-known/apple-app-site-association
curl https://app-site-association.cdn-apple.com/a/v1/<domain>
```

### Notifications

Colleagues get one when somebody else gives them an open job, or makes, changes or cancels an appointment of theirs, and once
in the morning, between 8 and 10 on the clock of the shop, if there is something today. The API sends it straight to Apple and Google, with a key for
each in `api.env`. Without the keys of a platform nothing is sent to its phones, and everything else works. **Not tried yet
with Apple or Google.**

**Apple.** This is not the key for App Store Connect, though both are `.p8` files.

1. As Account Holder or Admin, open Certificates, Identifiers & Profiles on
   [developer.apple.com](https://developer.apple.com/account), then Keys, and add one with Apple Push Notifications service.
2. Under Configure choose **Production,** also for staging, because TestFlight uses it as well. Choose Topic Specific, with
   the name of the app.
3. Download it. **That works only once.** Fill in:

   | Variable | What it is |
   |---|---|
   | `APP_PUSH_APNS_KEY` | What `tr -d '\n' <AuthKey_<id>.p8` prints |
   | `APP_PUSH_APNS_KEY_ID` | The Key ID, on the page of the key |
   | `APP_PUSH_APNS_TEAM_ID` | The Team ID, under Membership details |
   | `APP_PUSH_APNS_TOPIC` | `ro.carservice.app`, on staging `ro.carservice.app.staging` |

**Google.** It has to be the Firebase project that `google-services.json` is from.

1. Open the project on [console.cloud.google.com](https://console.cloud.google.com/iam-admin/serviceaccounts), IAM & Admin,
   Service Accounts, and create one with the role **Firebase Cloud Messaging API Admin** and no other. It is the smallest
   ready-made role that can send. Not the account `firebase-adminsdk` that is already there: it may do far more.
2. In the new account under Keys add one of the type JSON. The browser downloads it.
3. Put the line that this prints in `api.env`, with its quotes:

   ```bash
   printf "APP_PUSH_FCM_CREDENTIALS='%s'\n" "$(tr -d '\n' <key.json)"
   ```

Keep both files in the password manager and delete them from the disk. Deploy [the release that is running](#the-release-that-is-running) once more, and look:

```bash
docker logs carservice-api-1 2>&1 | grep -E 'Messages go to|messages:|a message'
```

At the start the API only reads the keys. Whether Apple and Google accept them shows with the first message: sign in on a
phone, allow notifications, and have somebody else give you a job that is not done.

| What the log says | What it means |
|---|---|
| `Messages go to phones of [IOS, ANDROID]` | At the start: there are keys for both. `nobody`, or only one: the variables of the other are missing |
| `Set all of APP_PUSH_APNS_KEY, _KEY_ID, ...`, `A key for messages to phones cannot be read` or `APP_PUSH_FCM_CREDENTIALS is not a service account` | The API does not start. Correct the value, or put `#` before the variables of that platform, and deploy again |
| `Apple did not take a message: 403 InvalidProviderToken` | The key, its ID and the Team ID do not belong together, or the key was revoked |
| `Apple did not take a message: 403 BadEnvironmentKeyInToken` | The key is for Sandbox and not for Production |
| `Apple did not take a message: 400 DeviceTokenNotForTopic` | `APP_PUSH_APNS_TOPIC` is not the name of the app on the phone |
| `Apple did not take a message: 400 BadDeviceToken` | An app that was installed from Xcode. Those from TestFlight and the store work |
| `Google gives no access to messages: 400` or `401` | The key or its account was deleted. `0`: Google did not answer |
| `Google did not take a message: 403 PERMISSION_DENIED` | The account lacks the role, the Firebase Cloud Messaging API is off in the project, or the app was built with the `google-services.json` of another one |
| `410 Unregistered` from Apple, `404 NOT_FOUND` from Google | Nothing is wrong: the app is gone from that phone, and the API forgets it |
| `No answer to a message for a phone` | Apple or Google cannot be reached from the server. Nothing is sent again, and the job is in the list |

### End old versions of the apps

`APP_CLIENTS_MINIMUM` in `api.env` is the oldest version that is let in. **Raise it only for a security problem or when the
API can no longer serve an old version,** because everyone below it has to update before they can go on. What they have
written without a signal stays on the phone and is sent after the update.

1. The new version has to be in **both** stores, for two weeks if it is not urgent.
2. See which versions still ask. The log goes back to the last deploy at most:

   ```bash
   docker logs carservice-web-1 2>/dev/null | grep -o '"client":"[^"][^"]*"' | sort | uniq -c
   ```

3. Change the variable and deploy [the release that is running](#the-release-that-is-running) once more. To take it back, do the same with the old number.
4. When it will not be taken back any more, replace the contract of the oldest app, as above. Only then can the API drop
   what the old versions needed.

### If a key of the apps is lost or leaked

| Key | What to do |
|---|---|
| `upload.p12` or its password | Make a new one as above. The owner of the account asks for it in the Play Console under App signing, "Request upload key reset", which takes about two days. Phones notice nothing, because Google signs with a key of its own |
| Key for App Store Connect | Revoke it there under Integrations, make a new one, and replace the three secrets. Apps in the store go on working |

## An owner has lost the account

When the address of an account changes, the old address gets an email. It names `APP_MAIL_SUPPORT` for owners who did not do
that themselves and have no other owner to ask. Someone may be sitting in the account at that moment, so do this the same day.
Whoever writes may also be the thief: **every step below has to fit, otherwise stop.**

Open the database once and stay in it. `<...>` stands for what you have to fill in:

```bash
docker exec -it carservice-db-1 psql -U postgres carservice
```

**1. Is it really the owner?** The email has to come **from the old address**, and its headers have to say `pass` for
`dkim` or `spf`. A name or a phone number proves nothing. For a day the notice itself is still there, and `user_id` is the
account:

```sql
SELECT recipient, reference AS user_id, sent_at FROM outgoing_emails
 WHERE kind = 'EMAIL_CHANGED' AND recipient = lower('<old address>');
```

After that day, look in a backup from before the change. They stay for 30 days. The first column is the id of the account:

```bash
docker exec -i carservice-db-1 pg_restore --data-only --table users --file - \
  < /opt/carservice/backups/<file>.dump | grep -iF '<old address>' | cut -f 1-4
```

If neither knows the address, do not go on.

**2. Stop everything in the shop,** so that nobody changes more. Look up its name:

```sql
SELECT s.id AS shop_id, s.name, s.created_at, u.email AS address_now, u.role FROM users u JOIN shops s ON s.id = u.shop_id
 WHERE u.id = '<user_id>';
```

Then sign in at `https://<domain>/admin`, see [Accounts for the platform](#accounts-for-the-platform), search for it and
choose "Suspendă accesul". If two shops have the same name, compare when they were created. All sessions end at once. The
owners will read the reason in their log, and perhaps the thief too: write only that the account is being checked.

**3. Give the account back.** Type the whole block. Without `COMMIT` nothing has happened, and `ROLLBACK` undoes it. If
the old address belongs to another account by now, the first line fails: roll back and stop.

```sql
BEGIN;
UPDATE users SET email = lower('<old address>'), version = version + 1, updated_at = now() WHERE id = '<user_id>';
UPDATE user_sessions SET revoked_at = now() WHERE user_id = '<user_id>' AND revoked_at IS NULL;
DELETE FROM account_links WHERE user_id = '<user_id>';
DELETE FROM invitations WHERE invited_by = '<user_id>';
COMMIT;
```

Then look at the team. An owner who came after the change can be the thief's second account. Ask about each of them, and
deactivate those that nobody knows:

```sql
SELECT id, email, full_name, role, active, created_at FROM users
 WHERE shop_id = '<shop_id>' AND deleted_at IS NULL ORDER BY created_at DESC;
UPDATE users SET active = false, version = version + 1, updated_at = now() WHERE id = '<id>';
UPDATE user_sessions SET revoked_at = now() WHERE user_id = '<id>' AND revoked_at IS NULL;
DELETE FROM invitations WHERE invited_by = '<id>';
```

**4. A new password, while the shop is still suspended.** The thief knows the old one, and it works again as soon as the shop
is open. First note its hash:

```sql
SELECT password_hash FROM users WHERE id = '<user_id>';
```

Only then tell the owner to choose another password with "Ai uitat parola?" on the sign-in page. The link arrives at the
address that the account has now, and works in a suspended shop. Signing in does not work yet. Wait until the owner says that
it is done, and look for yourself. `<hash>` is what you have noted, and this has to be `t`:

```sql
SELECT password_hash <> '<hash>' AS changed FROM users WHERE id = '<user_id>';
```

**5. Only now open the shop again,** in `/admin` with "Redeschide accesul".

Write down who asked, when, what proved it and what you changed. The log of the shop has the
suspension, but nothing of what you did in the database.

## A shop wants to be opened again

When an owner closes a shop, all owners get an email with the day on which everything is deleted, 30 days later. It says that
they can write to `APP_MAIL_SUPPORT` before that day. **After it nothing can be brought back.**

1. The headers of the email have to say `pass` for `dkim` or `spf`. This shows everyone who is or was in the team, who closed
   the shop, and who lost the role of owner or the account in the 30 days before that:

   ```bash
   docker exec -it carservice-db-1 psql -U postgres carservice
   ```

   ```sql
   SELECT s.id AS shop_id, s.name, s.closed_at, u.id AS user_id, u.email, u.role, u.active, u.deleted_at,
          EXISTS (SELECT FROM audit_log a WHERE a.shop_id = s.id AND a.user_id = u.id AND a.action = 'CLOSED') AS closed_it,
          (SELECT max(a.occurred_at) FROM audit_log a
            WHERE a.shop_id = s.id AND a.subject = u.id AND a.action IN ('UPDATED', 'DELETED')
              AND a.changes @> '[{"field": "role", "before": "OWNER"}]'
              AND a.occurred_at > s.closed_at - interval '30 days') AS lost_it_at
     FROM shops s JOIN users u ON u.shop_id = s.id
    WHERE s.closed_at IS NOT NULL AND
          s.id IN (SELECT shop_id FROM users WHERE email = lower('<address of the sender>'))
    ORDER BY u.role = 'OWNER' AND u.deleted_at IS NULL DESC, u.email;
   ```

   - **The sender is an owner now** (`role` is `OWNER`, `deleted_at` is empty): go on with step 2.
   - **The sender has a date in `lost_it_at`:** they got our email because a thief removes the others first. But it can also
     be a partner who has left for good. **Their word alone opens nothing and gives nobody a role.** Leave the shop closed,
     and write to the address of every owner of now: "[name of the shop] was closed on [day]. A former owner asks us to open
     it again. Did you close it, and do you agree?" The shop stays as it is for 30 days, so there is time.
     - An owner of now says that it was not them, or agrees: go on with step 2, as a request of that owner. Once the shop is
       open they can invite the other one again or give the role back, on the page "Echipă".
     - An owner of now says that they closed it, or two of them say different things: it stays closed. They have to settle it
       between them, and we take no side.
     - Nobody answers within 7 days: ask the sender for a recent extract from the trade register (certificat constatator)
       that names them as administrator of the company with the name and tax id of the shop. Without it stop. With it, and
       with the yes of the owner of the platform, do step 2, and give them the account back while the shop is still closed. If
       their address belongs to another account by now, this fails: stop.

       ```sql
       UPDATE users SET role = 'OWNER', active = true, deleted_at = NULL, version = version + 1, updated_at = now()
        WHERE id = '<user_id>' AND shop_id = '<shop_id>';
       ```

       They choose a new password with "Ai uitat parola?" before you open the shop.
   - **Anyone else:** do not go on.
2. **Did none of them close it, or did somebody remove other owners shortly before?** Then a stranger knows a password.
   Leave the shop closed, and have every owner choose a new one with "Ai uitat parola?", which works in a closed shop.
   Look at the team as in step 3 of [An owner has lost the account](#an-owner-has-lost-the-account). If the address of an
   owner was changed, follow that section from its beginning.
3. In `/admin` search for the shop and choose "Redeschide contul închis". The reason is for the owners. Everyone has to
   sign in again, and links that customers have work again.

## A shop has to erase more than five customers a day

An owner can erase five customers in 24 hours, so that a stolen password cannot empty a shop. The page of the web app names
this address for more. **First ask them to go on tomorrow:** five a day are 150 in the month that the GDPR gives them.

If that is not enough, check that the email comes from an owner of now, as in step 1 of
[A shop wants to be opened again](#a-shop-wants-to-be-opened-again). This shop is open, so leave out
`s.closed_at IS NOT NULL AND`, and write `now()` in the place of `s.closed_at - interval`, that is `now() - interval`. Then
add a line to `/opt/carservice/api.env` and deploy [the release that is running](#the-release-that-is-running) once more:

```text
APP_ERASURE_CUSTOMERSPERDAY=50
```

It holds for all shops. So take the line out on the next day and deploy again.

Only an owner of now can ask for this, never somebody with `lost_it_at`. One erasure can also be too much alone, if the
customer got vehicles from many others in the last 30 days. Ask the owner whether these vehicles are really that customer's,
because everything about them goes. The variable helps then too.

## Customers were erased by a thief

Whenever a customer is erased, all owners get an email that names `APP_MAIL_SUPPORT`. If none of them did it, somebody knows a
password: first suspend the shop and follow [An owner has lost the account](#an-owner-has-lost-the-account) from step 1, or
from step 4 if no address was changed. This shows whose account it was, which is the `<user_id>` there:

```sql
SELECT a.user_id, u.email, count(*) AS erased, min(a.occurred_at) AS first_time, max(a.occurred_at) AS last_time
  FROM audit_log a JOIN users u ON u.id = a.user_id
 WHERE a.shop_id = '<shop_id>' AND a.action = 'ERASED' AND a.subject_type = 'CUSTOMER' AND a.occurred_at > now() - interval '30 days'
 GROUP BY a.user_id, u.email;
```

Note the times too. After a restore this log no longer has them.

Former owners get this email too. If one of them writes, ask the owners of now first, as in step 1 of
[A shop wants to be opened again](#a-shop-wants-to-be-opened-again). Do not suspend a shop because of the word of somebody
who has left.

Erasing is meant to be final. **The only way back is a backup, and it takes all shops back to that time:** what any of them
has entered since then is lost. Ask the owner of the platform first. Photos and documents of these customers do not come
back at all, because they were deleted at once. A customer who was erased by mistake can only come back in the same way.

1. Restore the newest backup from before the theft, see [Back up and restore](#back-up-and-restore).
2. The restore carries over who was erased, and **at 00:30 UTC the API erases them again.** Take the entries of the thief out
   before that, and nobody else's: the others wanted to be erased. If you need longer, first hold the job with
   `APP_ERASURE_CRON=-`, as in [The server and its database are both lost](#the-server-and-its-database-are-both-lost).
   Times are in UTC:

   ```bash
   docker exec -it carservice-db-1 psql -U postgres carservice
   ```

   ```sql
   SELECT e.subject, e.erased_at, c.name FROM erasures e LEFT JOIN customers c ON c.id = e.subject
    WHERE e.kind = 'CUSTOMER' AND e.shop_id = '<shop_id>' ORDER BY e.erased_at;
   DELETE FROM erasures WHERE kind = 'CUSTOMER' AND shop_id = '<shop_id>'
      AND erased_at BETWEEN '<first time> UTC' AND '<last time> UTC';
   ```

   A row without a name is not in this backup, so it was erased or added at another time.
3. The restore keeps the team, the addresses and the passwords of now. What you have repaired in steps 3 and 4 of [An owner has
   lost the account](#an-owner-has-lost-the-account) stays, and so does what you have not: look at the team once more, and go
   through what is missing. Only then step 5.
4. For 30 days the entries are still in the file `<time>-restore.dump` of this restore, and every later restore reads them
   again. Then repeat step 2.

## Accounts for the platform

The people who run the platform see which shops there are and how much each of them uses, and can suspend one. They see
no customer, vehicle or job (ADR 0009). They sign in at `https://<domain>/admin`, to which no page links. No page makes
such an account either: whoever can sign in on the server does.

```bash
ssh -t deploy@<server> /opt/carservice/releases/r41-1/create-admin.sh <email>
```

Take [the release that is running](#the-release-that-is-running), and a key of your own: the one of the workflows cannot open a terminal. The script asks
for the password twice and does not show it. It wants at least 16 characters and refuses what is easy to guess or has
leaked before. For that it sends the first five characters of a hash to `api.pwnedpasswords.com`, like the API. Let a
password manager make it: there is no second factor, and no email for a forgotten password.

| When | Command |
|---|---|
| A password is lost, or somebody else may know it | `create-admin.sh --new-password <email>`. Every session of this account ends at once |
| Somebody no longer works here | `create-admin.sh --remove <email>`. The same, and the account is gone. The server still knows their SSH key: remove it from `/home/deploy/.ssh/authorized_keys` |

Give everyone an account of their own, so that one of them can be removed. To see who has one:

```bash
docker exec carservice-db-1 psql -U postgres carservice -c "SELECT email, created_at FROM platform_admins ORDER BY email"
```

**Remove one only with this command.** It notes the id in `/opt/carservice/removed-admins`, and only so a restore knows that the
account must not come back. `restore.sh` takes only ids from this file, and says how many other lines it has found, or that there is
no file. If the server was lost, this file is lost too. **Then look at the list after the restore:** accounts that were removed
after the backup are back, and passwords are the ones from then.

## Switch a feature off

Five things can be switched off for all shops at once in `/admin`, with a reason, and without a deploy (ADR 0030). Use it when one
of them does harm or costs money, and switch it on again when that is over. **Nobody is reminded:** `/admin` shows on its first
page what is off, and since when.

| Switch | While it is off |
|---|---|
| New shops | Nobody can register. Links that were sent work again afterwards, if their 48 hours are not over |
| Messages to customers | None leaves and none is planned. What waits leaves afterwards, but no change of an appointment that was made meanwhile. See [Stop all messages at once](#stop-all-messages-at-once) |
| SMS | Customers who agreed to email get that. For those who agreed only to SMS the message is dropped and does not come later, and their shops see whom to call |
| New photos and documents | What is there can be read. The phone apps keep new photos and try again |
| Phone notifications | None is sent, and none is made up for later |

**Right after messages are switched on again, `MessagesWait` can be true for a few minutes,** until what has waited is gone.

The reason is kept for good, so write no name of a customer into it. A restore keeps the switches as they were last.

## Legal texts

Terms, privacy policy, processing agreement and cookies are pages of the site. **They say "Ciornă" until three things are true:**
everything in `APP_LEGAL_...` is filled in, no text has a mark `[De verificat` any more, and `APP_LEGAL_APPROVED` is the version
that a lawyer has approved. What is missing is in the log: `docker logs carservice-api-1 2>&1 | grep -i legal`. Until then no owner
is asked to accept them, and **no real shop should use the platform.** Another company for hosting, email, files, copies or error
reports has to be changed in `api.env` too, because the texts name it.

**`APP_LEGAL_APPROVED` has to be exactly the day of the newest text** in the release that runs. So a release with a new text shows a draft until
a lawyer has approved that, and after going back to a release with older texts the older day has to be there.

The API cannot know of the copies of the backups and of Sentry in the web app, so `deploy.sh` compares these two with
`APP_LEGAL_BACKUPS` and `APP_LEGAL_ERRORREPORTS`. While the texts are a draft it only says at the end what does not fit. **Once
`APP_LEGAL_APPROVED` is set it refuses to deploy,** because then real people read the wrong names.

## Files

Photos and documents are in a storage that speaks S3, and not in the database or its backups. Without the settings for it,
or without `APP_SCANNER`, an upload is refused and everything else works. **Not tried yet with a real provider.**

1. Make a bucket with a provider in the EU. **Private, and with versioning off:** old versions would survive an erasure.
2. Make a key that can read, write and delete objects in this bucket, and nothing else.
3. Fill in all five `APP_STORAGE_...` in `api.env`: the API does not start with only some of them. `WEB_FILES_ORIGIN` in
   `.env` is `https://` and the name in the address of a file, without a path. Some providers put the name of the bucket in front. If photos stay empty and the console of the
   browser names `img-src`, this is the setting that is wrong.
4. Decide about viruses. `APP_SCANNER=clamav` needs a clamd that the API can reach, at `APP_SCANNER_HOST`. In our
   test it took 1.1 GB, and 2.2 GB while it loaded new signatures, which it does every day. With a limit of 2 GB it was
   killed, so give it 3. The rest of the stack may take 4.9, so a server with 8 is too small and it needs 16. Our stack does not have a
   clamd yet.
   `APP_SCANNER=none` stores files without a scan. The owner has to agree to that in writing.
5. Deploy, and attach a photo to a vehicle.

The storage is not backed up here. A deleted file stays in it for 30 days, as long as the oldest backup, so that a restored
database finds its files. What an erasure deletes is gone at once. After a restore, see
[Back up and restore](#back-up-and-restore).

## When it is down or slow

Start with these three:

```bash
docker ps --all --format 'table {{.Names}}\t{{.Status}}'
docker logs --tail 50 carservice-api-1
df -h /
```

| What people see | Where to look |
|---|---|
| Nothing at all, or a certificate warning | `carservice-web-1`, the DNS record, the firewall, the certificate |
| 502 or 504 within 5 seconds | The API is starting or has stopped: its status and log |
| 504 after 30 seconds | The API runs but does not answer: its log, then the database |
| The connection is closed at once, but only from one place | That address has 100 connections open, the most that nginx allows. The log of nginx says so, once a minute for each address, with the network it is in. Count them as below |
| 429 | One address sent too much. Many people behind one address share its limits. The log of nginx has the status |
| 500 | The log of the API has the cause, under the id of the request. All requests, after 5 seconds: the database is gone |
| Everything is slow | Grafana: which route, whether requests wait for a database connection, whether the memory is full. If `docker stats --no-stream` shows the database at its limit and the disk is busy, its cache is too small: `docker update --memory 2g --memory-swap 2g carservice-db-1` gives it more at once, without an interruption, if the server has that much. That is lost when the container is made anew, so `deploy/compose.yaml` has to say it too |
| No email arrives | [Email](#email) |
| Customers get no messages | [Messages to customers](#messages-to-customers) |
| Only uploads fail, with 503 | The storage or the scanner does not answer, or is not set: the log of the API, then [Files](#files) |
| Only uploads fail, with 429 | nginx takes three at once from one address and twelve from all |

To count the connections of each address, now:

```bash
docker exec carservice-web-1 netstat -tn |
  awk '$4 ~ /:(8080|8443)$/ && $6 == "ESTABLISHED" { sub(/:[0-9]+$/, "", $5); n[$5]++ } END { for (a in n) print n[a], a }' |
  sort -rn | head
```

To see what the database is doing:

```bash
docker exec carservice-db-1 psql -U postgres carservice \
  -c "SELECT pid, now() - query_start AS running, state, wait_event_type, left(query, 80) AS query
      FROM pg_stat_activity WHERE datname = 'carservice' AND state <> 'idle' ORDER BY running DESC"
```

**Grafana** is not on the internet. Open a tunnel (not tried yet) with a key of your own, then http://localhost:8430
with the user `admin`:

```bash
ssh -N -L 8430:127.0.0.1:8430 deploy@<server>
```

### Alerts

Prometheus looks at 19 rules all the time. Alertmanager writes an email as soon as one is true, and another one when it is over.
What is under "now" comes again every 4 hours, the rest once a day (ADR 0029). **Without `ALERTS_TO` nobody is written to,** and
every deploy says so. Not tried yet with a real mail provider or a real service outside.

1. **The mail server.** `ALERTS_SMTP_HOST` has the port, such as `smtp.example:587`. It can be the provider from [Email](#email),
   with a password of its own. `ALERTS_TO` is an address that somebody reads on a phone, and not one that depends on our domain.
2. **The service outside.** It tells of what no email from the server can: that the server is gone, or the mail provider. The owner
   chooses one and makes the account. It has to do three things:
   - ask `https://<domain>/api/v1/health` every few minutes, and expect 204,
   - expect the heartbeat, a request to an address that it gives you, every 5 minutes, and warn after 15 without one. That
     address is `ALERTS_HEARTBEAT_URL`. It is a secret: whoever knows it can keep the service quiet,
   - warn by SMS, by a call or by its own app, and not through our mail provider.

   It learns the domain and when it was down, and nothing else.
3. Deploy. **Then try it once, on staging first, and wait for the emails and the call:**

   ```bash
   docker stop carservice-api-1       # SiteDown and ApiDown within 5 minutes
   docker start carservice-api-1      # over, 2 minutes later
   docker stop carservice-alertmanager-1    # the service outside warns after 15 minutes
   docker start carservice-alertmanager-1
   ```

**The heartbeat stops on purpose** when an email about an alert could not be sent, and when emails about accounts have waited for
30 minutes. So if the service outside says that the heartbeat is missing although the site answers, look at the mail provider
first, and then with the next command for what else is true.

Every morning the workflow Backups asks as well, and GitHub sends an email if there was an alert since the day before. To ask
now, which prints nothing but the heartbeat if all is well:

```bash
docker exec carservice-prometheus-1 promtool query instant http://127.0.0.1:9090 'ALERTS{alertstate="firing"}'
```

**A restore sets off `SiteDown` and `ApiDown`** if it takes more than 3 minutes. A deploy does not.

| Alert | What it means | What to do |
|---|---|---|
| `SiteDown` | For 3 minutes the site has not answered over HTTPS | With `ApiDown` it is the API. Alone it is nginx or its certificate: `docker ps --all`, `docker logs --tail 50 carservice-web-1`, then [Certificates](#certificates). If `curl -I https://<domain>` works from your computer, `blackbox-exporter` is the trouble |
| `ApiDown` | For 3 minutes the API has not answered | `docker logs --tail 100 carservice-api-1`. Did a deploy or a restore stop half way? Then run it again. If the database is the trouble, `docker logs --tail 50 carservice-db-1` and `df -h /` |
| `ApiRestarts` | It has started more than 3 times in an hour. Docker starts it again when it ends | `docker logs carservice-api-1 2>&1 \| grep -B 20 'OutOfMemory\|APPLICATION FAILED'`. After a deploy, [go back](#go-back-to-an-earlier-release) |
| `ManyErrors` | More than 2 of 100 answers in 5 minutes are an error of ours, and at least 10 | [Find a request](#find-a-request) has the errors. After a deploy, go back |
| `ErrorsInLog` | More than 20 errors in the log in 15 minutes, also from jobs that nobody waits for | `docker logs --since 20m carservice-api-1 \| grep '"level":"ERROR"'`. Often a provider for email, SMS or files does not answer |
| `SlowAnswers` | For 20 minutes more than 5 of 100 answers took longer than 300 ms. Files, PDF, CSV, signing in and `/admin` do not count | In Grafana, which page it is, and the processor. During a backup at 09 or 13 UTC it may be that. Otherwise the server may be too small |
| `ConnectionsUsedUp` | For 2 minutes requests have waited for a connection to the database | Something is slow: `docker exec carservice-db-1 psql -U postgres -c "SELECT pid, now() - query_start AS since, wait_event_type, left(query, 80) FROM pg_stat_activity WHERE state <> 'idle' ORDER BY since DESC"`. Starting the API again ends all of it |
| `MemoryOfApi` | After cleaning up, its memory is still over 85 of 100 parts full | It stops by itself when nothing is left, and starts again. Look what has grown in Grafana, and start it again at night |
| `MemoryOfServer` | Less than a tenth is free | `docker stats --no-stream`, and `ps aux --sort -rss \| head` for what is not ours. Grafana can be stopped first: no alert needs it |
| `DiskNearlyFull` | Less than 15 of 100 parts are free | `df -h /`, `docker system df`, `du -sh /opt/carservice/*`. Old images of ours go with every deploy. **Never `docker system prune --volumes`:** the database is a volume |
| `CertificateExpires` | It ends in less than 10 days, and nginx should have renewed it | [Certificates](#certificates) |
| `BackupMissing` | There is none of the last 6 hours, or nobody knows | [Back up and restore](#back-up-and-restore) |
| `CopyMissing` | None of the last 6 hours is elsewhere. Only if copies are set up | The same, and [Copies elsewhere](#copies-elsewhere) |
| `EmailsWait` | An email about an account could have left 15 minutes ago, and the mail server has not refused it: it cannot be reached, does not answer, refuses the sign-in or is closing down. Nobody gets a new password | The mail provider: `docker logs --since 1h carservice-api-1 \| grep -i mail`, then [Email](#email). Nothing is lost for a day |
| `EmailsRefused` | For 30 minutes the mail server has refused an email about an account, because of its address, its sender or its text, and has accepted no other since | Most likely a setting of ours: a sender that the provider does not know, a domain that is not confirmed, or a quota that is used up. The log names the code of the answer, such as `SendFailedException 550`: `docker logs --since 1h carservice-api-1 \| grep 'could not be sent'`. If it is one mistyped address on a quiet day, the next email that gets through ends it. The heartbeat goes on |
| `MessagesWait` | A message to a customer could have left more than an hour ago, and is still here | Were they stopped on purpose, with `APP_MESSAGES_SENDCRON`? The switch in `/admin` does not set this off, but for a few minutes after messages are on again it can be true. Otherwise the mail server or SMSAPI refuses, or the job stands still: `docker logs --since 2h carservice-api-1`, then the account of the provider. For SMS the most likely cause is that no money is left, see [SMS do not arrive](#sms-do-not-arrive). Nothing is lost for a day |
| `MessagesWithoutAnswer` | In a day more than one message in a hundred got no clear answer, and at least three | The provider hangs, or the connection to it breaks. Look at `UNKNOWN` in [Messages to customers](#messages-to-customers), by channel, and for SMS at [SMS do not arrive](#sms-do-not-arrive). Nothing is sent again, so the shops have to call. If it goes on, stop the messages until the provider answers |
| `SmsNearlyUsedUp` | All shops together have used 80 of 100 SMS that they may send in 24 hours | See who sends them, with the first list in [A shop sends nonsense](#a-shop-sends-nonsense). If one shop sends most of it, look at it there. If it is many and the owner of the platform agrees to the cost, raise `APP_MESSAGES_SMSPERDAY`: each 1,000 are 44 EUR more a day at most |

The rules are in `deploy/alerts.yml`. A message whose sending was cut off when the API was stopped is `UNKNOWN` in the database
and not in the second alert.

## Find a request

Every answer of the API has an id in the header `X-Request-Id`, and errors have it in `requestId` as well:

```bash
docker logs carservice-api-1 2>&1 | grep <id>
docker logs carservice-web-1 2>&1 | grep <id>
```

nginx logs every request, the API only what went wrong. If `upstreamStatus` is empty in the line of nginx, the request
never reached the API. Failed requests of the last hour:

```bash
docker logs --since 1h carservice-web-1 2>/dev/null | grep '"status":5'
```

## How long logs stay

Each container keeps five files of 10 MB, then the oldest goes. **A deploy removes the logs of the containers it
replaces,** so save what you still need: `docker logs carservice-api-1 > api.log 2>&1`. Metrics stay for 15 days.

The API and nginx write one JSON object per line. nginx adds a few plain lines when it starts and while the API is gone.
Logs have no names, plates, emails, tokens of links or full addresses. A backup has the names, plates and emails: treat it
like the database.

## Keep it current

Dependabot opens grouped pull requests, every day for the base images and every week for libraries, services and actions.
A new major version comes alone, and for PostgreSQL, Java and Node it does not come at all: look at those once a year.

The weekly run fails when one of our libraries or a package of Alpine has a known serious vulnerability. If there is no
fix yet, `.trivyignore.yaml` can accept it for up to 90 days, with a reason.

**`Scan the images of others` looks at PostgreSQL, Prometheus and the rest of `deploy/compose.yaml`,** every week and when a
pull request changes one of them. It fails for what is High or Critical and has a repair, and holds up nothing else. First look
for a newer patch release, which Dependabot brings by itself. If there is none yet, read what the vulnerability needs. If that
cannot happen here, write it down in `ci/services.trivyignore.yaml`, for up to 90 days. If it can, switch the service off until
there is a repair: shops can work without Prometheus and Grafana. The same on your own machine: `ci/scan.sh services`.

**It does not see nginx itself and the Java runtime.** The only sign that one of them has an update is the pull request
of Dependabot for the base image, in the web repository for nginx and in the API's for Java. Merge it within days, then
deploy. What a new nginx fixes is on https://nginx.org/en/security_advisories.html.

The server itself needs its own updates: `sudo apt update && sudo apt upgrade`.
