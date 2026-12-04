package com.newsrater.ingest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Operator source list. New sources stay disabled until {@code approved} is set. */
@Component
@ConfigurationProperties(prefix = "news-rater.ingest")
public class IngestSettings {

    private Duration pollDelay = Duration.ofSeconds(60);
    private Duration leaseFor = Duration.ofMinutes(5);
    private List<SourceSpec> sources = new ArrayList<>();

    public Duration getPollDelay() {
        return pollDelay;
    }

    public void setPollDelay(Duration pollDelay) {
        this.pollDelay = pollDelay;
    }

    public Duration getLeaseFor() {
        return leaseFor;
    }

    public void setLeaseFor(Duration leaseFor) {
        this.leaseFor = leaseFor;
    }

    public List<SourceSpec> getSources() {
        return sources;
    }

    public void setSources(List<SourceSpec> sources) {
        this.sources = sources;
    }

    public static class SourceSpec {
        private String code;
        private String publisherCode;
        private String publisherName;
        private List<String> domains = new ArrayList<>();
        private String kind = "RSS";
        private String endpoint;
        private boolean approved;
        private String credentialEnv;
        private Instant grantExpiresAt;
        /**
         * Operator notes. Reconciliation does not read them.
         * {@code permittedFields} stays null when unset so an omitted list does not mask.
         * {@code termsReviewedAt} is not {@code dim_source.reviewed_at}.
         */
        private String termsUrl;
        private String termsReviewedAt;
        private List<String> permittedFields;
        private String retentionLimit;
        private String termsNote;
        private String requireHost;
        private String requirePath;
        /** Sitemap paths to omit before validation. Reconciliation does not read this. */
        private List<String> excludePaths = new ArrayList<>();
        /** Drop out-of-scope items before validation. Reconciliation does not read this. */
        private boolean politicsScope;
        /** Skip the positive politics signal. Opinion, denylist, and sports words still apply. */
        private boolean sectionFeed;
        /** Require a politics path segment instead of the signal list. */
        private boolean politicsPath;
        /** Skip a source whose latest succeeded run is still inside this duration. */
        private Duration minInterval;

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getPublisherCode() {
            return publisherCode;
        }

        public void setPublisherCode(String publisherCode) {
            this.publisherCode = publisherCode;
        }

        public String getPublisherName() {
            return publisherName;
        }

        public void setPublisherName(String publisherName) {
            this.publisherName = publisherName;
        }

        public List<String> getDomains() {
            return domains;
        }

        public void setDomains(List<String> domains) {
            this.domains = domains;
        }

        public String getKind() {
            return kind;
        }

        public void setKind(String kind) {
            this.kind = kind;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public boolean isApproved() {
            return approved;
        }

        public void setApproved(boolean approved) {
            this.approved = approved;
        }

        public String getCredentialEnv() {
            return credentialEnv;
        }

        public void setCredentialEnv(String credentialEnv) {
            this.credentialEnv = credentialEnv;
        }

        public Instant getGrantExpiresAt() {
            return grantExpiresAt;
        }

        public void setGrantExpiresAt(Instant grantExpiresAt) {
            this.grantExpiresAt = grantExpiresAt;
        }

        public String getTermsUrl() {
            return termsUrl;
        }

        public void setTermsUrl(String termsUrl) {
            this.termsUrl = termsUrl;
        }

        public String getTermsReviewedAt() {
            return termsReviewedAt;
        }

        public void setTermsReviewedAt(String termsReviewedAt) {
            this.termsReviewedAt = termsReviewedAt;
        }

        public List<String> getPermittedFields() {
            return permittedFields;
        }

        public void setPermittedFields(List<String> permittedFields) {
            this.permittedFields = permittedFields;
        }

        public String getRetentionLimit() {
            return retentionLimit;
        }

        public void setRetentionLimit(String retentionLimit) {
            this.retentionLimit = retentionLimit;
        }

        public String getTermsNote() {
            return termsNote;
        }

        public void setTermsNote(String termsNote) {
            this.termsNote = termsNote;
        }

        public String getRequireHost() {
            return requireHost;
        }

        public void setRequireHost(String requireHost) {
            this.requireHost = requireHost;
        }

        public String getRequirePath() {
            return requirePath;
        }

        public void setRequirePath(String requirePath) {
            this.requirePath = requirePath;
        }

        public List<String> getExcludePaths() {
            return excludePaths;
        }

        public void setExcludePaths(List<String> excludePaths) {
            this.excludePaths = excludePaths;
        }

        public boolean isPoliticsScope() {
            return politicsScope;
        }

        public void setPoliticsScope(boolean politicsScope) {
            this.politicsScope = politicsScope;
        }

        public boolean isSectionFeed() {
            return sectionFeed;
        }

        public void setSectionFeed(boolean sectionFeed) {
            this.sectionFeed = sectionFeed;
        }

        public boolean isPoliticsPath() {
            return politicsPath;
        }

        public void setPoliticsPath(boolean politicsPath) {
            this.politicsPath = politicsPath;
        }

        public Duration getMinInterval() {
            return minInterval;
        }

        public void setMinInterval(Duration minInterval) {
            this.minInterval = minInterval;
        }
    }
}
