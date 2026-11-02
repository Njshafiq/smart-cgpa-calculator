package com.smartcgpa.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "academic_revision_history")
public class AcademicRevisionHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "semester_id", nullable = false)
    private SemesterEntity semester;

    @Column(name = "previous_sgpa", nullable = false, precision = 4, scale = 2)
    private BigDecimal previousSgpa;

    @Column(name = "new_sgpa", nullable = false, precision = 4, scale = 2)
    private BigDecimal newSgpa;

    @Column(name = "previous_cgpa", nullable = false, precision = 4, scale = 2)
    private BigDecimal previousCgpa;

    @Column(name = "new_cgpa", nullable = false, precision = 4, scale = 2)
    private BigDecimal newCgpa;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private OffsetDateTime changedAt;

    @PrePersist
    protected void onCreate() {
        if (changedAt == null) changedAt = OffsetDateTime.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public SemesterEntity getSemester() { return semester; }
    public void setSemester(SemesterEntity semester) { this.semester = semester; }
    public BigDecimal getPreviousSgpa() { return previousSgpa; }
    public void setPreviousSgpa(BigDecimal previousSgpa) { this.previousSgpa = previousSgpa; }
    public BigDecimal getNewSgpa() { return newSgpa; }
    public void setNewSgpa(BigDecimal newSgpa) { this.newSgpa = newSgpa; }
    public BigDecimal getPreviousCgpa() { return previousCgpa; }
    public void setPreviousCgpa(BigDecimal previousCgpa) { this.previousCgpa = previousCgpa; }
    public BigDecimal getNewCgpa() { return newCgpa; }
    public void setNewCgpa(BigDecimal newCgpa) { this.newCgpa = newCgpa; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public OffsetDateTime getChangedAt() { return changedAt; }
    public void setChangedAt(OffsetDateTime changedAt) { this.changedAt = changedAt; }
}

