-- What anybody has heard of one appointment, also whoever had it before. Without it every message of the shop is read.
CREATE INDEX ix_customer_messages_appointment ON customer_messages (shop_id, subject_id)
    WHERE kind IN ('APPOINTMENT', 'APPOINTMENT_REMINDER');
