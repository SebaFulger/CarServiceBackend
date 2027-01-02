# CarService API

The backend of CarService, a platform for small auto repair shops. Each shop has its own team, its vehicles and the
work done on them, and never sees another shop's data.

Spring Boot 4 on Java 21, with PostgreSQL 16. The contract with the web and mobile clients is `openapi.yaml`.

## Run everything in Docker

You need Docker and both repositories, side by side under exactly these names:

```bash
git clone <address of this repository> "CarService l"
git clone <address of the web app's repository> "car-service-frontend l"
cd "CarService l"
docker compose up --build
```

There is nothing to configure. The first start takes a few minutes. Then open http://localhost:8480, choose "Intră în
cont" (Sign in), and use `owner@nord.test` with the password `cheie-dinamometrica`. The other demo accounts are listed
below.

| Address | What it is |
|---|---|
| http://localhost:8480 | The web app, with the API under `/api/v1` |
| http://localhost:8425 | Mailpit, which catches every email |
| http://localhost:8470 | Object storage that speaks S3 |

Prometheus and Grafana start with `docker compose --profile monitoring up`. Grafana is then at
http://localhost:8430, with the user `admin` and the password `carservice`.

If a port is taken, copy `.env.example` to `.env` and change it there. `docker compose down --volumes` deletes the data,
and the next start is a clean one.

On macOS, Docker's app has to be allowed to read the folder when the system asks, otherwise the start hangs.

`deploy/` is what a server gets with each release, and `ci/` is what the workflows run. `ci/check.sh` starts a second
stack from nothing, tests it, also in real browsers, and removes it. Its last part lets three months pass in two shops, with a
clock that the tests move: `ci/check.sh stack` leaves that out, and `ci/check.sh week` runs nothing else.

It needs Python 3, `npm ci` in the web app and, once, `npx playwright install chromium`, on Linux also `webkit`. On a Mac,
WebKit runs in a container, because it makes macOS lose memory. `ci/oldest-app.sh` says whether `openapi.yaml` still fits the
oldest phone app in use. Servers are in `docs/runbook.md`.

## Run the API from source

You need Java 21 and an empty PostgreSQL 16 database. On a server of your own:

```bash
createdb carservice_dev
```

Or in Docker:

```bash
docker run -d --name carservice-db -p 127.0.0.1:5432:5432 \
  -e POSTGRES_USER="$USER" -e POSTGRES_DB=carservice_dev -e POSTGRES_HOST_AUTH_METHOD=trust \
  postgres:16-alpine
```

Registering, inviting and resetting a password send emails. Mailpit catches them and shows them at
http://localhost:8025. Without it the API runs too, and emails wait for up to a day:

```bash
docker run -d --name carservice-mail -p 127.0.0.1:1025:1025 -p 127.0.0.1:8025:8025 axllent/mailpit:v1.35.1
```

Photos, documents and logos go into an object storage. Without it the API runs too, and refuses them:

```bash
docker run -d --name carservice-storage -p 127.0.0.1:7070:7070 \
  -e ROOT_ACCESS_KEY=carservice -e ROOT_SECRET_KEY=carservice-local \
  --entrypoint sh versity/versitygw:v1.12.0 -c 'mkdir -p /data/carservice && exec versitygw posix /data'
```

Then start the API:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

