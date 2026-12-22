-- Demo data for the local profile: two shops, one colleague per role in each. Nothing here is a real person,
-- company or car. Running it again adds what is missing and leaves everything else alone.
-- Every account signs in with the password in README.md.

INSERT INTO shops (id, name, tax_id, phone, address, city, currency, time_zone, status, version, created_at, updated_at)
VALUES
    ('01930000-0000-7000-8000-000000000001', 'Atelier Nord', 'RO12345678', '0700 000 100', 'Strada Fabricii 12',
     'Cluj-Napoca', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now() - interval '740 days', now() - interval '740 days'),
    ('01930000-0000-7000-8000-000000000002', 'Service Auto Sud', 'RO87654322', '0700 000 200', 'Calea Severinului 48',
     'Craiova', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now() - interval '740 days', now() - interval '740 days')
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

-- In the last group of the id, the eighth digit is the shop and the rest numbers its cars.
INSERT INTO vehicles (id, shop_id, license_plate, vin, brand, model, year, customer_name, customer_phone,
                      version, created_at, updated_at)
SELECT ('01930000-0000-7000-9000-0000000' || car.shop || lpad(car.n::text, 4, '0'))::uuid,
       ('01930000-0000-7000-8000-00000000000' || car.shop)::uuid,
       car.plate, car.vin, car.brand, car.model, car.year, car.customer, car.phone,
       0, now() - interval '735 days' + car.n * interval '3 hours', now() - interval '735 days' + car.n * interval '3 hours'
FROM (VALUES
    (1, 1, 'CJ12STF', 'TMBJJ7NE8H0123456', 'Škoda', 'Octavia', 2017, 'Ștefan Țurcan', '0700 000 101'),
    (1, 2, 'CJ87PNR', 'UU1KSD0A658123456', 'Dacia', 'Logan', 2018, 'Ana Pop', '0700 000 102'),
    (1, 3, 'CJ40WLD', 'WVWZZZ1KZAW123456', 'Volkswagen', 'Golf', 2010, 'Radu Chiș', '0700 000 103'),
    (1, 4, 'B123KLM', 'WF0DXXGAKDCB12345', 'Ford', 'Focus', 2012, 'Cristina Bălan', '0700 000 104'),
    (1, 5, 'BH09TRN', 'UU1HSDAG556123456', 'Dacia', 'Duster', 2016, 'Transilvania Livrări SRL', '0700 000 105'),
    (1, 6, 'BH10TRN', 'UU1HSDAG556123457', 'Dacia', 'Duster', 2016, 'Transilvania Livrări SRL', '0700 000 105'),
    (1, 7, 'CJ55MAR', 'VF1BZ1G0H51234567', 'Renault', 'Megane', 2014, 'Mariana Lupșa', '0700 000 106'),
    (1, 8, 'SM21DAN', 'WBA3D31090F123456', 'BMW', '320d', 2013, 'Dan Mureșan', '0700 000 107'),
    (1, 9, 'CJ03IOA', 'W0LPD6EC8E1123456', 'Opel', 'Astra', 2014, 'Ioan Făgădar', '0700 000 108'),
    (1, 10, 'AB77RSC', 'WAUZZZ8K9BA123456', 'Audi', 'A4', 2011, 'Raluca Șerban', '0700 000 109'),
    (1, 11, 'CJ91GAB', 'KMHD381CBHU123456', 'Hyundai', 'i30', 2017, 'Gabriela Oltean', '0700 000 110'),
    (1, 12, 'MM18VAS', 'VF3LCBHZWHS123456', 'Peugeot', '308', 2017, 'Vasile Bârsan', '0700 000 111'),
    (1, 13, 'CJ64LIV', NULL, 'Mercedes-Benz', 'Sprinter', 2015, 'Transilvania Livrări SRL', '0700 000 105'),
    (1, 14, 'CJ28TOY', 'SB1KZ3JE60E123456', 'Toyota', 'Corolla', 2020, 'Sorin Înțelegătoru', '0700 000 112'),
    (1, 15, 'BN14ELE', 'ZFA31200003123456', 'Fiat', '500', 2013, 'Elena Zamfir', '0700 000 113'),
    (1, 16, 'CJ70ALX', 'TMBEA25J2C3123456', 'Škoda', 'Fabia', 2012, 'Alexandru Vereș', NULL),
    (1, 17, 'CJ36NIC', 'UU14SDMC5L6123456', 'Dacia', 'Sandero', 2020, 'Nicoleta Hădărean', '0700 000 114'),
    (1, 18, 'MS45VLK', 'WVWZZZ3CZGE123456', 'Volkswagen', 'Passat', 2016, 'Attila Székely', '0700 000 115'),
    (1, 19, 'CJ02SEA', 'VSSZZZ5FZF6123456', 'SEAT', 'Leon', 2015, 'Sebastian Crișan', '0700 000 116'),
    (1, 20, 'CJ19ZOE', 'VF1AG000X64123456', 'Renault', 'Zoe', 2021, 'Zoe Petrescu', '0700 000 117'),
    (1, 21, 'SJ33ION', NULL, 'Dacia', '1310', 1996, 'Ion Văcariu', NULL),
    (1, 22, 'CJ58KIA', 'U5YPC814ALL123456', 'Kia', 'Sportage', 2020, 'Călin Drăgan', '0700 000 118'),
    (1, 23, 'CJ81MZD', 'JMZKF4W7A00123456', 'Mazda', 'CX-5', 2019, 'Teodora Țîrlea', '0700 000 119'),
    (1, 24, 'CJ95RAR', NULL, 'Land Rover', 'Defender', NULL, NULL, NULL),
    (1, 25, 'M4X777', 'WDD2050031R123456', 'Mercedes-Benz', 'C 180', 2015, 'Markus Weiß', '+49 1555 0000123'),
    (1, 26, 'CJ07VLV', 'YV1FW8482D1123456', 'Volvo', 'V60', 2013, 'Violeta Bîrlea', '0700 000 120'),
    (2, 1, 'DJ15MTS', 'UU1KSD0G654123456', 'Dacia', 'Logan', 2015, 'Matei Stoian', '0700 000 201'),
    (2, 2, 'DJ88CRV', 'SHSRE5870CU123456', 'Honda', 'CR-V', 2012, 'Corina Văduva', '0700 000 202'),
    (2, 3, 'GJ20FLR', 'WF0AXXWPMAEK12345', 'Ford', 'Fiesta', 2014, 'Florin Tănase', '0700 000 203'),
    (2, 4, 'OT61LMN', 'VF7SC8HZCDW123456', 'Citroën', 'C3', 2013, 'Luminița Șandru', '0700 000 204'),
    (2, 5, 'DJ04AGR', NULL, 'Volkswagen', 'Transporter', 2011, 'Agro Oltenia SRL', '0700 000 205'),
    (2, 6, 'DJ12STF', 'TMBJG7NE1F0123456', 'Škoda', 'Octavia', 2015, 'Constantin Ștefănescu', '0700 000 206'),
    (2, 7, 'VL09NSN', 'SJNFAAJ11U1123456', 'Nissan', 'Qashqai', 2018, 'Nicolae Sandu', '0700 000 207'),
    (2, 8, 'DJ77OPL', 'W0L0XCF6864123456', 'Opel', 'Corsa', 2006, NULL, '0700 000 208')
) AS car (shop, n, plate, vin, brand, model, year, customer, phone)
ON CONFLICT DO NOTHING;

