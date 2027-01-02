-- Demo data for the local profile: two shops, one colleague per role in each. Nothing here is a real person,
-- company or car. Running it again adds what is missing and leaves everything else alone.
-- Every account signs in with the password in README.md.

INSERT INTO shops (id, name, tax_id, phone, address, city, currency, labour_rate, time_zone, status, version, created_at,
                   updated_at)
VALUES
    ('01930000-0000-7000-8000-000000000001', 'Atelier Nord', 'RO12345678', '0700 000 100', 'Strada Fabricii 12',
     'Cluj-Napoca', 'RON', 180, 'Europe/Bucharest', 'ACTIVE', 0, now() - interval '740 days', now() - interval '740 days'),
    ('01930000-0000-7000-8000-000000000002', 'Service Auto Sud', 'RO87654322', '0700 000 200', 'Calea Severinului 48',
     'Craiova', 'RON', 180, 'Europe/Bucharest', 'ACTIVE', 0, now() - interval '740 days', now() - interval '740 days')
ON CONFLICT DO NOTHING;

INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
SELECT person.id::uuid, person.shop_id::uuid, person.email, person.full_name,
       '{bcrypt}$2a$10$x5A8k/Et.wDn4KEyodK/Huqe26ivzrzurZUVgwN7KVyNCaGjEowfq',
       person.role, true, 0, now() - interval '740 days', now() - interval '740 days'
FROM (VALUES
    ('01930000-0000-7000-8000-000000000101', '01930000-0000-7000-8000-000000000001', 'owner@nord.test', 'Ștefan Moldovan', 'OWNER'),
    ('01930000-0000-7000-8000-000000000102', '01930000-0000-7000-8000-000000000001', 'mechanic@nord.test', 'Vlad Câmpean', 'MECHANIC'),
    ('01930000-0000-7000-8000-000000000103', '01930000-0000-7000-8000-000000000001', 'readonly@nord.test', 'Ioana Rusu', 'READ_ONLY'),
    ('01930000-0000-7000-8000-000000000201', '01930000-0000-7000-8000-000000000002', 'owner@sud.test', 'Mihai Țurcanu', 'OWNER'),
    ('01930000-0000-7000-8000-000000000202', '01930000-0000-7000-8000-000000000002', 'mechanic@sud.test', 'Gabriel Îngeraș', 'MECHANIC'),
    ('01930000-0000-7000-8000-000000000203', '01930000-0000-7000-8000-000000000002', 'readonly@sud.test', 'Elena Drăghici', 'READ_ONLY')
) AS person (id, shop_id, email, full_name, role)
ON CONFLICT DO NOTHING;

-- Numbered like the cars below. On a database from before the customers, the migration has already made them.
INSERT INTO customers (id, shop_id, name, phone, email, address, notes, preferred_channel,
                       sms_consent_at, email_consent_at, marketing_consent_at, version, created_at, updated_at, archived_at)
SELECT ('01930000-0000-7000-a000-0000000' || person.shop || lpad(person.n::text, 4, '0'))::uuid,
       ('01930000-0000-7000-8000-00000000000' || person.shop)::uuid,
       person.name, person.phone, person.email, person.address, person.notes, person.channel,
       CASE WHEN person.consent LIKE '%S%' THEN day END,
       CASE WHEN person.consent LIKE '%E%' THEN day END,
       CASE WHEN person.consent LIKE '%M%' THEN day END,
       0, day, day,
       CASE WHEN person.archived THEN now() - interval '90 days' END