It listens on http://localhost:8080/api/v1, with Swagger UI at http://localhost:8080/swagger-ui.html. The jar is built
without Swagger UI, the `local` profile and the demo data. If the database is somewhere else, set
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`.

Port 8081 is used too, for health and metrics. A second copy at the same time needs two ports of its own, in
`SERVER_PORT` and `MANAGEMENT_SERVER_PORT`.

The `local` profile adds two demo shops. Every account has the password `cheie-dinamometrica`, so without this profile
the API refuses to start on a database that has them.

| Shop | Owner | Mechanic | Read-only |
|---|---|---|---|
| Atelier Nord | `owner@nord.test` | `mechanic@nord.test` | `readonly@nord.test` |
| Service Auto Sud | `owner@sud.test` | `mechanic@sud.test` | `readonly@sud.test` |

## Configuration

Without the `local` profile, these have no default and come from the environment:

| Variable | What it is |
|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | The database, such as `jdbc:postgresql://db:5432/carservice` |
| `APP_JWT_KEYS_0_ID` | A name for the key that signs access tokens. It must never have been used before: take the day, such as `2026-12-29` |
| `APP_JWT_KEYS_0_SECRET` | At least 256 random bits in Base64: `openssl rand -base64 32` |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | The mail server. It has to offer STARTTLS, usually on port 587 |
| `APP_MAIL_FROM` | The sender, such as `CarService <no-reply@example.ro>` |
| `APP_MAIL_SUPPORT` | Whom owners write to, such as `ajutor@example.ro`, when they have lost their account, want a closed shop back or did not erase a customer themselves. Named in the emails about a changed address, a closed shop and an erased customer. Somebody has to read it, and `docs/runbook.md` says what to do then |
| `APP_SITE_URL` | The address of the web app, such as `https://example.ro`, without a slash at the end. Every link in an email starts with it |

Two more decide about files. Without them the API starts, and refuses uploads with 503:

| Variable | What it is |
|---|---|
| `APP_STORAGE_ENDPOINT`, `APP_STORAGE_REGION`, `APP_STORAGE_BUCKET`, `APP_STORAGE_ACCESS_KEY`, `APP_STORAGE_SECRET_KEY` | A private bucket in a storage that speaks S3. All of them or none |
| `APP_STORAGE_PUBLIC_ENDPOINT` | The address of the storage for browsers, if it is not the one above |
| `APP_SCANNER`, `APP_SCANNER_HOST` | `clamav` and the host of a clamd, or `none`, which stores files without looking for viruses |

And these send messages to phones. Without those of a platform nothing is sent to it, and everything else works:

| Variable | What it is |
|---|---|
| `APP_PUSH_APNS_KEY` | The content of the `.p8` file from Apple in one line, with or without the lines around the key |
| `APP_PUSH_APNS_KEY_ID`, `APP_PUSH_APNS_TEAM_ID` | The two names from Apple that go with it |
| `APP_PUSH_APNS_TOPIC` | The name of the app, such as `ro.carservice.app` |
| `APP_PUSH_FCM_CREDENTIALS` | The service account of the Firebase project, as JSON in one line |

Messages to the customers of the shops leave without any of these. An owner has to switch them on, and the customer has to
have agreed:

| Variable | What it is |
|---|---|
| `APP_MESSAGES_FROM` | An address of their own, such as `mesaje@example.ro`, so that a complaint about them does not hurt the emails with passwords. Without it, or empty, they come from `APP_MAIL_FROM`. The name is always that of the shop |
| `APP_MESSAGES_FROMHOUR`, `APP_MESSAGES_TOHOUR` | When they may leave, on the clock of the shop: `9` and `20`. Reminders wait until 10:00, and on Sundays only messages about appointments leave. `0` and `24` mean at any time and are for a local stack |
| `APP_MESSAGES_SENDCRON` | `-` stops all of them at once |
| `APP_MESSAGES_CALLSPERDAY` | How many calls a shop can note in 24 hours: `1000`. Then 429 `RATE_LIMITED` |

And these send them by SMS, which the operator pays for. Without a provider none is sent, and everything else works:

| Variable | What it is |
|---|---|
| `APP_SMS_PROVIDER` | `smsapi`, or empty for no SMS. `mail` stands in for one: an SMS is an email to `<number>@sms.invalid`. The API refuses to start with it unless `app.mail.secure` is `false`. On in `local` |
| `APP_SMS_TOKEN`, `APP_SMS_SENDER` | The token of the account at SMSAPI, and the name that is registered there. Both, if the provider is `smsapi` |
| `APP_LEGAL_OPERATOR`, `_TAXID`, `_REGISTRY`, `_ADDRESS`, `_EMAIL` | Who runs the platform, for the legal texts: name, CUI, number in the trade register, address, and where people write |
| `APP_LEGAL_HOSTING`, `APP_LEGAL_MAILPROVIDER` | Name and country of the companies that have the server and send the emails |
| `APP_LEGAL_STORAGE`, `APP_LEGAL_BACKUPS`, `APP_LEGAL_ERRORREPORTS` | The same for files, copies of the backups and Sentry, each only if there is one. Sentry also if only the web app or the phone apps use it |
| `APP_LEGAL_APPROVED` | The version of the newest legal text of this release, once a lawyer has approved all of them, such as `2027-02-01`. An earlier or a later day approves nothing. Without all of these the texts are shown as a draft |
| `APP_MESSAGES_SMSPERSHOP`, `APP_MESSAGES_SMSPERDAY` | What it may cost at most: `100` parts in a month for a shop, and `1000` in 24 hours for all of them. A message has one part or two |
| `APP_MESSAGES_SMSPERNEWSHOP` | The same for the first 14 days of a shop together: `10`. Registering is free, so a few new shops could use up the SMS of all others |

