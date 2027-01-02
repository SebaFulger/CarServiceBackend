-- The volume of the specification: 500 shops, 100,000 vehicles and 1,000,000 jobs over five years, and one shop that has a
-- tenth of all of it. With lines of work, the log, appointments, rules, messages and files as they come with that. run.sh
-- loads it into an empty database that the API has migrated. VolumeIT does the same with a small one, so that a migration
-- that does not fit changes this file too.
--   psql --set shops=5 --set cars=100 --file volume.sql
--
-- People sign in as p1@s1.load.test: p1 is the owner of each shop, the other four are mechanics. The large shop is s1 and
-- has 50 people, p1 to p3 owners and p4 to p8 with the role READ_ONLY. The password is the one of the demo shops.
--
-- Rows are written in the order in which real ones would have been, one shop after the other on the same page, and have
-- ids that grow with the time. Sorted by shop, a list would find its rows side by side and be faster than in real life.
-- **Never into the database of a real site:** the password of all these people is public. So it stops if anybody is there.
\set ON_ERROR_STOP on
DO $$ BEGIN
    IF EXISTS (SELECT FROM shops) OR EXISTS (SELECT FROM platform_admins) THEN
        RAISE EXCEPTION 'This database is in use: it has a shop or an admin. volume.sql is only for an empty one.';
    END IF;
END $$;
\if :{?shops}
\else
  \set shops 500
\endif
\if :{?cars}
\else
  \set cars 100000
\endif
SET synchronous_commit = off;
SET work_mem = '128MB';
SET maintenance_work_mem = '256MB';
SET client_min_messages = warning;
SELECT setseed(0.42) \g /dev/null

-- Like the ids that the API makes: version 7, from the time.
CREATE FUNCTION pg_temp.id_of(at timestamptz) RETURNS uuid LANGUAGE sql VOLATILE AS $$
    SELECT encode(set_bit(set_bit(overlay(uuid_send(gen_random_uuid())
        PLACING substring(int8send((extract(epoch FROM at) * 1000)::bigint) FROM 3) FROM 1 FOR 6), 52, 1), 53, 1), 'hex')::uuid
$$;
CREATE FUNCTION pg_temp.one_of(words text[], n bigint) RETURNS text LANGUAGE sql IMMUTABLE AS $$
    SELECT words[1 + abs(n) % cardinality(words)]
$$;
-- Of the line at a place of a job. The total has to be their sum.
CREATE FUNCTION pg_temp.price(job bigint, place integer) RETURNS numeric LANGUAGE sql IMMUTABLE AS $$
    SELECT (2000 + (job * 7919 + place * 104729) % 40000) / 100.0
$$;
-- Ten jobs for each car, of which the large shop has a tenth.
CREATE TEMP TABLE s AS
SELECT i AS nr, pg_temp.id_of(now() - interval '5 years') AS id,
       CASE WHEN i = 1 THEN 50 ELSE 5 END AS people,
       CASE WHEN i = 1 THEN :cars / 10 ELSE :cars * 9 / 10 / (:shops - 1) + (i <= 1 + :cars * 9 / 10 % (:shops - 1))::int END AS cars
  FROM generate_series(1, :shops) i;

INSERT INTO shops (id, name, currency, time_zone, status, language, version, created_at, updated_at)
SELECT id, 'Atelier ' || nr, 'RON', 'Europe/Bucharest', 'ACTIVE', 'RO', 0, now() - interval '5 years', now() FROM s;
INSERT INTO shop_settings (id, shop_id, notify_appointments, notify_inspection, notify_insurance, notify_road_tax,
    notify_maintenance, version, created_at, updated_at)
