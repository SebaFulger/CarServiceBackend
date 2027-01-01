-- Who signs in, and what they look at: for each shop some people and a sample of its cars and jobs, as one line of JSON.
\pset tuples_only on
\pset format unaligned
WITH shop AS (SELECT id, split_part(name, ' ', 2)::int AS nr FROM shops)
SELECT json_agg(json_build_object(
           'nr', nr,
           'people', (SELECT json_agg(json_build_object('id', id, 'email', email, 'role', role) ORDER BY length(email), email)
                        FROM users WHERE shop_id = shop.id),
           'types', (SELECT json_agg(id) FROM job_templates WHERE shop_id = shop.id),
           'cars', (SELECT json_agg(json_build_array(id, license_plate, name)) FROM (
                       SELECT vehicles.id, license_plate, customers.name FROM vehicles JOIN customers ON customers.id = customer_id
                        WHERE vehicles.shop_id = shop.id ORDER BY md5(vehicles.id::text) LIMIT CASE nr WHEN 1 THEN 2000 ELSE 100 END) car),
           'jobs', (SELECT json_agg(id) FROM (
                       SELECT id FROM service_records WHERE shop_id = shop.id
                        ORDER BY service_date DESC, md5(id::text) LIMIT CASE nr WHEN 1 THEN 2000 ELSE 100 END) job)
       ) ORDER BY nr) FROM shop;
