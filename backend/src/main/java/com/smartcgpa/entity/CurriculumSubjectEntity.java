package com.smartcgpa.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "curriculum_subjects", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"curriculum_version_id", "subject_code"})
})
public class CurriculumSubjectEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "curriculum_version_id", nullable = false)
    private CurriculumVersionEntity curriculumVersion;

    @Column(name = "semester_number", nullable = false)
    private Integer semesterNumber;

    @Column(name = "subject_code", nullable = false)
    private String subjectCode;

    @Column(name = "subject_name", nullable = false)
    private String subjectName;

    @Column(nullable = false, precision = 4, scale = 2)
    private BigDecimal credits;

    @Column(name = "is_elective")
    private Boolean isElective = false;

    @Column(name = "elective_vertical")
    private String electiveVertical;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public CurriculumVersionEntity getCurriculumVersion() { return curriculumVersion; }
    public void setCurriculumVersion(CurriculumVersionEntity curriculumVersion) { this.curriculumVersion = curriculumVersion; }
    public Integer getSemesterNumber() { return semesterNumber; }
    public void setSemesterNumber(Integer semesterNumber) { this.semesterNumber = semesterNumber; }
    public String getSubjectCode() { return subjectCode; }
    public void setSubjectCode(String subjectCode) { this.subjectCode = subjectCode; }
    public String getSubjectName() { return subjectName; }
    public void setSubjectName(String subjectName) { this.subjectName = subjectName; }
    public BigDecimal getCredits() { return credits; }
    public void setCredits(BigDecimal credits) { this.credits = credits; }
    public Boolean getIsElective() { return isElective; }
    public void setIsElective(Boolean isElective) { this.isElective = isElective; }
    public String getElectiveVertical() { return electiveVertical; }
    public void setElectiveVertical(String electiveVertical) { this.electiveVertical = electiveVertical; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}

