-- External audio sources with explicit license and attribution metadata.
ALTER TABLE sounds ADD COLUMN source_url TEXT;
ALTER TABLE sounds ADD COLUMN source_page_url TEXT;
ALTER TABLE sounds ADD COLUMN license_name TEXT;
ALTER TABLE sounds ADD COLUMN license_url TEXT;
ALTER TABLE sounds ADD COLUMN attribution_text TEXT;

ALTER TABLE sounds ADD COLUMN source_artist TEXT;
ALTER TABLE sounds ADD COLUMN genre TEXT;
ALTER TABLE sounds ADD COLUMN mood TEXT;
