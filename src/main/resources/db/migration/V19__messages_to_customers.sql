-- Which messages the customers of a shop get, if they have agreed to messages at all. Nothing, until an owner says so.
ALTER TABLE shop_settings
    ADD COLUMN notify_appointments boolean NOT NULL DEFAULT false,
    ADD COLUMN notify_inspection   boolean NOT NULL DEFAULT false,
    ADD COLUMN notify_insurance    boolean NOT NULL DEFAULT false,
    ADD COLUMN notify_road_tax     boolean NOT NULL DEFAULT false,
    ADD COLUMN notify_maintenance  boolean NOT NULL DEFAULT false,
    -- Set by restore.sh. Whatever is due then may have been sent after the backup, so it is noted and not sent.
    ADD COLUMN messages_held       boolean NOT NULL DEFAULT false;

-- When they used the link in a message to stop all of them. Gone once somebody notes a new consent.
ALTER TABLE customers ADD COLUMN messages_stopped_at timestamptz;

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_actor;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_actor
    CHECK (actor_kind IN ('USER', 'SYSTEM', 'PLATFORM_ADMIN', 'CUSTOMER') AND (actor_kind = 'USER') = (user_id IS NOT NULL));

-- One row for each thing that a customer was told, or should have been: the queue and the log in one. Never the text, which
-- follows from the kind. When a customer is erased the row stays without them, because it counts towards what was sent.
CREATE TABLE customer_messages (
    id           uuid        NOT NULL,
    shop_id      uuid        NOT NULL,
    customer_id  uuid,
    vehicle_id   uuid,
    kind         varchar(20) NOT NULL,
    -- The vehicle, the type of work or the appointment that it is about. Not a foreign key: it may be gone.
    subject_id   uuid,
    -- Which time this is, such as the day a paper expires with the days before it. See uq_customer_messages_occasion.
    occasion     varchar(40),
    -- The day it is about, for the list.
    about_on     date,
    channel      varchar(10) NOT NULL,
    -- As it was used. PHONE has none.
    recipient    varchar(254),
    status       varchar(10) NOT NULL,
    reason       varchar(20),
    due_at       timestamptz NOT NULL,
    -- After this it would only confuse, such as a reminder of an appointment that has begun.
    expires_at   timestamptz NOT NULL,
    attempts     integer     NOT NULL,
    -- Of an SMS, because each costs money.
    parts        smallint    NOT NULL,
    -- SHA-256 of the token in the link that stops all messages.
    link_hash    varchar(64),
    -- A colleague, for a call.
    created_by   uuid,
    created_at   timestamptz NOT NULL,
    sent_at      timestamptz,
    CONSTRAINT pk_customer_messages PRIMARY KEY (id),
    CONSTRAINT uq_customer_messages_shop_id UNIQUE (shop_id, id),
    -- Never twice, whoever plans it and however often.
    CONSTRAINT uq_customer_messages_occasion UNIQUE (shop_id, customer_id, vehicle_id, kind, subject_id, occasion),
    CONSTRAINT uq_customer_messages_link UNIQUE (link_hash),
    CONSTRAINT fk_customer_messages_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE,
    -- erase_customer() empties the rows first. Whatever forgets that deletes them, which is the safe side.
    CONSTRAINT fk_customer_messages_customer FOREIGN KEY (shop_id, customer_id)
        REFERENCES customers (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_customer_messages_user FOREIGN KEY (shop_id, created_by) REFERENCES users (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_customer_messages_kind CHECK (kind IN
        ('INSPECTION', 'INSURANCE', 'ROAD_TAX', 'MAINTENANCE', 'APPOINTMENT', 'APPOINTMENT_REMINDER')),
    CONSTRAINT ck_customer_messages_channel CHECK (channel IN ('PHONE', 'SMS', 'EMAIL')),
    CONSTRAINT ck_customer_messages_status CHECK (status IN ('WAITING', 'UNKNOWN', 'SENT', 'FAILED', 'SKIPPED')),
    -- Either all of it is there, or nothing that leads to a person.
    CONSTRAINT ck_customer_messages_erased CHECK (
        num_nonnulls(customer_id, vehicle_id, subject_id, occasion, about_on) = 5
        OR num_nonnulls(customer_id, vehicle_id, subject_id, occasion, about_on, recipient, link_hash, created_by) = 0)
);
-- What to send next, in all shops.
CREATE INDEX ix_customer_messages_due ON customer_messages (due_at) WHERE status = 'WAITING';
-- The log of a customer, and erasing one.
CREATE INDEX ix_customer_messages_customer ON customer_messages (shop_id, customer_id, created_at DESC, id DESC);
-- Was the owner of this vehicle told? Asked for each vehicle on the list of what is due.
CREATE INDEX ix_customer_messages_vehicle ON customer_messages (shop_id, vehicle_id);
-- How many a shop has sent this month and today, and what is old enough to go.
CREATE INDEX ix_customer_messages_created ON customer_messages (shop_id, created_at);
-- How many SMS all shops have sent today.
CREATE INDEX ix_customer_messages_sms ON customer_messages (created_at) WHERE channel = 'SMS';
-- At most one that waits for each appointment. It says what is true when it leaves.
CREATE UNIQUE INDEX uq_customer_messages_appointment ON customer_messages (shop_id, subject_id)
    WHERE status = 'WAITING' AND kind = 'APPOINTMENT';

-- The one from V11 with three statements more, marked below.
CREATE OR REPLACE FUNCTION erase_customer(p_shop uuid, p_customer uuid, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    cars uuid[];
    work uuid[];
BEGIN
    -- Not FOR UPDATE: a job that is being saved holds its vehicle and still needs the key of the customer, and the two
    -- would wait for each other.
    PERFORM FROM customers WHERE shop_id = p_shop AND id = p_customer FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RETURN;
    END IF;
    PERFORM set_config('carservice.erasing', 'on', true);
    SELECT coalesce(array_agg(id), '{}') INTO cars FROM (
        SELECT id FROM vehicles WHERE shop_id = p_shop AND customer_id = p_customer ORDER BY id FOR UPDATE) locked;
    -- New in V19. Everybody locks a job, then its appointment, then the messages about it. Here the messages come first and
    -- the other two go at the end, so without these locks an erasure and somebody else could wait for each other. For a car
    -- that they have sold, the lock on the vehicle does not prevent that.
    PERFORM FROM service_records
        WHERE shop_id = p_shop AND (customer_id = p_customer OR vehicle_id = ANY (cars)) ORDER BY id FOR UPDATE;
    PERFORM FROM appointments
        WHERE shop_id = p_shop AND (customer_id = p_customer OR vehicle_id = ANY (cars)) ORDER BY id FOR UPDATE;
    SELECT coalesce(array_agg(id), '{}') INTO work FROM service_records
        WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    INSERT INTO stored_object_deletions (object_key, due_at, shop_id, vehicle_id, size_bytes)
        SELECT shop_id || '/' || id, p_now, shop_id, vehicle_id, size_bytes
        FROM attachments WHERE shop_id = p_shop AND vehicle_id = ANY (cars)
        ON CONFLICT (object_key) DO UPDATE SET due_at = excluded.due_at;
    -- Files that were deleted before, and would otherwise wait for the rest of their 30 days.
    UPDATE stored_object_deletions SET due_at = p_now
        WHERE shop_id = p_shop AND vehicle_id = ANY (cars) AND due_at > p_now;
    UPDATE audit_log SET reason = NULL
        WHERE shop_id = p_shop AND reason IS NOT NULL AND subject = ANY (cars || work || p_customer);
    -- New in V19. What waits must not be sent any more, and what was sent stays as a number.
    UPDATE customer_messages
       SET status = CASE status WHEN 'WAITING' THEN 'SKIPPED' ELSE status END,
           customer_id = NULL, vehicle_id = NULL, subject_id = NULL, occasion = NULL, about_on = NULL,
           recipient = NULL, link_hash = NULL, created_by = NULL
     WHERE shop_id = p_shop AND customer_id = p_customer;
    DELETE FROM share_links WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM attachments WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM service_records WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM vehicles WHERE shop_id = p_shop AND id = ANY (cars);
    DELETE FROM customers WHERE shop_id = p_shop AND id = p_customer;
    INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (p_customer, 'CUSTOMER', p_shop, p_now)
        ON CONFLICT DO NOTHING;
    PERFORM set_config('carservice.erasing', 'off', true);
END $$;

-- Whoever pays for the SMS has to see who sends them.
CREATE OR REPLACE VIEW shop_usage AS
SELECT shop.id, shop.name, shop.status, shop.closed_at, shop.created_at, shop.version,
       (SELECT count(*) FROM users WHERE shop_id = shop.id AND deleted_at IS NULL) AS users,
       (SELECT count(*) FROM customers WHERE shop_id = shop.id) AS customers,
       (SELECT count(*) FROM vehicles WHERE shop_id = shop.id AND deleted_at IS NULL) AS vehicles,
       (SELECT count(*) FROM service_records WHERE shop_id = shop.id AND deleted_at IS NULL) AS service_records,
       (SELECT coalesce(sum(size_bytes), 0) FROM attachments WHERE shop_id = shop.id) AS stored_bytes,
       (SELECT max(created_at) FROM user_sessions WHERE shop_id = shop.id) AS last_sign_in_at,
       (SELECT coalesce(sum(parts), 0) FROM customer_messages
         WHERE shop_id = shop.id AND created_at > now() - interval '30 days') AS sms_last_30_days
FROM shops shop;
