-- R2025 grade points are decimal (B = 6.5); GPA/CGPA are null when no
-- subject has been passed yet (passed-only calculation), never 0.00.
ALTER TABLE subjects ALTER COLUMN grade_points TYPE NUMERIC(4, 2);
ALTER TABLE semesters ALTER COLUMN sgpa DROP NOT NULL;
ALTER TABLE semesters ALTER COLUMN cgpa DROP NOT NULL;
ALTER TABLE academic_revision_history ALTER COLUMN previous_sgpa DROP NOT NULL;
ALTER TABLE academic_revision_history ALTER COLUMN new_sgpa DROP NOT NULL;
ALTER TABLE academic_revision_history ALTER COLUMN previous_cgpa DROP NOT NULL;
ALTER TABLE academic_revision_history ALTER COLUMN new_cgpa DROP NOT NULL;
