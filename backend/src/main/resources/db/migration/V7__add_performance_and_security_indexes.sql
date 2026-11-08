-- V7: Performance & Security Indexes on High-Frequency Foreign Keys and Token Lookups

-- 1. Password Reset Tokens: Token lookup (dropped unique in V6) and user history queries
CREATE INDEX IF NOT EXISTS idx_password_reset_tokens_token ON password_reset_tokens(token);
CREATE INDEX IF NOT EXISTS idx_password_reset_tokens_user_created ON password_reset_tokens(user_id, created_at DESC);

-- 2. Marksheet Field Extractions: Lookup by marksheet upload foreign key
CREATE INDEX IF NOT EXISTS idx_marksheet_field_extractions_upload_id ON marksheet_field_extractions(upload_id);

-- 3. Marksheet Uploads: Student marksheet history queries ordered by creation date
CREATE INDEX IF NOT EXISTS idx_marksheet_uploads_user_created ON marksheet_uploads(user_id, created_at DESC);

-- 4. Subjects: Semester foreign key queries and arrear clearance references
CREATE INDEX IF NOT EXISTS idx_subjects_semester_id ON subjects(semester_id);
CREATE INDEX IF NOT EXISTS idx_subjects_cleared_in_semester_id ON subjects(cleared_in_semester_id);

-- 5. Academic Revision History: Semester revision queries ordered by change date
CREATE INDEX IF NOT EXISTS idx_academic_revision_history_sem_changed ON academic_revision_history(semester_id, changed_at DESC);

-- 6. Curriculum Subjects: Curriculum version semester queries
CREATE INDEX IF NOT EXISTS idx_curriculum_subjects_version_sem ON curriculum_subjects(curriculum_version_id, semester_number);