SELECT gen_random_uuid(), id, true, true, true, true, true, 0, now(), now() FROM s;
INSERT INTO opening_hours (id, shop_id, weekday, opens, closes)
SELECT gen_random_uuid(), id, day, '08:00', '17:00' FROM s, generate_series(1, 5) day;
INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
SELECT pg_temp.id_of(now() - interval '5 years'), s.id, 'p' || n || '@s' || s.nr || '.load.test',
       pg_temp.one_of('{Ana,Bogdan,Călin,Dana,Emil,Florin,Gabriela,Horia,Ioana,Mihai}', n + s.nr) || ' '
           || pg_temp.one_of('{Popescu,Ionescu,Dumitru,Stan,Rusu,Munteanu,Șerban}', n * 3 + s.nr),
       '{bcrypt}$2a$10$x5A8k/Et.wDn4KEyodK/Huqe26ivzrzurZUVgwN7KVyNCaGjEowfq',
       CASE WHEN n = 1 OR s.nr = 1 AND n <= 3 THEN 'OWNER' WHEN s.nr = 1 AND n <= 8 THEN 'READ_ONLY' ELSE 'MECHANIC' END,
       true, 0, now() - interval '5 years', now()
  FROM s, generate_series(1, people) n;
INSERT INTO terms_acceptances (id, shop_id, user_id, version, accepted_at)
SELECT gen_random_uuid(), shop_id, id, '2027-01-02', now() FROM users WHERE email LIKE 'p1@%';
CREATE TEMP TABLE u AS
SELECT users.id, shop_id, role, row_number() OVER (PARTITION BY shop_id ORDER BY users.id) AS n,
       count(*) OVER (PARTITION BY shop_id) AS people
  FROM users JOIN s ON s.id = shop_id WHERE role <> 'READ_ONLY';
ANALYZE u;

INSERT INTO job_templates (id, shop_id, name, description, interval_km, interval_months, version, created_at, updated_at)
SELECT pg_temp.id_of(now() - interval '5 years'), s.id, name, name || ', verificat nivelul lichidelor', km, months, 0, now(), now()
  FROM s, (VALUES ('Schimb ulei și filtre', 10000, 12), ('Plăcuțe de frână', 30000, 24), ('Distribuție', 90000, 60),
                  ('Lichid de frână', NULL, 24), ('Aer condiționat', NULL, 12), ('Ambreiaj', NULL, NULL),
                  ('Geometrie roți', NULL, NULL), ('Diagnoză', NULL, NULL)) AS type (name, km, months);
CREATE TEMP TABLE t AS
SELECT id, shop_id, interval_km, interval_months, row_number() OVER (PARTITION BY shop_id ORDER BY interval_km, interval_months, name) AS n
  FROM job_templates;
INSERT INTO job_template_lines (id, shop_id, job_template_id, position, kind, description, quantity, unit_price)
SELECT gen_random_uuid(), shop_id, id, place, CASE place WHEN 0 THEN 'LABOR' ELSE 'PART' END, 'Poziția ' || place, 1, 50 + place
  FROM t, generate_series(0, 2) place;

CREATE TEMP TABLE c AS
SELECT s.id AS shop_id, s.nr, n, now() - random() * interval '1800 days' AS at, NULL::uuid AS id FROM s, generate_series(1, cars * 2 / 3) n;
UPDATE c SET id = pg_temp.id_of(at);
INSERT INTO customers (id, shop_id, name, phone, email, sms_consent_at, email_consent_at, version, created_at, updated_at)
SELECT id, shop_id,
       pg_temp.one_of('{Andrei,Maria,Ștefan,Elena,Ion,Cristina,Vasile,Ioana,Gheorghe,Alexandra,Radu,Simona,Dan,Mihaela,Paul,Raluca}', n) || ' '
           || pg_temp.one_of('{Popa,Popescu,Ionescu,Radu,Dumitrescu,Stoica,Gheorghe,Matei,Ciobanu,Rusu,Marin,Tudor,Dobre,Barbu,Nistor,Florea,Moldovan,Țurcanu,Băciucu}', n / 16)
           || CASE WHEN n % 20 = 0 THEN ' SRL' ELSE '' END,
       '07' || lpad(((n::bigint * 7368787 + nr) % 100000000)::text, 8, '0'), CASE WHEN n % 3 > 0 THEN 'c' || n || '@k' || nr || '.load.test' END,
       CASE WHEN n % 4 = 0 THEN at END, CASE WHEN n % 3 > 0 AND n % 2 = 0 THEN at END, 0, at, at
  FROM c ORDER BY at;
CREATE UNIQUE INDEX ON c (shop_id, n);
ANALYZE c;

