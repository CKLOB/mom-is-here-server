ALTER TABLE briefing_item DROP CONSTRAINT ck_briefing_item_source_type;
ALTER TABLE briefing_item ADD CONSTRAINT ck_briefing_item_source_type CHECK (source_type IN ('ROUTINE', 'CALENDAR', 'WEATHER', 'AI'));
