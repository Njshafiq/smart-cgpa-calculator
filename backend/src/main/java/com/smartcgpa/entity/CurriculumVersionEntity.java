package com.smartcgpa.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "curriculum_versions", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"department_id", "regulation_year"})
})
public class CurriculumVersionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private DepartmentEntity department;

    @Column(name = "regulation_year", nullable = false)
    private String regulationYear;

    @Column(name = "document_title", nullable = false)
    private String documentTitle;

    @Column(name = "document_url", nullable = false)
    private String documentUrl;

    @Column(name = "approval_clause", nullable = false)
    private String approvalClause;

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public DepartmentEntity getDepartment() { return department; }
    public void setDepartment(DepartmentEntity department) { this.department = department; }
    public String getRegulationYear() { return regulationYear; }
    public void setRegulationYear(String regulationYear) { this.regulationYear = regulationYear; }
    public String getDocumentTitle() { return documentTitle; }
    public void setDocumentTitle(String documentTitle) { this.documentTitle = documentTitle; }
    public String getDocumentUrl() { return documentUrl; }
    public void setDocumentUrl(String documentUrl) { this.documentUrl = documentUrl; }
    public String getApprovalClause() { return approvalClause; }
    public void setApprovalClause(String approvalClause) { this.approvalClause = approvalClause; }
    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}

