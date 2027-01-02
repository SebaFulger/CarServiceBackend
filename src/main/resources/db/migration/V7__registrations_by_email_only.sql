-- Anyone can ask for a link to any address. What they type must not reach whoever reads the mailbox, least of all a
-- password (ADR 0012), so the shop, the name and the password are asked behind the link.
-- No release has written to this table yet, so nothing is lost and no release reads the columns.
DELETE FROM registrations;
ALTER TABLE registrations
    DROP COLUMN shop_name,
    DROP COLUMN full_name,
    DROP COLUMN password_hash;
