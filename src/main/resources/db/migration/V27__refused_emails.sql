-- Whether the mail server has said no to this very email while it waits, because of its address, its sender or its text. Anyone can
-- name an address that brings that about, so the email says nothing about the server any more.
ALTER TABLE outgoing_emails ADD COLUMN refused boolean NOT NULL DEFAULT false;

-- When the mail server has last taken an email about an account. In a row of its own, because the emails themselves are deleted as
-- soon as their links are used.
CREATE TABLE mail_server (
    only_row    boolean     NOT NULL DEFAULT true,
    accepted_at timestamptz,
    CONSTRAINT pk_mail_server PRIMARY KEY (only_row),
    CONSTRAINT ck_mail_server_only_row CHECK (only_row)
);
INSERT INTO mail_server DEFAULT VALUES;

-- Whether an address was refused before. Few are, and they are compared as they were used and not as mailboxes: a server can know
-- ion@ and refuse ion+service@.
CREATE INDEX ix_customer_messages_refused ON customer_messages (shop_id, recipient) WHERE reason = 'ADDRESS_REFUSED';
