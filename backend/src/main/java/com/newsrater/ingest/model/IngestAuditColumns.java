package com.newsrater.ingest.model;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;

/** Audit columns on ingest rows. {@code recordVersion} is not a JPA {@code @Version}. */
@MappedSuperclass
abstract class IngestAuditColumns {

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
