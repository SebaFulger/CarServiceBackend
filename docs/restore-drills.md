# Restore drills

Each line is one run of `ci/drill.sh`: a copy from the bucket, decrypted with the private key, restored into an empty stack and
compared with what is in the file. `docs/runbook.md` says how and when. What a person does before it, such as a new server and
DNS, is not in these times.

| Day | Copy of | Size | Stack up | Decrypting | Restoring | In it | Newest job | Customers erased before it |
|---|---|---|---|---|---|---|---|---|
| 2027-01-01 | 20270101T230206Z | 501 MB | 16 s | 13 s | 123 s | 500 shops, 99998 vehicles, 999980 jobs | 2027-01-01 15:53:08.151175+00 | 1, none of them there |
| 2027-01-02 | 20270102T060745Z | 501 MB | 17 s | 12 s | 109 s | 500 shops, 99998 vehicles, 999980 jobs | 2027-01-02 15:53:08.151175+00 | 1, none of them there |

**2027-01-01:** the volume of the specification, made up by `load/volume.sql`. Not a real server: the database, the storage with the
bucket (versitygw) and the drill were containers on one Mac with other work next to them. The backup was elsewhere 61 seconds
after it was begun.

**2027-01-02:** the same again with the schema of migration 27, before the first release (API 2fe0e72).