FROM (VALUES
    -- Consent: S for SMS, E for email, M for offers.
    (1, 1, 'Ștefan Țurcan', '0700 000 101', 'stefan.turcan@client.test', 'Strada Fântânele 21, ap. 14, Cluj-Napoca', NULL, 'SMS', 'SE', false),
    (1, 2, 'Ana Pop', '0700 000 102', 'ana.pop@client.test', 'Strada Horea 5, Cluj-Napoca', 'De sunat după ora 16, predă la școală', 'PHONE', 'SEM', false),
    (1, 3, 'Radu Chiș', '0700 000 103', NULL, NULL, NULL, 'PHONE', '', false),
    (1, 4, 'Cristina Bălan', '0700 000 104', 'cristina.balan@client.test', NULL, 'Vine din București de două ori pe an, vrea totul într-o zi', 'EMAIL', 'E', false),
    (1, 5, 'Transilvania Livrări SRL', '0700 000 105', 'flota@livrari.test', 'Bulevardul Muncii 18, Cluj-Napoca', 'Trei mașini. Factura pe firmă, persoana de contact este Dorin', 'EMAIL', 'E', false),
    (1, 6, 'Mariana Lupșa', '0700 000 106', NULL, 'Strada Principală 112, Florești', NULL, 'SMS', 'S', false),
    (1, 7, 'Dan Mureșan', '0700 000 107', 'dan.muresan@client.test', NULL, 'Aduce piesele lui. Îi spunem că nu dăm garanție pentru ele', 'PHONE', 'S', false),
    (1, 8, 'Ioan Făgădar', '0700 000 108', NULL, NULL, NULL, NULL, '', false),
    (1, 9, 'Raluca Șerban', '0700 000 109', 'raluca.serban@client.test', 'Strada Avram Iancu 40, Alba Iulia', NULL, 'EMAIL', 'SEM', false),
    (1, 10, 'Gabriela Oltean', '0700 000 110', NULL, NULL, NULL, 'SMS', 'S', false),
    (1, 11, 'Vasile Bârsan', '0700 000 111', NULL, 'Strada Victoriei 7, Baia Mare', NULL, 'PHONE', '', false),
    (1, 12, 'Sorin Înțelegătoru', '0700 000 112', 'sorin@client.test', NULL, NULL, 'SMS', 'SE', false),
    (1, 13, 'Elena Zamfir', '0700 000 113', NULL, 'Strada Lalelelor 3, Bistrița', NULL, NULL, 'S', false),
    (1, 14, 'Alexandru Vereș', NULL, NULL, NULL, 'Trece pe la atelier, nu a lăsat număr', NULL, '', false),
    (1, 15, 'Nicoleta Hădărean', '0700 000 114', 'nicoleta.hadarean@client.test', NULL, NULL, 'SMS', 'SEM', false),
    (1, 16, 'Attila Székely', '0700 000 115', NULL, 'Strada Libertății 55, Reghin', NULL, 'PHONE', 'S', false),
    (1, 17, 'Sebastian Crișan', '0700 000 116', NULL, NULL, NULL, 'SMS', 'S', false),
    (1, 18, 'Zoe Petrescu', '0700 000 117', 'zoe.petrescu@client.test', 'Strada Republicii 88, Cluj-Napoca', 'Mașină electrică: programare doar când este Vlad', 'EMAIL', 'E', false),
    (1, 19, 'Ion Văcariu', NULL, NULL, 'Sat Aghireșu 210', NULL, NULL, '', false),
    (1, 20, 'Călin Drăgan', '0700 000 118', NULL, NULL, NULL, 'SMS', 'S', false),
    (1, 21, 'Teodora Țîrlea', '0700 000 119', 'teodora.tirlea@client.test', NULL, NULL, 'EMAIL', 'SE', false),
    (1, 22, 'Markus Weiß', '+49 1555 0000123', 'markus.weiss@client.test', 'Lindenstraße 4, Regensburg', 'Vorbește germană și engleză', 'EMAIL', 'E', false),
    (1, 23, 'Violeta Bîrlea', '0700 000 120', NULL, 'Strada Observatorului 9, Cluj-Napoca', NULL, 'PHONE', 'S', false),
    (1, 24, 'Horia Petrescu', '0700 000 121', NULL, NULL, 'A vândut mașina în familie', 'PHONE', '', false),
    (1, 25, 'Rent Someș SRL', '0700 000 122', 'office@rentsomes.test', 'Calea Turzii 150, Cluj-Napoca', 'Nu mai au mașini', 'EMAIL', '', true),
    (2, 1, 'Matei Stoian', '0700 000 201', 'matei.stoian@client.test', 'Strada Brestei 30, Craiova', NULL, 'SMS', 'SE', false),
    (2, 2, 'Corina Văduva', '0700 000 202', NULL, NULL, NULL, 'SMS', 'S', false),
    (2, 3, 'Florin Tănase', '0700 000 203', NULL, 'Strada Unirii 12, Târgu Jiu', 'Plătește doar numerar', 'PHONE', '', false),
    (2, 4, 'Luminița Șandru', '0700 000 204', 'luminita.sandru@client.test', NULL, NULL, 'EMAIL', 'EM', false),
    (2, 5, 'Agro Oltenia SRL', '0700 000 205', 'contact@agrooltenia.test', 'Șoseaua Caracal 201, Craiova', 'Factura pe firmă', 'PHONE', 'E', false),
    (2, 6, 'Constantin Ștefănescu', '0700 000 206', NULL, NULL, NULL, 'SMS', 'S', false),
    (2, 7, 'Nicolae Sandu', '0700 000 207', NULL, 'Strada Știrbei Vodă 8, Râmnicu Vâlcea', NULL, NULL, '', false),
    (2, 8, '0700 000 208', '0700 000 208', NULL, NULL, 'De întrebat cum îl cheamă', 'PHONE', '', false)
) AS person (shop, n, name, phone, email, address, notes, channel, consent, archived)
CROSS JOIN LATERAL (SELECT now() - interval '735 days' + person.n * interval '3 hours' AS day) AS first_visit
WHERE NOT EXISTS (
    SELECT FROM customers known
    WHERE known.shop_id = ('01930000-0000-7000-8000-00000000000' || person.shop)::uuid AND known.name = person.name)