To replace the key, move the old one to `APP_JWT_KEYS_1_ID` and `APP_JWT_KEYS_1_SECRET`, and put the new one in its
place, under a new name. If both have the same name, the API does not start. The first key signs and all of them verify,
so nobody is signed out. After 15 minutes the old one can go.

The rest is in `src/main/resources/application.yml`. As an environment variable, a name is in capitals, with `_` for
each dot and without dashes: `app.session.max-age` is `APP_SESSION_MAXAGE`.

| Setting | Default | What it does |
|---|---|---|
| `app.jwt.access-token-lifetime` | `15m` | How long an access token is valid |
| `app.session.idle-timeout` | `14d` | Ends a session that is not used |
| `app.session.max-age` | `90d` | Ends every session |
| `app.session.refresh-retry-window` | `30s` | How long a browser can repeat a refresh after a lost response. A phone can until the new token is used |
| `app.session.secure-cookies` | `true` | Cookies only over HTTPS. Off in `local` |
| `app.session.cleanup-cron` | `0 30 3 * * *` | When ended sessions are deleted, invitations that expired 30 days ago without an answer, keys of requests that are older than 30 days, who came without being a customer and why colleagues were away 30 days after it is over, and what customers were told more than 24 months ago |
| `app.login-throttle.max-attempts` | `5` | Wrong passwords before an email is locked |
| `app.login-throttle.lock-duration` | `15m` | How long the lock lasts |
| `app.breached-passwords.enabled` | `true` | Refuses passwords from known leaks. Sends five characters of a hash to `app.breached-passwords.url` |
| `app.breached-passwords.timeout` | `2s` | After this, the password is accepted without the check |
| `app.mail.secure` | `true` | Asks the mail server for TLS and signs in. Only for one that catches everything, such as Mailpit, can it be `false`. Off in `local` |
| `app.mail.per-hour-and-address` | `3` | Emails of one kind to one address. More registrations and password resets are dropped without a word, a shop that asks for more invitations, or a person who asks for more new addresses, is refused, and notices have no limit. Counting starts anew once the links that were sent no longer work |
| `app.mail.send-cron` | `*/2 * * * * *` | When waiting emails are sent, ten at a time. One that fails is tried again after 5 minutes, then after twice as long each time, for a day. One whose mailbox does not exist, by the code of the mail server, is closed at once |
| `app.mail.cleanup-cron` | `0 10 * * * *` | When emails sent more than a day ago are deleted from the queue |
| `app.messages.per-customer` | `5` | Messages that an address gets from one shop in a day, whichever customers have it. What is more is left out, and the vehicle stays on the list of whom to call |
| `app.messages.per-shop`, `app.messages.per-new-shop` | `300`, `30` | The same for all that a shop sends, and for one in its first 14 days. A reminder of a paper or of work waits for the next day, if that is not too late |
| `app.messages.sms-per-shop`, `app.messages.sms-per-new-shop` | `100`, `10` | Parts of SMS that a shop may use in a month, on its calendar, and in its first 14 days together. Beyond it customers get an email if they agreed to that, and otherwise nothing |
| `app.messages.sms-per-day` | `1000` | The same for all shops in 24 hours. Beyond it customers get an email if they agreed to that. Otherwise a reminder of a paper or of work waits until there is room, if that is not too late, and about an appointment nothing is sent |
| `app.sms.connect-timeout`, `app.sms.timeout` | `5s`, `10s` | How long to wait for the provider of SMS, and for its whole answer. Without a connection the message is tried again, without an answer never |
| `app.messages.plan-cron` | `0 */15 * * * *` | When every shop is asked what its customers have to hear |
| `app.messages.send-cron` | `*/10 * * * * *` | When messages leave, up to a hundred at a time. One that the server has refused is tried again after 5 minutes, then after twice as long each time, for a day. One without an answer never is |
| `app.invitations.per-day` | `20` | Per shop |
| `app.email-changes.per-day` | `10` | Requests for another email address, per person |
| `app.request-keys.per-day` | `10000` | New `Idempotency-Key`s, per shop. Then 429 `RATE_LIMITED`, and a phone tries again later. A repeat is always answered |
| `app.request.max-body-size` | `64KB` | Larger requests are refused |
| `app.request.max-file-size` | `10MB` | The same for files, under `/uploads/`. nginx has both limits too |
| `app.clients.minimum` | `1.0.0` | The oldest version of the phone apps that is let in. An older one gets 426 `CLIENT_TOO_OLD`. As a variable: `APP_CLIENTS_MINIMUM` |
| `app.attachments.per-shop` | `5GB` | All files of a shop together, without deleted ones |
| `app.logo.max-size`, `app.logo.max-pixels` | `1MB`, `2000` | The logo that a shop sends, and each side of it. Stored is a PNG of at most 625 by 250 pixels that is drawn from it |
| `app.logo.open-timeout` | `3s` | A logo that cannot be opened in this time is refused |
| `app.documents.pdfs-at-once` | `4` | PDFs that are drawn at the same time, for all shops together |
| `app.documents.pdfs-per-shop` | `2` | How many of those one shop can have |
| `app.documents.exports-at-once`, `app.documents.exports-per-shop` | `12`, `3` | The same for CSV files, and for the export of a customer |
| `app.documents.longest-export` | `5m` | After this, a client that is still reading a CSV file is cut off |
| `app.documents.turn-timeout` | `5s` | How long the next one waits for its turn. Then 429 `RATE_LIMITED` |
| `app.documents.logo-timeout` | `2s` | After this, a PDF is made without the logo |
| `app.documents.max-logo-size` | `1MB` | A larger file in the storage is not opened |
| `app.offline.copies-at-once`, `app.offline.copies-per-shop` | `40`, `5` | Copies for phones that are read and sent at the same time, for all shops together and for one of them. A phone that has the newest one already is not counted |
| `app.offline.longest-copy`, `app.offline.turn-timeout` | `2m`, `5s` | After the first, a phone that is still reading is cut off. After the second, one that waits for its turn gets 429 `RATE_LIMITED` |
| `app.push.timeout` | `10s` | How long to wait for Apple or Google. A message is sent once and may get lost |
| `app.push.morning-cron` | `0 */5 * * * *` | When colleagues are looked for who have something today and have not heard of it. Only between 08:00 and 10:00 of their shop. `-` stops it |
| `app.push.apns.host`, `app.push.fcm.host` | the ones of Apple and Google | Another address, such as `https://api.sandbox.push.apple.com` for a build from Xcode |
| `app.storage.timeout`, `app.scanner-timeout` | `10s` each | Then an upload is refused. Together, and with five more for a logo, less than the 30 seconds that nginx waits |
| `app.scanner-port` | `3310` | Of clamd |
| `app.storage.address-lifetime` | `5m` | How long the address of a file works |
| `app.storage.unsaved-after` | `1h` | When a file is deleted whose upload broke off after it was stored |
| `app.storage.deleted-after` | `30d` | How long a deleted file stays in the storage. As long as the oldest backup, so that a restored database finds it |
| `app.storage.waiting-per-shop` | `10GB` | How much of a shop's deleted files may wait for that. Beyond it nobody there can upload, a logo neither |
| `app.storage.cleanup-cron` | `40 * * * * *` | When files are deleted from the storage, a hundred at a time. One that fails is tried again after ten minutes |
| `app.erasure.cron` | `0 30 0 * * *` | When shops that were closed 30 days ago are erased, and whatever a restored backup has brought back. Before the backup of the night, so that it no longer has them |
| `app.erasure.customers-per-day` | `5` | Customers that a shop can erase for good in 24 hours. Another customer who had one of the vehicles in the last 30 days counts too, and so does a vehicle that had no customer. Then 429 `RATE_LIMITED` |
| `app.rate-limits.account-requests-per-hour` | `10` | Registrations and password resets together, per IP address |
| `app.rate-limits.sign-ins-per-minute` | `20` | Per IP address |
| `app.rate-limits.refreshes-per-minute` | `60` | Per IP address |
| `app.rate-limits.links-per-minute` | `60` | Everything behind a link from an email or from a message to a customer, and pages behind a share link, per IP address |
| `app.rate-limits.documents-per-minute` | `20` | PDF, CSV and exports of a customer together, per signed-in user, or per IP address behind a share link |
| `app.admin.session-lifetime` | `1h` | How long a platform admin stays signed in. There is no renewal |
| `app.admin.sign-ins-per-minute`, `app.admin.requests-per-minute` | `5`, `600` | Of platform admins, per IP address and per admin |
| `app.rate-limits.other-per-minute` | `600` | Per signed-in user, or per IP address when nobody is signed in |
| `sentry.dsn` | none, so off | The address of a Sentry project. Each error with an exception is reported there: its type, the lines of code and the request's id, without any message |
| `sentry.environment`, `sentry.release` | none | Go with each report. Without the first, Sentry files it under `production` |
| `logging.structured.format.console` | none, so plain text | `logstash` writes one JSON object per line, with the request's id in `requestId`. The image sets it |
| `springdoc.api-docs.enabled`, `springdoc.swagger-ui.enabled` | `false` | The generated API document and Swagger UI. On in `local`, but never in the jar, which is built without them |

