package com.smartcgpa.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "subjects")
public class SubjectEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "semester_id", nullable = false)
    private SemesterEntity semester;

    @Column(name = "subject_code", nullable = false)
    private String subjectCode;

    @Column(name = "subject_name", nullable = false)
    private String subjectName;

    @Column(nullable = false, precision = 4, scale = 2)
    private BigDecimal credits;

    @Column(nullable = false)
    private String grade;

    @Column(name = "grade_points", nullable = false, precision = 4, scale = 2)
    private BigDecimal gradePoints;

    @Column(name = "attempt_number")
    private Integer attemptNumber = 1;

    @Column(name = "is_backlog")
    private Boolean isBacklog = false;

    @Column(name = "is_cleared")
    private Boolean isCleared = false;

    @Column(name = "cleared_in_semester_id")
    private UUID clearedInSemesterId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public SemesterEntity getSemester() { return semester; }
    public void setSemester(SemesterEntity semester) { this.semester = semester; }
    public String getSubjectCode() { return subjectCode; }
    public void setSubjectCode(String subjectCode) { this.subjectCode = subjectCode; }
    public String getSubjectName() { return subjectName; }
    public void setSubjectName(String subjectName) { this.subjectName = subjectName; }
    public BigDecimal getCredits() { return credits; }
    public void setCredits(BigDecimal credits) { this.credits = credits; }
    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }
    public BigDecimal getGradePoints() { return gradePoints; }
    public void setGradePoints(BigDecimal gradePoints) { this.gradePoints = gradePoints; }
    public Integer getAttemptNumber() { return attemptNumber; }
    public void setAttemptNumber(Integer attemptNumber) { this.attemptNumber = attemptNumber; }
    public Boolean getIsBacklog() { return isBacklog; }
    public void setIsBacklog(Boolean isBacklog) { this.isBacklog = isBacklog; }
    public Boolean getIsCleared() { return isCleared; }
    public void setIsCleared(Boolean isCleared) { this.isCleared = isCleared; }
    public UUID getClearedInSemesterId() { return clearedInSemesterId; }
    public void setClearedInSemesterId(UUID clearedInSemesterId) { this.clearedInSemesterId = clearedInSemesterId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}