ON CONFLICT DO NOTHING;

-- In the last group of the id, the eighth digit is the shop and the rest numbers its cars. The mileage is that of the
-- last visit below. A few papers have run out, or will soon.
INSERT INTO vehicles (id, shop_id, license_plate, vin, brand, model, year, engine, fuel, colour, notes, customer_id,
                      mileage_km, inspection_expires_on, insurance_expires_on, road_tax_expires_on,
                      version, created_at, updated_at)
SELECT ('01930000-0000-7000-9000-0000000' || car.shop || lpad(car.n::text, 4, '0'))::uuid,
       ('01930000-0000-7000-8000-00000000000' || car.shop)::uuid,
       car.plate, car.vin, car.brand, car.model, car.year, car.engine, car.fuel, car.colour, car.notes,
       (SELECT id FROM customers owner
        WHERE owner.shop_id = ('01930000-0000-7000-8000-00000000000' || car.shop)::uuid AND owner.name = car.customer
        ORDER BY id LIMIT 1),
       35000 + car.n * 6150 + (720 - (car.n * 37) % 230) * 38,
       CASE WHEN car.year IS NOT NULL THEN current_date + (car.n * 53) % 380 - 60 END,
       CASE WHEN car.year IS NOT NULL THEN current_date + (car.n * 97) % 350 - 5 END,
       CASE WHEN car.n % 3 <> 0 THEN current_date + (car.n * 71) % 340 - 8 END,
       0, now() - interval '735 days' + car.n * interval '3 hours', now() - interval '735 days' + car.n * interval '3 hours'