### Behind a proxy

Set `SERVER_FORWARDHEADERSSTRATEGY=native` if a proxy stands in front that overwrites `X-Forwarded-For`, as nginx does
here. The limits per IP address then count the address the proxy saw. By default the header is ignored, and everyone
behind the proxy would share one limit.

**Never set it without such a proxy.** The header is believed from any private address, and connections through Docker
have one. Anyone could then send a new address with each request, and no limit would stop them.

## Phone apps

The pages of the apps have an origin of their own, `capacitor://localhost` or `https://localhost`. `AppOriginFilter` lets
them read answers, never with a cookie, and runs before everything that can refuse a request: without its headers an app
sees "no connection" instead of a 413. Then `ClientVersionFilter` refuses an app that is too old (ADR 0020), and only then
the body and the session are looked at.

A request that a phone may send twice has an `Idempotency-Key`. `RequestKeys` writes it down first, in the transaction of
the work. A second request with it waits there, and is answered with the thing as it is now (ADR 0017).

## Emails

A request only writes down what was asked. A job finds out what it means, makes the link and sends the email. So no
answer tells whether an address has an account, and an email survives a mail server that is down (ADR 0012).

The texts are in `src/main/resources/emails`, one file for each email and language. The first line is the subject. A link
has its token after `#`, and exists only in the email: the database keeps a hash.

