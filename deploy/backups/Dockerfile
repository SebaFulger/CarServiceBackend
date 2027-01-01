# PostgreSQL's own image with the tools for copies elsewhere (ADR 0028). Two containers run it: one saves the database and
# encrypts, the other one sends. Their scripts come from the release, like all others.
FROM postgres:16.16-alpine@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93
# gosu changes the user of a container that starts as root. This one never does.
RUN apk upgrade --no-cache \
    && apk add --no-cache age curl \
    && rm /usr/local/bin/gosu
USER postgres
ENTRYPOINT []
CMD ["false"]