FROM (VALUES
    (1, 1, 'CJ12STF', 'TMBJJ7NE8H0123456', 'Škoda', 'Octavia', 2017, '2.0 TDI 150 CP', 'DIESEL', 'gri', NULL, 'Ștefan Țurcan'),
    (1, 2, 'CJ87PNR', 'UU1KSD0A658123456', 'Dacia', 'Logan', 2018, '0.9 TCe 90 CP', 'PETROL', 'alb', NULL, 'Ana Pop'),
    (1, 3, 'CJ40WLD', 'WVWZZZ1KZAW123456', 'Volkswagen', 'Golf', 2010, '1.6 TDI 105 CP', 'DIESEL', 'negru', 'Pornește greu la rece', 'Radu Chiș'),
    (1, 4, 'B123KLM', 'WF0DXXGAKDCB12345', 'Ford', 'Focus', 2012, '1.6 TDCi 115 CP', 'DIESEL', 'albastru', NULL, 'Cristina Bălan'),
    (1, 5, 'BH09TRN', 'UU1HSDAG556123456', 'Dacia', 'Duster', 2016, '1.5 dCi 110 CP', 'DIESEL', 'alb', 'Are cârlig de remorcare', 'Transilvania Livrări SRL'),
    (1, 6, 'BH10TRN', 'UU1HSDAG556123457', 'Dacia', 'Duster', 2016, '1.5 dCi 110 CP', 'DIESEL', 'alb', NULL, 'Transilvania Livrări SRL'),
    (1, 7, 'CJ55MAR', 'VF1BZ1G0H51234567', 'Renault', 'Megane', 2014, '1.5 dCi 110 CP', 'DIESEL', 'bej', NULL, 'Mariana Lupșa'),
    (1, 8, 'SM21DAN', 'WBA3D31090F123456', 'BMW', '320d', 2013, '2.0 d 184 CP', 'DIESEL', 'negru', 'Prezoanele au cheie specială, este în torpedou', 'Dan Mureșan'),
    (1, 9, 'CJ03IOA', 'W0LPD6EC8E1123456', 'Opel', 'Astra', 2014, '1.4 Turbo 140 CP', 'LPG', 'argintiu', 'Instalație GPL, revizie separată', 'Ioan Făgădar'),
    (1, 10, 'AB77RSC', 'WAUZZZ8K9BA123456', 'Audi', 'A4', 2011, '2.0 TDI 143 CP', 'DIESEL', 'gri', NULL, 'Raluca Șerban'),
    (1, 11, 'CJ91GAB', 'KMHD381CBHU123456', 'Hyundai', 'i30', 2017, '1.4 MPI 100 CP', 'PETROL', 'roșu', NULL, 'Gabriela Oltean'),
    (1, 12, 'MM18VAS', 'VF3LCBHZWHS123456', 'Peugeot', '308', 2017, '1.6 BlueHDi 120 CP', 'DIESEL', 'alb', NULL, 'Vasile Bârsan'),
    (1, 13, 'CJ64LIV', NULL, 'Mercedes-Benz', 'Sprinter', 2015, '2.2 CDI 130 CP', 'DIESEL', 'alb', 'Încape doar pe rampa mare', 'Transilvania Livrări SRL'),
    (1, 14, 'CJ28TOY', 'SB1KZ3JE60E123456', 'Toyota', 'Corolla', 2020, '1.8 Hybrid 122 CP', 'HYBRID', 'albastru', NULL, 'Sorin Înțelegătoru'),
    (1, 15, 'BN14ELE', 'ZFA31200003123456', 'Fiat', '500', 2013, '1.2 69 CP', 'PETROL', 'crem', NULL, 'Elena Zamfir'),
    (1, 16, 'CJ70ALX', 'TMBEA25J2C3123456', 'Škoda', 'Fabia', 2012, '1.2 TSI 86 CP', 'PETROL', 'verde', NULL, 'Alexandru Vereș'),
    (1, 17, 'CJ36NIC', 'UU14SDMC5L6123456', 'Dacia', 'Sandero', 2020, '1.0 TCe 100 CP', 'LPG', 'portocaliu', NULL, 'Nicoleta Hădărean'),
    (1, 18, 'MS45VLK', 'WVWZZZ3CZGE123456', 'Volkswagen', 'Passat', 2016, '2.0 TDI 150 CP', 'DIESEL', 'gri', NULL, 'Attila Székely'),
    (1, 19, 'CJ02SEA', 'VSSZZZ5FZF6123456', 'SEAT', 'Leon', 2015, '1.4 TSI 125 CP', 'PETROL', 'roșu', NULL, 'Sebastian Crișan'),
    (1, 20, 'CJ19ZOE', 'VF1AG000X64123456', 'Renault', 'Zoe', 2021, 'R110, 52 kWh', 'ELECTRIC', 'albastru', 'Cablul de încărcare rămâne la client', 'Zoe Petrescu'),
    (1, 21, 'SJ33ION', NULL, 'Dacia', '1310', 1996, '1.4 62 CP', 'PETROL', 'roșu', 'Carburator reglat de noi, nu se umblă la el', 'Ion Văcariu'),
    (1, 22, 'CJ58KIA', 'U5YPC814ALL123456', 'Kia', 'Sportage', 2020, '1.6 CRDi 136 CP', 'DIESEL', 'negru', NULL, 'Călin Drăgan'),
    (1, 23, 'CJ81MZD', 'JMZKF4W7A00123456', 'Mazda', 'CX-5', 2019, '2.0 Skyactiv-G 165 CP', 'PETROL', 'roșu', NULL, 'Teodora Țîrlea'),
    (1, 24, 'CJ95RAR', NULL, 'Land Rover', 'Defender', NULL, NULL, NULL, NULL, NULL, NULL),
    (1, 25, 'M4X777', 'WDD2050031R123456', 'Mercedes-Benz', 'C 180', 2015, '1.6 156 CP', 'PETROL', 'argintiu', NULL, 'Markus Weiß'),
    (1, 26, 'CJ07VLV', 'YV1FW8482D1123456', 'Volvo', 'V60', 2013, '2.0 D4 163 CP', 'DIESEL', 'maro', NULL, 'Violeta Bîrlea'),
    (2, 1, 'DJ15MTS', 'UU1KSD0G654123456', 'Dacia', 'Logan', 2015, '1.2 16V 75 CP', 'LPG', 'alb', NULL, 'Matei Stoian'),
    (2, 2, 'DJ88CRV', 'SHSRE5870CU123456', 'Honda', 'CR-V', 2012, '2.0 i-VTEC 155 CP', 'PETROL', 'gri', NULL, 'Corina Văduva'),
    (2, 3, 'GJ20FLR', 'WF0AXXWPMAEK12345', 'Ford', 'Fiesta', 2014, '1.25 82 CP', 'PETROL', 'albastru', NULL, 'Florin Tănase'),
    (2, 4, 'OT61LMN', 'VF7SC8HZCDW123456', 'Citroën', 'C3', 2013, '1.4 HDi 68 CP', 'DIESEL', 'alb', NULL, 'Luminița Șandru'),
    (2, 5, 'DJ04AGR', NULL, 'Volkswagen', 'Transporter', 2011, '2.0 TDI 102 CP', 'DIESEL', 'alb', 'Mereu plină cu praf, filtrul de aer mai des', 'Agro Oltenia SRL'),
    (2, 6, 'DJ12STF', 'TMBJG7NE1F0123456', 'Škoda', 'Octavia', 2015, '1.6 TDI 110 CP', 'DIESEL', 'maro', NULL, 'Constantin Ștefănescu'),
    (2, 7, 'VL09NSN', 'SJNFAAJ11U1123456', 'Nissan', 'Qashqai', 2018, '1.2 DIG-T 115 CP', 'PETROL', 'negru', NULL, 'Nicolae Sandu'),
    (2, 8, 'DJ77OPL', 'W0L0XCF6864123456', 'Opel', 'Corsa', 2006, '1.0 60 CP', 'PETROL', 'galben', NULL, '0700 000 208')
) AS car (shop, n, plate, vin, brand, model, year, engine, fuel, colour, notes, customer)
ON CONFLICT DO NOTHING;