## Files

The body of an upload is the file itself. It waits in the temporary folder, under no name, until the request is over. So
twenty uploads at once need up to 200 MB there, which is memory in the image, and almost nothing of the heap.

What a file is, its first bytes say, and they have to agree with the content type. Then clamd looks at it, and only then
it is stored. An answer that names a file has a signed address, which opens that one file for five minutes. The name of
a file is only text: it is in no key, address, header or log.

Before a file is stored, its deletion is written down, and saving the row takes that back. So whatever breaks in between,
nothing is left behind (ADR 0008).

## Documents

PDFs are drawn for each request and never stored (ADR 0013). Their words are in `src/main/resources/texts`, the font next
to its licence in `src/main/resources/fonts`. A letter that the font does not have becomes `?`. The logo is opened by the
API and only its pixels go into the document, so nothing hidden in the file reaches a customer.

A share link opens the page `/s` of the web app, with its token after `#`. The database keeps a hash. The page and its
PDF are made from the same record, `ReportForStrangers`, which has no customer and no mechanic. A link that has been
stopped, for whatever reason, gets the answer of one that never existed.

A CSV file is read 500 rows at a time and sent at once, so it needs little memory whatever its size. Between two parts
there is no transaction and no database connection. `X-Accel-Buffering: no` tells nginx not to collect it. If something
fails in the middle, the connection is closed without the usual end, so that nobody takes half a file for all of it.

