package com.newsrater.ingest.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * JPA view of schema {@code ingest}. Flyway owns the DDL. {@code record_version} is not {@code @Version}.
 * Ops tables stay unmapped so Hibernate does not validate them.
 */
public final class IngestSchema {

    private IngestSchema() {
    }
}

@Entity
@Table(name = "dim_publisher", schema = "ingest")
class DimPublisher extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "publisher_key")
    private Long publisherKey;

    @Column(name = "publisher_code", nullable = false, length = 128)
    private String publisherCode;

    @Column(nullable = false)
    private String name;

    @Column(name = "is_current", nullable = false)
    private boolean current;

    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;
}

@Entity
@Table(name = "dim_source", schema = "ingest")
class DimSource extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "source_key")
    private Long sourceKey;

    @Column(name = "source_code", nullable = false, length = 128)
    private String sourceCode;

    @Column(name = "publisher_code", nullable = false, length = 128)
    private String publisherCode;

    @Column(nullable = false, length = 32)
    private String kind;

    @Column(length = 2000)
    private String endpoint;

    @Column(name = "credential_env", length = 128)
    private String credentialEnv;

    @Column(nullable = false)
    private boolean approved;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "is_current", nullable = false)
    private boolean current;

    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;
}

@Entity
@Table(name = "dim_permission", schema = "ingest")
class DimPermission extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "permission_key")
    private Long permissionKey;

    @Column(name = "publisher_code", length = 128)
    private String publisherCode;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "is_current", nullable = false)
    private boolean current;

    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;
}

@Entity
@Table(name = "dim_article", schema = "ingest")
class DimArticle extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "article_key")
    private Long articleKey;

    @Column(name = "publisher_code", nullable = false, length = 128)
    private String publisherCode;

    @Column(name = "canonical_url", length = 2000)
    private String canonicalUrl;
}

@Entity
@Table(name = "fact_article", schema = "ingest")
class IngestFactArticle {
    @Id
    @Column(name = "article_key")
    private Long articleKey;

    @Column(name = "publisher_code", nullable = false, length = 128)
    private String publisherCode;

    @Column(name = "permission_key")
    private Long permissionKey;

    @Column(length = 4000)
    private String headline;

    @Column(length = 4000)
    private String excerpt;

    @Column(name = "image_url", length = 2000)
    private String imageUrl;

    @Column(length = 500)
    private String byline;

    @Lob
    private String body;

    @Column(name = "content_updated_at")
    private Instant contentUpdatedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_date_key")
    private Integer publishedDateKey;

    @Column(name = "inserted_at", nullable = false)
    private Instant insertedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "inserted_by", nullable = false, length = 64)
    private String insertedBy;

    @Column(name = "updated_by", nullable = false, length = 64)
    private String updatedBy;

    @Column(name = "run_key")
    private Long runKey;

    @Column(name = "record_version", nullable = false)
    private long recordVersion;
}

@Entity
@Table(name = "fact_ingestion_run", schema = "ingest")
class FactIngestionRun {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "run_key")
    private Long runKey;

    @Column(name = "source_code", nullable = false, length = 128)
    private String sourceCode;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "updated_count")
    private Integer updatedCount;

    @Column(name = "unchanged_count")
    private Integer unchangedCount;

    @Column(name = "reject_count")
    private Integer rejectCount;

    @Column(name = "inserted_at", nullable = false)
    private Instant insertedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "inserted_by", nullable = false, length = 64)
    private String insertedBy;

    @Column(name = "updated_by", nullable = false, length = 64)
    private String updatedBy;

    @Column(name = "record_version", nullable = false)
    private long recordVersion;
}

@Entity
@Table(name = "bridge_article_source", schema = "ingest")
class BridgeArticleSource extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bridge_key")
    private Long bridgeKey;

    @Column(name = "source_code", nullable = false, length = 128)
    private String sourceCode;

    @Column(name = "dedup_key", nullable = false, length = 2000)
    private String dedupKey;

    @Column(name = "article_key", nullable = false)
    private Long articleKey;

    @Column(name = "permission_key")
    private Long permissionKey;

    @Column(name = "first_seen", nullable = false)
    private Instant firstSeen;

    @Column(name = "last_seen", nullable = false)
    private Instant lastSeen;

    @Column(name = "headline_hash", length = 64)
    private String headlineHash;

    @Column(name = "excerpt_hash", length = 64)
    private String excerptHash;

    @Column(name = "image_url_hash", length = 64)
    private String imageUrlHash;

    @Column(name = "byline_hash", length = 64)
    private String bylineHash;

    @Column(name = "body_hash", length = 64)
    private String bodyHash;
}

@Entity
@Table(name = "fact_article_observation", schema = "ingest")
class FactArticleObservation extends IngestAuditColumns {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "observation_key")
    private Long observationKey;

    @Column(name = "dedup_key", nullable = false, length = 2000)
    private String dedupKey;

    @Column(nullable = false, length = 16)
    private String outcome;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "article_key")
    private Long articleKey;
}

@Entity
@Table(name = "fact_row_audit", schema = "ingest")
class FactRowAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "audit_key")
    private Long auditKey;

    @Column(name = "table_name", nullable = false, length = 128)
    private String tableName;

    @Column(name = "row_key")
    private Long rowKey;

    @Column(nullable = false, length = 16)
    private String action;

    @Column(name = "field_name", nullable = false, length = 128)
    private String fieldName;

    @Column(name = "value_hash", length = 64)
    private String valueHash;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(nullable = false, length = 64)
    private String actor;

    @Column(name = "run_key")
    private Long runKey;

    @Column(name = "source_code", length = 128)
    private String sourceCode;
}