-- What the shops do every week. The names are those of the templates. At the end: after how many kilometres and months it
-- comes back.
CREATE TEMPORARY TABLE demo_jobs AS SELECT * FROM (VALUES
    (0, 'Schimb de ulei și filtru', 'Schimb de ulei și filtru, resetat intervalul de service', NULL, 10000, 12),
    (1, 'Revizie completă', 'Revizie completă: ulei, filtre de ulei, aer, polen și combustibil', NULL, NULL, NULL),
    (2, 'Plăcuțe de frână față', 'Înlocuit plăcuțele de frână față', '12 luni la piese', NULL, NULL),
    (3, 'Discuri și plăcuțe față', 'Înlocuit discurile și plăcuțele de frână față, probă pe drum', '12 luni la piese', NULL, NULL),
    (4, 'Distribuție cu pompă de apă', 'Înlocuit kitul de distribuție și pompa de apă', '24 de luni sau 40.000 km la kit și manoperă', 60000, 60),
    (5, 'Baterie', 'Înlocuit bateria, verificat alternatorul', '24 de luni la baterie', NULL, NULL),
    (6, 'Aer condiționat', 'Încărcat instalația de aer condiționat, verificat etanșeitatea', NULL, NULL, 24),
    (7, 'Bucșe și bielete față', 'Înlocuit bucșele de la brațele față și bieletele antiruliu', '12 luni la piese', NULL, NULL),
    (8, 'Echilibrare și geometrie', 'Echilibrat roțile și reglat geometria direcției', NULL, NULL, NULL),
    (9, 'Amortizoare față', 'Înlocuit amortizoarele față și flanșele', '12 luni la piese și manoperă', NULL, NULL),
    (10, 'Diagnoză și sondă lambda', 'Diagnoză: martor motor aprins, înlocuit sonda lambda', '12 luni la sondă', NULL, NULL),
    (11, 'Schimb de anvelope', 'Montat anvelopele de iarnă, verificat presiunea', NULL, NULL, 6)
) AS job (n, name, description, warranty_note, interval_km, interval_months);

-- An hour costs what the shop asks for one. In a template that price is left out, and so is one that depends on the car.
CREATE TEMPORARY TABLE demo_lines AS SELECT * FROM (VALUES
    (0, 0, 'LABOR', 'Schimb ulei', 0.5, 180.00, false),
    (0, 1, 'PART', 'Ulei motor 5W-30, litru', 4.5, 42.00, true),
    (0, 2, 'PART', 'Filtru de ulei', 1, 41.00, false),
    (1, 0, 'LABOR', 'Revizie', 1.5, 180.00, false),
    (1, 1, 'PART', 'Ulei motor 5W-30, litru', 4.5, 42.00, true),
    (1, 2, 'PART', 'Filtru de ulei', 1, 41.00, false),
    (1, 3, 'PART', 'Filtru de aer', 1, 62.00, false),
    (1, 4, 'PART', 'Filtru de polen', 1, 58.50, false),
    (1, 5, 'PART', 'Filtru de combustibil', 1, 160.00, false),
    (2, 0, 'LABOR', 'Înlocuire plăcuțe față', 0.8, 180.00, false),
    (2, 1, 'PART', 'Set plăcuțe de frână față', 1, 146.00, false),
    (3, 0, 'LABOR', 'Înlocuire discuri și plăcuțe față', 1.5, 180.00, false),
    (3, 1, 'PART', 'Disc de frână față', 2, 195.00, false),
    (3, 2, 'PART', 'Set plăcuțe de frână față', 1, 200.00, false),
    (4, 0, 'LABOR', 'Înlocuire distribuție', 4.5, 180.00, false),
    (4, 1, 'PART', 'Kit de distribuție', 1, 780.00, false),
    (4, 2, 'PART', 'Pompă de apă', 1, 290.50, false),
    (4, 3, 'PART', 'Antigel G12, litru', 5, 20.00, true),
    (5, 0, 'LABOR', 'Montaj și verificare încărcare', 0.4, 180.00, false),
    (5, 1, 'PART', 'Baterie 70 Ah', 1, 468.00, false),
    (6, 0, 'LABOR', 'Vidare, încărcare și probă de etanșeitate', 1, 180.00, false),
    (6, 1, 'PART', 'Agent frigorific R134a, kg', 0.5, 140.00, true),
    (7, 0, 'LABOR', 'Înlocuire bucșe și bielete', 1.75, 180.00, false),
    (7, 1, 'PART', 'Bucșă braț față', 2, 88.50, false),
    (7, 2, 'PART', 'Set bielete antiruliu', 1, 123.75, false),
    (8, 0, 'LABOR', 'Echilibrare roată', 4, 20.00, true),
    (8, 1, 'LABOR', 'Reglaj geometrie', 1, 150.00, true),
    (9, 0, 'LABOR', 'Înlocuire amortizoare față', 2.5, 180.00, false),
    (9, 1, 'PART', 'Amortizor față', 2, 320.00, false),
    (9, 2, 'PART', 'Flanșă amortizor', 2, 75.00, false),
    (10, 0, 'LABOR', 'Diagnoză computerizată', 1, 120.00, true),
    (10, 1, 'LABOR', 'Înlocuire sondă', 0.5, 180.00, false),
    (10, 2, 'PART', 'Sondă lambda', 1, 265.30, false),
    (11, 0, 'LABOR', 'Demontat, montat și echilibrat roată', 4, 40.00, true),
    (11, 1, 'PART', 'Valve și greutăți', 1, 20.00, true)
) AS line (job, position, kind, description, quantity, unit_price, same_for_every_car);

