-- V3: Universities, Departments, Curriculum Hierarchy & Marksheet Field Extractions

CREATE TABLE universities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(50) UNIQUE NOT NULL,
    name VARCHAR(255) NOT NULL,
    official_portal_url VARCHAR(500) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE departments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    university_id UUID NOT NULL REFERENCES universities(id) ON DELETE CASCADE,
    department_code VARCHAR(50) NOT NULL,
    department_name VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (university_id, department_code)
);

CREATE TABLE curriculum_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    department_id UUID NOT NULL REFERENCES departments(id) ON DELETE CASCADE,
    regulation_year VARCHAR(10) NOT NULL,
    document_title VARCHAR(255) NOT NULL,
    document_url VARCHAR(500) NOT NULL,
    approval_clause VARCHAR(100) NOT NULL,
    is_active BOOLEAN DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (department_id, regulation_year)
);

CREATE TABLE curriculum_subjects (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    curriculum_version_id UUID NOT NULL REFERENCES curriculum_versions(id) ON DELETE CASCADE,
    semester_number INT NOT NULL,
    subject_code VARCHAR(20) NOT NULL,
    subject_name VARCHAR(255) NOT NULL,
    credits NUMERIC(4, 2) NOT NULL,
    is_elective BOOLEAN DEFAULT FALSE,
    elective_vertical VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (curriculum_version_id, subject_code)
);

-- Extend users with academic details (no mobile phone required)
ALTER TABLE users ADD COLUMN IF NOT EXISTS university_name VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS college_name VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS department_name VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS regulation_year VARCHAR(10);
ALTER TABLE users ADD COLUMN IF NOT EXISTS admission_year INT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS register_number VARCHAR(50);

-- Make user_id nullable on marksheet_uploads for ephemeral guest uploads
ALTER TABLE marksheet_uploads ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS overall_confidence NUMERIC(4, 2);
ALTER TABLE marksheet_uploads ADD COLUMN IF NOT EXISTS needs_manual_review BOOLEAN DEFAULT FALSE;

CREATE TABLE marksheet_field_extractions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    upload_id UUID NOT NULL REFERENCES marksheet_uploads(id) ON DELETE CASCADE,
    field_name VARCHAR(100) NOT NULL,
    raw_value TEXT,
    parsed_value TEXT,
    confidence_score NUMERIC(4, 2),
    is_flagged BOOLEAN DEFAULT FALSE,
    warning_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Update subjects with cleared_in_semester_id reference
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS cleared_in_semester_id UUID REFERENCES semesters(id) ON DELETE SET NULL;

