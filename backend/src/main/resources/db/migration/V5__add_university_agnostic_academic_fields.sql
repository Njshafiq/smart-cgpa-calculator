-- V5: University-agnostic marksheet fields, marks columns, and standard university seeds

-- Add university-agnostic document metadata to marksheet_uploads
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS university_name VARCHAR(255);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS institution_name VARCHAR(255);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS department_name VARCHAR(255);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS degree VARCHAR(100);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS academic_year VARCHAR(50);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS examination_period VARCHAR(100);

-- Add university and department context to semesters
ALTER TABLE semesters ADD COLUMN IF NOT EXISTS university_name VARCHAR(255);
ALTER TABLE semesters ADD COLUMN IF NOT EXISTS department_name VARCHAR(255);
ALTER TABLE semesters ADD COLUMN IF NOT EXISTS academic_year VARCHAR(50);

-- Add numerical marks and result status columns to subjects
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS status VARCHAR(50);
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS internal_marks NUMERIC(5, 2);
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS external_marks NUMERIC(5, 2);
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS total_marks NUMERIC(5, 2);

-- Seed universities table with initial standard universities
INSERT INTO universities (code, name, official_portal_url)
VALUES 
    ('ANNA_UNIV', 'Anna University', 'https://www.annauniv.edu'),
    ('VTU', 'Visvesvaraya Technological University', 'https://vtu.ac.in'),
    ('JNTU', 'Jawaharlal Nehru Technological University', 'https://jntuh.ac.in'),
    ('OTHER', 'Other / Autonomous Institution', '')
ON CONFLICT (code) DO NOTHING;