WITH added AS (
    INSERT INTO job_templates (id, shop_id, name, description, warranty_note, interval_km, interval_months, version,
                               created_at, updated_at)
    SELECT md5('demo-template-' || shop.id || '-' || job.n)::uuid, shop.id, job.name, job.description, job.warranty_note,
           job.interval_km, job.interval_months, 0, now() - interval '700 days', now() - interval '700 days'
    FROM shops shop CROSS JOIN demo_jobs job
    WHERE shop.id::text LIKE '01930000-0000-7000-8000-00000000000_'
    ON CONFLICT DO NOTHING
    RETURNING id, shop_id, name
)
INSERT INTO job_template_lines (id, shop_id, job_template_id, position, kind, description, quantity, unit_price)
SELECT md5('demo-template-line-' || added.id || '-' || line.position)::uuid, added.shop_id, added.id, line.position,
       line.kind, line.description, line.quantity, CASE WHEN line.same_for_every_car THEN line.unit_price END
FROM added JOIN demo_jobs job ON job.name = added.name JOIN demo_lines line ON line.job = job.n;

-- Three visits per car over the last two years. The mileage follows from the date, so it only ever goes up. The Zoe
-- changed hands after its first visit, which still names the owner of that time. In each shop the newest job is being
-- done and the one before waits for its parts. What is older than three months has been invoiced.
WITH visit AS (
    SELECT md5('demo-visit-' || vehicle.id || '-' || nth)::uuid AS id, vehicle.id AS vehicle_id, vehicle.shop_id,
           vehicle.license_plate, vehicle.customer_id, right(vehicle.id::text, 4)::integer AS n, nth,
           (right(vehicle.id::text, 4)::integer * 5 + nth * 3) % 12 AS job,
           (2 - nth) * 240 + (right(vehicle.id::text, 4)::integer * 37) % 230 AS days_ago
    FROM vehicles vehicle
    CROSS JOIN generate_series(0, 2) AS nth
    WHERE vehicle.id::text LIKE '01930000-0000-7000-9000-%'
), added AS (
    INSERT INTO service_records (id, shop_id, vehicle_id, customer_id, mechanic_id, service_date, mileage_km, description,
                                 status, warranty_note, total, version, created_at, updated_at)
    SELECT visit.id, visit.shop_id, visit.vehicle_id,
           CASE WHEN visit.license_plate = 'CJ19ZOE' AND visit.nth = 0
                THEN (SELECT id FROM customers former WHERE former.shop_id = visit.shop_id AND former.name = 'Horia Petrescu')
                ELSE visit.customer_id END,
           -- The owner (..101, ..201) takes every fifth job, the mechanic (..102, ..202) the others.
           format('01930000-0000-7000-8000-000000000%s0%s', right(visit.shop_id::text, 1),
                  CASE WHEN (visit.n + visit.nth) % 5 = 0 THEN 1 ELSE 2 END)::uuid,
           current_date - visit.days_ago,
           35000 + visit.n * 6150 + (720 - visit.days_ago) * 38,
           job.description,
           CASE WHEN rank() OVER (PARTITION BY visit.shop_id ORDER BY visit.days_ago, visit.id) = 1 THEN 'IN_PROGRESS'
                WHEN rank() OVER (PARTITION BY visit.shop_id ORDER BY visit.days_ago, visit.id) = 2 THEN 'DRAFT'
                WHEN visit.days_ago > 90 THEN 'INVOICED' ELSE 'DONE' END,
           job.warranty_note,
           (SELECT sum(round(quantity * unit_price, 2)) FROM demo_lines line WHERE line.job = visit.job),
           0, (current_date - visit.days_ago) + time '14:30', (current_date - visit.days_ago) + time '14:30'
    FROM visit JOIN demo_jobs job ON job.n = visit.job
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO work_lines (id, shop_id, service_record_id, position, kind, description, quantity, unit_price)
SELECT md5('demo-line-' || visit.id || '-' || line.position)::uuid, visit.shop_id, visit.id, line.position, line.kind,
       line.description, line.quantity, line.unit_price
FROM added JOIN visit USING (id) JOIN demo_lines line ON line.job = visit.job;

-- On a database from before the intervals, unless somebody has changed the template.
UPDATE job_templates template SET interval_km = job.interval_km, interval_months = job.interval_months
FROM demo_jobs job
WHERE template.id = md5('demo-template-' || template.shop_id || '-' || job.n)::uuid AND template.version = 0
  AND template.interval_km IS NULL AND template.interval_months IS NULL
  AND coalesce(job.interval_km, job.interval_months) IS NOT NULL;

-- Which types of work the visits were. A full service (1) is an oil change (0) too.
INSERT INTO work_types (id, shop_id, vehicle_id, job_template_id, service_record_id, done_on, done_km)
SELECT md5('demo-type-' || work.id || '-' || job.n)::uuid, work.shop_id, work.vehicle_id, template.id, work.id,
       CASE WHEN work.status IN ('DONE', 'INVOICED') THEN work.service_date END,
       CASE WHEN work.status IN ('DONE', 'INVOICED') THEN work.mileage_km END
FROM service_records work
JOIN demo_jobs done ON done.description = work.description
JOIN demo_jobs job ON job.n = done.n OR done.n = 1 AND job.n = 0
JOIN job_templates template ON template.shop_id = work.shop_id
     AND template.id = md5('demo-template-' || work.shop_id || '-' || job.n)::uuid AND template.deleted_at IS NULL
WHERE work.id IN (SELECT md5('demo-visit-' || work.vehicle_id || '-' || nth)::uuid FROM generate_series(0, 2) AS nth)
  AND work.deleted_at IS NULL
ON CONFLICT DO NOTHING;

-- What that means for each car. They all go 38 km a day, see above.
INSERT INTO maintenance_rules (id, shop_id, vehicle_id, job_template_id, interval_km, interval_months, own_interval,
                               last_done_on, last_done_km, estimated_on, version, created_at, updated_at)
SELECT DISTINCT ON (done.vehicle_id, template.id)
       md5('demo-rule-' || done.vehicle_id || '-' || template.id)::uuid, done.shop_id, done.vehicle_id, template.id,
       template.interval_km, template.interval_months, false, done.done_on, done.done_km,
       done.done_on + ceil(template.interval_km / 38.0)::integer, 0, now(), now()
FROM work_types done JOIN job_templates template ON template.shop_id = done.shop_id AND template.id = done.job_template_id
WHERE done.id IN (SELECT md5('demo-type-' || done.service_record_id || '-' || n)::uuid FROM demo_jobs)
  AND done.done_on IS NOT NULL AND coalesce(template.interval_km, template.interval_months) IS NOT NULL
ORDER BY done.vehicle_id, template.id, done.done_on DESC
ON CONFLICT DO NOTHING;

-- This week and the next one, counted from Monday. What was confirmed for a day that is over has been done. The second digit
-- of a colleague is their number above, and nobody has more than one car at a time.
INSERT INTO appointments (id, shop_id, kind, status, mechanic_id, vehicle_id, customer_id, contact_name, contact_phone,
                          notes, starts_at, ends_at, version, created_at, updated_at)
SELECT md5('demo-appointment-' || visit.shop || '-' || visit.day || '-' || visit.opens || '-' || visit.notes)::uuid,
       shop.id, visit.kind,
       CASE WHEN visit.kind = 'VISIT' AND visit.status = 'CONFIRMED' AND monday + visit.day < current_date THEN 'DONE'
            ELSE visit.status END,
       CASE WHEN visit.colleague IS NOT NULL
            THEN format('01930000-0000-7000-8000-000000000%s0%s', visit.shop, visit.colleague)::uuid END,
       car.id, car.customer_id, visit.name, visit.phone, visit.notes,
       (monday + visit.day + visit.opens) AT TIME ZONE shop.time_zone,
       (monday + visit.last_day + visit.closes) AT TIME ZONE shop.time_zone, 0, now(), now()
FROM (VALUES
    (1, 'VISIT', 'CONFIRMED', 2, 0, 0, time '08:00', time '10:00', 1, NULL, NULL, 'Schimb de ulei și filtru'),
    (1, 'VISIT', 'CONFIRMED', 2, 0, 0, time '10:00', time '11:30', 7, NULL, NULL, 'Bate în față pe drum denivelat'),
    (1, 'VISIT', 'CONFIRMED', 1, 1, 1, time '09:00', time '13:00', 10, NULL, NULL, 'Distribuție cu pompă de apă'),
    (1, 'VISIT', 'NO_SHOW', 2, 1, 1, time '14:00', time '15:00', 17, NULL, NULL, 'Verificare instalație GPL'),
    (1, 'VISIT', 'CONFIRMED', 2, 2, 2, time '08:30', time '10:00', 12, NULL, NULL, 'Plăcuțe de frână față'),
    (1, 'VISIT', 'CONFIRMED', 2, 3, 3, time '11:00', time '12:00', NULL, 'Ion Popescu', '0700 000 130', 'Zgomot la frânare'),
    (1, 'VISIT', 'REQUESTED', NULL, 3, 3, time '15:00', time '16:00', 22, NULL, NULL, 'Vrea să știe cât costă'),
    (1, 'VISIT', 'CONFIRMED', 2, 4, 4, time '09:00', time '11:00', 18, NULL, NULL, 'Revizie completă'),
    (1, 'VISIT', 'CANCELLED', 2, 4, 4, time '10:00', time '11:00', 14, NULL, NULL, 'Echilibrare și geometrie'),
    (1, 'VISIT', 'CONFIRMED', 2, 7, 7, time '08:00', time '09:30', 19, NULL, NULL, 'Schimb de ulei și filtru'),
    (1, 'VISIT', 'CONFIRMED', 1, 7, 7, time '08:00', time '12:00', 13, NULL, NULL, 'Amortizoare față'),
    (1, 'VISIT', 'CONFIRMED', NULL, 9, 9, time '10:00', time '11:00', 2, NULL, NULL, 'Aer condiționat'),
    (1, 'VISIT', 'REQUESTED', 2, 10, 10, time '13:00', time '14:00', NULL, 'Doamna cu Clio albastru', '0700 000 131', 'Bec ars la bord'),
    (1, 'TIME_OFF', 'CONFIRMED', 2, 8, 10, time '00:00', time '00:00', NULL, NULL, NULL, 'Concediu'),
    (2, 'VISIT', 'CONFIRMED', 2, 0, 0, time '09:00', time '10:00', 1, NULL, NULL, 'Schimb de ulei și filtru'),
    (2, 'VISIT', 'CONFIRMED', 2, 2, 2, time '09:00', time '12:00', 5, NULL, NULL, 'Discuri și plăcuțe față'),
    (2, 'VISIT', 'CONFIRMED', 1, 4, 4, time '10:00', time '11:00', 3, NULL, NULL, 'Diagnoză'),
    (2, 'VISIT', 'CONFIRMED', 2, 7, 7, time '14:00', time '16:00', 6, NULL, NULL, 'Baterie'),
    (2, 'TIME_OFF', 'CONFIRMED', NULL, 11, 12, time '00:00', time '00:00', NULL, NULL, NULL, 'Închis')
) AS visit (shop, kind, status, colleague, day, last_day, opens, closes, car, name, phone, notes)
CROSS JOIN LATERAL (SELECT date_trunc('week', current_date)::date AS monday) AS week
JOIN shops shop ON shop.id = ('01930000-0000-7000-8000-00000000000' || visit.shop)::uuid
LEFT JOIN vehicles car ON car.id = ('01930000-0000-7000-9000-0000000' || visit.shop || lpad(visit.car::text, 4, '0'))::uuid
     AND car.shop_id = shop.id AND car.deleted_at IS NULL
WHERE visit.car IS NULL OR car.id IS NOT NULL
ON CONFLICT DO NOTHING;

-- What customers who have agreed to emails were told about their papers. One of them may not have arrived. Nothing more is
-- sent, because an owner has to switch messages on first.
INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on, channel,
                               recipient, status, due_at, expires_at, attempts, parts, created_at, sent_at)
