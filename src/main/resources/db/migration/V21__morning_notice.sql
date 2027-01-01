-- The last day on which this colleague got the notification in the morning. One statement moves it on, so two instances
-- cannot both send.
ALTER TABLE users ADD COLUMN morning_notice_on date;