-- Three visits per car over the last two years. The mileage follows from the date, so it only ever goes up.
INSERT INTO service_records (id, shop_id, vehicle_id, mechanic_id, service_date, mileage_km, description, total,
                             version, created_at, updated_at)
SELECT md5('demo-visit-' || visit.vehicle_id || '-' || visit.nth)::uuid,
       visit.shop_id,
       visit.vehicle_id,
       -- The owner (..101, ..201) takes every fifth job, the mechanic (..102, ..202) the others.
       format('01930000-0000-7000-8000-000000000%s0%s', right(visit.shop_id::text, 1),
              CASE WHEN (visit.n + visit.nth) % 5 = 0 THEN 1 ELSE 2 END)::uuid,
       current_date - visit.days_ago,
       35000 + visit.n * 6150 + (720 - visit.days_ago) * 38,
       job.description,
       job.total,
       0, (current_date - visit.days_ago) + time '14:30', (current_date - visit.days_ago) + time '14:30'
FROM (
    SELECT vehicle.id AS vehicle_id, vehicle.shop_id, right(vehicle.id::text, 4)::integer AS n, nth,
           (2 - nth) * 240 + (right(vehicle.id::text, 4)::integer * 37) % 230 AS days_ago
    FROM vehicles vehicle
    CROSS JOIN generate_series(0, 2) AS nth
    WHERE vehicle.id::text LIKE '01930000-0000-7000-9000-%'
) AS visit
JOIN (VALUES
    (0, 'Schimb de ulei și filtru, resetat intervalul de service', 320.00),
    (1, 'Revizie completă: ulei, filtre de ulei, aer, polen și combustibil', 780.50),
    (2, 'Înlocuit plăcuțele de frână față', 290.00),
    (3, 'Înlocuit discurile și plăcuțele de frână față, probă pe drum', 860.00),
    (4, 'Înlocuit kitul de distribuție și pompa de apă', 1980.50),
    (5, 'Înlocuit bateria, verificat alternatorul', 540.00),
    (6, 'Încărcat instalația de aer condiționat, verificat etanșeitatea', 250.00),
    (7, 'Înlocuit bucșele de la brațele față și bieletele antiruliu', 615.75),
    (8, 'Echilibrat roțile și reglat geometria direcției', 230.00),
    (9, 'Înlocuit amortizoarele față și flanșele', 1240.00),
    (10, 'Diagnoză: martor motor aprins, înlocuit sonda lambda', 475.30),
    (11, 'Montat anvelopele de iarnă, verificat presiunea', 180.00)
) AS job (n, description, total) ON job.n = (visit.n * 5 + visit.nth * 3) % 12
ON CONFLICT DO NOTHING;