SELECT md5('demo-message-' || car.id || '-' || paper.kind)::uuid, car.shop_id, person.id, car.id, paper.kind, car.id,
       paper.expires_on || '/30', paper.expires_on, 'EMAIL', person.email,
       CASE WHEN row_number() OVER (ORDER BY car.id, paper.kind) = 2 THEN 'UNKNOWN' ELSE 'SENT' END,
       paper.left_at, paper.expires_on, 1, 0, paper.left_at - interval '9 hours', paper.left_at
FROM vehicles car
JOIN customers person ON person.shop_id = car.shop_id AND person.id = car.customer_id
     AND person.email_consent_at IS NOT NULL AND person.email IS NOT NULL
JOIN shops shop ON shop.id = car.shop_id
CROSS JOIN LATERAL (
    SELECT kind, expires_on, (expires_on - 30 + time '10:00') AT TIME ZONE shop.time_zone AS left_at
    FROM (VALUES ('INSPECTION', car.inspection_expires_on), ('INSURANCE', car.insurance_expires_on),
                 ('ROAD_TAX', car.road_tax_expires_on)) AS papers (kind, expires_on)) AS paper
WHERE car.deleted_at IS NULL AND paper.expires_on BETWEEN current_date AND current_date + 29
ON CONFLICT DO NOTHING;

DROP TABLE demo_lines;
DROP TABLE demo_jobs;
