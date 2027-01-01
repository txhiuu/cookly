package com.cookly.moderation.entity;

import com.cookly.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only immutable report moderation audit log entry protected at PostgreSQL level by
 * {@code trg_report_moderation_logs_immutable} (V15 {@code report_moderation_logs}).
 */
@Entity
@Table(name = "report_moderation_logs")
@Immutable
public class ReportModerationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "moderation_report_id", nullable = false, updatable = false)
    private ModerationReport moderationReport;

    @Column(name = "moderation_report_id", insertable = false, updatable = false)
    private UUID moderationReportId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false, updatable = false)
    private User actor;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 30)
    private ReportModerationAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, updatable = false, length = 30)
    private ReportStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private ReportStatus toStatus;

    @Column(name = "note", updatable = false, columnDefinition = "TEXT")
    private String note;

    @Column(name = "target_snapshot_at_action", updatable = false, columnDefinition = "TEXT")
    private String targetSnapshotAtAction;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReportModerationLog() {
    }

    public ReportModerationLog(
            ModerationReport moderationReport,
            User actor,
            ReportModerationAction action,
            ReportStatus fromStatus,
            ReportStatus toStatus,
            String note,
            String targetSnapshotAtAction,
            Instant createdAt
    ) {
        this.moderationReport = Objects.requireNonNull(moderationReport, "moderationReport must not be null");
        this.actor = Objects.requireNonNull(actor, "actor must not be null");
        this.action = Objects.requireNonNull(action, "action must not be null");
        this.fromStatus = Objects.requireNonNull(fromStatus, "fromStatus must not be null");
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus must not be null");
        this.note = note;
        this.targetSnapshotAtAction = targetSnapshotAtAction;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public UUID getId() {
        return id;
    }

    public ModerationReport getModerationReport() {
        return moderationReport;
    }

    public UUID getModerationReportId() {
        return moderationReportId != null
                ? moderationReportId
                : (moderationReport != null ? moderationReport.getId() : null);
    }

    public User getActor() {
        return actor;
    }

    public ReportModerationAction getAction() {
        return action;
    }

    public ReportStatus getFromStatus() {
        return fromStatus;
    }

    public ReportStatus getToStatus() {
        return toStatus;
    }

    public String getNote() {
        return note;
    }

    public String getTargetSnapshotAtAction() {
        return targetSnapshotAtAction;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        ReportModerationLog that = (ReportModerationLog) o;
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }
}