-- Two customers in three have one car, the others have more.
CREATE TEMP TABLE v AS
SELECT s.id AS shop_id, s.nr, car AS n, c.id AS customer_id, now() - random() * interval '1800 days' AS at, NULL::uuid AS id,
       20000 + (car * 7919) % 200000 AS km
  FROM s CROSS JOIN LATERAL generate_series(1, cars) car
  JOIN c ON c.shop_id = s.id AND c.n = 1 + car % greatest(s.cars * 2 / 3, 1);
UPDATE v SET id = pg_temp.id_of(at);
INSERT INTO vehicles (id, shop_id, license_plate, vin, brand, model, year, fuel, colour, customer_id, mileage_km,
    inspection_expires_on, insurance_expires_on, road_tax_expires_on, version, created_at, updated_at)
SELECT id, shop_id,
       pg_temp.one_of('{B,CJ,TM,IS,BV,CT,SB,PH}', n) || lpad((n % 1000)::text, 3, '0')
           || chr(65 + n / 1000 % 26) || chr(65 + (n * 7 + nr) % 26) || chr(65 + n / 26000 % 26),
       'UU1' || upper(substr(md5(nr || '/' || n), 1, 14)),
       pg_temp.one_of('{Dacia,Dacia,Dacia,Volkswagen,Volkswagen,Ford,Opel,Skoda,Renault,BMW,Audi,Mercedes-Benz,Toyota,Hyundai}', n / 3),
       pg_temp.one_of('{Logan,Sandero,Duster,Golf,Passat,Focus,Astra,Octavia,Megane,Seria 3,A4,C 200,Corolla,Tucson}', n / 3),
       2000 + n % 25, pg_temp.one_of('{PETROL,DIESEL,LPG}', n), pg_temp.one_of('{alb,negru,gri,albastru,roșu}', n), customer_id, km + 80000,
       current_date + (random() * 760 - 30)::int, current_date + (random() * 400 - 30)::int,
       CASE WHEN n % 2 = 0 THEN current_date + (random() * 400 - 30)::int END, 0, at, at
  FROM v ORDER BY at;
ANALYZE v;

-- Of the last two weeks a third is not finished.
CREATE TEMP TABLE j AS
SELECT row_number() OVER (ORDER BY days DESC, random()) AS nr, v.shop_id, v.id AS vehicle_id, v.customer_id, u.id AS mechanic_id,
       current_date - days AS day, v.km + (1825 - days) * 43 AS km, 1 + (v.n + k) % 5 AS lines,
       current_date - days + time '08:00' + random() * interval '9 hours' AS at, NULL::uuid AS id,
       CASE WHEN days < 14 AND random() < 0.3 THEN 'IN_PROGRESS' WHEN days < 14 AND random() < 0.05 THEN 'DRAFT'
            WHEN random() < 0.4 THEN 'INVOICED' ELSE 'DONE' END AS status
  FROM v CROSS JOIN LATERAL (SELECT k, (random() * 1824)::int AS days FROM generate_series(1, 10) k WHERE v.n > 0) AS work
  JOIN u ON u.shop_id = v.shop_id AND u.n = 1 + (v.n + k) % u.people;
UPDATE j SET id = pg_temp.id_of(at);
INSERT INTO service_records (id, shop_id, vehicle_id, customer_id, mechanic_id, service_date, mileage_km, description, total,
    status, version, created_at, updated_at)
SELECT id, shop_id, vehicle_id, customer_id, mechanic_id, day, km,
       pg_temp.one_of('{Schimb ulei și filtre,Înlocuit plăcuțe de frână față,Înlocuit kit distribuție și pompă de apă,Diagnoză motor; martor aprins,Reparat ambreiaj,Geometrie roți,Încărcat aer condiționat,Înlocuit amortizoare spate,Schimbat baterie,Înlocuit bujii și fișe,Reparat instalație electrică,Schimb anvelope}', nr)
           || pg_temp.one_of('{"",", verificat nivelul lichidelor","; clientul revine pentru frâne luna viitoare",", piesele aduse de client"}', nr / 12),
       (SELECT sum(pg_temp.price(j.nr, place)) FROM generate_series(1, lines) place), status, 1, at, at
  FROM j ORDER BY nr;
