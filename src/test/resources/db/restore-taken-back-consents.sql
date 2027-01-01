-- As in deploy/restore.sh, with the customers of the database that was replaced in the table carried.
UPDATE customers
   SET sms_consent_at = CASE WHEN newest.sms_consent_at IS NOT NULL THEN customers.sms_consent_at END,
       email_consent_at = CASE WHEN newest.email_consent_at IS NOT NULL THEN customers.email_consent_at END,
       marketing_consent_at = CASE WHEN newest.marketing_consent_at IS NOT NULL THEN customers.marketing_consent_at END,
       messages_stopped_at = coalesce(newest.messages_stopped_at, customers.messages_stopped_at),
       updated_at = newest.updated_at, version = version + 1
  FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
 WHERE customers.id = newest.id AND newest.updated_at > customers.updated_at
   AND (customers.sms_consent_at IS NOT NULL AND newest.sms_consent_at IS NULL
        OR customers.email_consent_at IS NOT NULL AND newest.email_consent_at IS NULL
        OR customers.marketing_consent_at IS NOT NULL AND newest.marketing_consent_at IS NULL
        OR newest.messages_stopped_at IS NOT NULL
           AND newest.messages_stopped_at IS DISTINCT FROM customers.messages_stopped_at);