## Legal texts

Terms, privacy policy, processing agreement and cookies are in `src/main/resources/texts/legal`, and everybody gets them from
there (ADR 0031). A file is a small part of Markdown, and anything else in it stops the API. `{operator}` and its like come from
the settings, and a line that begins with `?sms`, `?apple`, `?google`, `?storage`, `?backups` or `?errors` is there only if the
server uses that. The log says at the start what is missing until the texts are no draft any more. `LegalFilesTest` knows the
fingerprint of each file: whoever changes one decides there whether it is a new version.

## Switches

A platform admin can switch five things off for everybody (ADR 0030). `FeatureSwitches` has them, and each is asked for in the
one place that knows the missing setting already. The newest row of `feature_changes` is the state, and no row means on.

## Messages to customers

`MessagePlanner` writes down what is due, and `MessageOutbox` hands out one message at a time, noted as possibly sent before
it leaves (ADR 0023). Which way it goes, by email or SMS, `Reach` decides at that moment, and nothing else does (ADR 0025).
The sentences are in `src/main/resources/texts`. An SMS has them without the marks on letters, because with a single one a
part has room for 70 characters instead of 160.

`SmsApi` knows what each answer of the provider means. Whatever is not a clear yes or no counts as no answer, and such a
message never leaves again, neither way.

## Messages to phones

A colleague hears of open work that somebody else gives them, and of an appointment of theirs that somebody else makes,
changes or cancels (`NewsForColleagues`). In the morning, between 08:00 and 10:00 on the clock of the shop, everyone hears
once that there is something today (`MorningJob`, ADR 0023). `users.morning_notice_on` is moved on before that is sent, so
two instances cannot both do it.

After the transaction, and in threads of its own, `Notifier` asks which phones of theirs belong to a session that is still
open, and hands each a sentence of ours and a path. A phone lies where customers can read it, so `PushMessage` has no field
for a name, a plate or a text (ADR 0019).

`push_devices` belongs to sessions. A trigger deletes the row when its session ends, so nothing has to be taken back. The
sentences are in `src/main/resources/texts`, next to those of the documents.

## The copy on a phone

`GET /offline-copy` has all that a phone keeps for places without a signal, always as a whole, so whoever was erased is
missing in the next one (ADR 0017). It is written like a CSV file, some rows at a time.

Its `ETag` is made in the database, of the id and the version of every row. A newest time would not do: a transaction that
began earlier can end later. **When the answer gets another field, count up `SHAPE` in `OfflineCopyReader`,** or phones keep
their old copy until something else changes.

## Health and metrics

Port 8081 answers these three without a sign-in, and refuses everything else. Only the containers next to the API
should reach it. On port 8080 they are refused.

| Address | What it says |
|---|---|
| `/actuator/health/liveness` | 200 while the application works, whatever happens to the database |
| `/actuator/health/readiness` | 200 if the database answers too, otherwise 503. That can take 5 seconds, because the check waits for a connection like any request |
| `/actuator/prometheus` | Requests by route, status and time, database connections, memory, logged errors, how long emails and messages wait. Never an id, a name or a plate |

## Tests

```bash
./mvnw test             # unit tests, no Docker needed
./mvnw verify           # adds integration tests on PostgreSQL in Docker, coverage and the format check
./mvnw spotless:apply   # formats the code
```

With `-Dit.forks=2` two integration tests run at once, each with a PostgreSQL of its own. It takes twice the memory.

One of the integration tests compares the running code with `openapi.yaml`. To run it alone and see every difference,
with what the contract says and what the code does:

```bash
./mvnw verify -Dit.test=ContractIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip
```

## Database changes

Flyway applies `src/main/resources/db/migration` when the application starts. A migration that is on `main` is never
edited: add the next one, and a script of the same name in `db/rollback` that undoes it. Rollback scripts are run by
hand, the newest first. They bring back the structure, not deleted data.
