-- V4: Additive columns for source file and page tracking on marksheet field extractions

ALTER TABLE marksheet_field_extractions ADD COLUMN IF NOT EXISTS source_file_name VARCHAR(255);
ALTER TABLE marksheet_field_extractions ADD COLUMN IF NOT EXISTS page_number INT;