ANALYZE j;
INSERT INTO work_lines (id, shop_id, service_record_id, position, kind, description, quantity, unit_price)
SELECT pg_temp.id_of(at), shop_id, id, place - 1, CASE place WHEN 1 THEN 'LABOR' ELSE 'PART' END,
       pg_temp.one_of('{Manoperă,Ulei 5W30,Filtru de ulei,Filtru de aer,Garnitură}', place - 1), 1, pg_temp.price(nr, place)
  FROM j CROSS JOIN LATERAL generate_series(1, lines) place ORDER BY nr, place;
INSERT INTO work_types (id, shop_id, vehicle_id, job_template_id, service_record_id, done_on, done_km)
SELECT pg_temp.id_of(at), j.shop_id, vehicle_id, t.id, j.id, CASE WHEN status IN ('DONE', 'INVOICED') THEN day END,
       CASE WHEN status IN ('DONE', 'INVOICED') THEN km END
  FROM j JOIN t ON t.shop_id = j.shop_id AND t.n = 1 + j.nr % 10 ORDER BY j.nr;
INSERT INTO maintenance_rules (id, shop_id, vehicle_id, job_template_id, interval_km, interval_months, own_interval, last_done_on,
    last_done_km, estimated_on, version, created_at, updated_at)
SELECT gen_random_uuid(), v.shop_id, v.id, t.id, t.interval_km, t.interval_months, false,
       current_date - (random() * 30 * t.interval_months)::int, v.km + 40000,
       CASE WHEN t.interval_km IS NOT NULL THEN current_date + (random() * 700 - 20)::int END, 0, now(), now()
  FROM v JOIN t ON t.shop_id = v.shop_id AND t.n <= 2;

-- What the log says about it: every job when it began and half of them when they ended, every car and every customer.
INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, user_id, action, subject_type, subject, changes)
SELECT pg_temp.id_of(at), shop_id, at, 'USER', person, action, subject_type, subject, changes FROM (
    SELECT shop_id, at, mechanic_id AS person, 'CREATED' AS action, 'SERVICE_RECORD' AS subject_type, id AS subject,
           jsonb_build_array(jsonb_build_object('field', 'serviceDate', 'after', day::text),
               jsonb_build_object('field', 'mileageKm', 'after', km::text), jsonb_build_object('field', 'description'),
               jsonb_build_object('field', 'status', 'after', 'IN_PROGRESS'),
               jsonb_build_object('field', 'lines', 'after', lines::text)) AS changes FROM j
    UNION ALL
    SELECT shop_id, at + interval '3 hours', mechanic_id, 'UPDATED', 'SERVICE_RECORD', id,
           jsonb_build_array(jsonb_build_object('field', 'status', 'before', 'IN_PROGRESS', 'after', status)) FROM j WHERE nr % 2 = 0
    UNION ALL
    SELECT v.shop_id, at, u.id, 'CREATED', 'VEHICLE', v.id, jsonb_build_array(jsonb_build_object('field', 'licensePlate'))
      FROM v JOIN u ON u.shop_id = v.shop_id AND u.n = 1
    UNION ALL
    SELECT c.shop_id, at, u.id, 'CREATED', 'CUSTOMER', c.id, jsonb_build_array(jsonb_build_object('field', 'name'))
      FROM c JOIN u ON u.shop_id = c.shop_id AND u.n = 1) AS entry
 ORDER BY at;

-- A photo for one job in five. The files themselves are nowhere, and nothing here opens them.
INSERT INTO attachments (id, shop_id, vehicle_id, service_record_id, kind, file_name, content_type, size_bytes, uploaded_by, created_at)
SELECT pg_temp.id_of(at), shop_id, vehicle_id, id, 'BEFORE', 'poza.jpg', 'image/jpeg', 200000, mechanic_id, at FROM j WHERE nr % 5 = 0 ORDER BY nr;
INSERT INTO share_links (id, shop_id, vehicle_id, service_record_id, token_hash, created_by, created_at, expires_at)
SELECT pg_temp.id_of(at), shop_id, vehicle_id, id, encode(sha256(nr::text::bytea), 'hex'), mechanic_id, at, at + interval '30 days'
  FROM j WHERE nr % 100 = 0 ORDER BY nr;

