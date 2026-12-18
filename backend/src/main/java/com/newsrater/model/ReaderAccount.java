package com.newsrater.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A reader who can save desks for For you. Reading stays open without a row.
 */
@Entity
@Table(name = "reader_account")
public class ReaderAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "account_key")
    private Long id;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    /** {@code choose}, {@code ready}, or {@code done}. */
    @Column(nullable = false, length = 16)
    private String onboarding = Onboarding.CHOOSE.wire();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Server-side administrator. A reader session is not enough. */
    @Column(nullable = false)
    private boolean admin = false;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "reader_interest", joinColumns = @JoinColumn(name = "account_key", nullable = false))
    @Column(name = "topic_id", nullable = false, length = 64)
    private Set<String> topicIds = new LinkedHashSet<>();

    protected ReaderAccount() {
    }

    public ReaderAccount(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }

    @PrePersist
    void fillCreatedAt() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (onboarding == null) {
            onboarding = Onboarding.CHOOSE.wire();
        }
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getOnboarding() {
        return onboarding;
    }

    public void setOnboarding(String onboarding) {
        this.onboarding = onboarding;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isAdmin() {
        return admin;
    }

    public void setAdmin(boolean admin) {
        this.admin = admin;
    }

    public Set<String> getTopicIds() {
        return topicIds;
    }
}