-- Two years of appointments and two months ahead, each colleague at most one a day: 50 a day in the large shop, one or two
-- in the others. A mechanic can have only one at a time, so each has an hour of his own.
INSERT INTO appointments (id, shop_id, kind, status, mechanic_id, vehicle_id, customer_id, starts_at, ends_at, version, created_at, updated_at)
SELECT pg_temp.id_of(day - interval '7 days'), u.shop_id, 'VISIT', CASE WHEN day < current_date THEN 'DONE' ELSE 'CONFIRMED' END, u.id,
       v.id, v.customer_id, day + make_interval(hours => 8 + u.n::int % 8), day + make_interval(hours => 9 + u.n::int % 8), 0,
       day - interval '7 days', day - interval '7 days'
  FROM generate_series(current_date - 600, current_date + 60, interval '1 day') day
  JOIN u ON u.people > 5 OR (u.n + extract(doy FROM day)::int) % 4 = 0
  JOIN s ON s.id = u.shop_id JOIN v ON v.shop_id = u.shop_id AND v.n = 1 + (extract(epoch FROM day)::bigint / 86400 * 7 + u.n) % s.cars
 WHERE extract(isodow FROM day) < 6
 ORDER BY day;

-- Two years of messages about papers and work, each to those who have agreed to emails, and calls about one car in ten. The
-- occasions are those of the planning, so that it finds only what is new today.
INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on, channel, recipient, status,
    due_at, expires_at, attempts, parts, link_hash, created_at, sent_at)
SELECT pg_temp.id_of(at), shop_id, customer_id, vehicle_id, kind, subject, occasion, about_on, 'EMAIL', email, 'SENT', at, about_on + 1, 1, 0,
       encode(sha256(uuid_send(gen_random_uuid())), 'hex'), at, at FROM (
    SELECT v.shop_id, c.id AS customer_id, v.id AS vehicle_id, paper.kind, v.id AS subject, c.email, paper_day.day::date AS about_on,
           paper_day.day::date || '/' || ahead AS occasion, paper_day.day - make_interval(days => ahead) + interval '9 hours' AS at
      FROM vehicles v JOIN customers c ON c.id = v.customer_id AND c.email_consent_at IS NOT NULL
     CROSS JOIN LATERAL (VALUES ('INSPECTION', inspection_expires_on, 24), ('INSURANCE', insurance_expires_on, 12),
                                ('ROAD_TAX', road_tax_expires_on, 12)) AS paper (kind, expires_on, months)
     CROSS JOIN LATERAL (SELECT expires_on - make_interval(months => n * months) AS day FROM generate_series(0, 2) n) AS paper_day
     CROSS JOIN (VALUES (30), (7)) AS early (ahead)
    UNION ALL
    SELECT r.shop_id, c.id, v.id, 'MAINTENANCE', r.job_template_id, c.email, r.due_on, r.last_done_on::text, r.due_on - interval '14 days' + interval '9 hours'
      FROM maintenance_rules r JOIN vehicles v ON v.id = r.vehicle_id JOIN customers c ON c.id = v.customer_id AND c.email_consent_at IS NOT NULL
    ) AS told
 WHERE at BETWEEN now() - interval '2 years' AND now()
 ORDER BY at;
INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on, channel, status, due_at, expires_at,
    attempts, parts, created_by, created_at, sent_at)
SELECT gen_random_uuid(), v.shop_id, v.customer_id, v.id, 'INSURANCE', v.id, insurance_expires_on || '/PHONE', insurance_expires_on, 'PHONE', 'SENT',
       now() - interval '3 days', now(), 0, 0, u.id, now() - interval '3 days', now() - interval '3 days'
  FROM vehicles v JOIN v AS made ON made.id = v.id JOIN u ON u.shop_id = v.shop_id AND u.n = 1
 WHERE made.n % 10 = 0 AND insurance_expires_on BETWEEN current_date - 60 AND current_date + 30;
-- It warns about tables of the system, which belong to somebody else.
SET client_min_messages = error;
VACUUM (ANALYZE);

SELECT relname AS table, n_live_tup AS rows, pg_size_pretty(pg_total_relation_size(relid)) AS size
  FROM pg_stat_user_tables WHERE schemaname = 'public' AND n_live_tup > 1000 ORDER BY 2 DESC;
SELECT pg_size_pretty(pg_database_size(current_database())) AS database;
