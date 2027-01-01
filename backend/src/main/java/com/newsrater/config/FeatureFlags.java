package com.newsrater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Switches that limit startup work, the public API document, ingestion, and the office roster.
 * Canary sets these off in {@code application-canary.properties}.
 */
@Component
@ConfigurationProperties(prefix = "news-rater.flags")
public class FeatureFlags {

    /** Refetch missing lead images once the process is up. */
    private boolean imageBackfill = true;

    /** Swagger UI and the OpenAPI document. */
    private boolean openApiUi = true;

    /** Poll approved sources. The main file turns this on. Canary keeps it off. The field default stays off. */
    private boolean ingest = false;

    /** Cluster ingest headlines. The field default stays off. The main file turns it on. Canary keeps it off. */
    private boolean cluster = false;

    /** Refresh official rosters. Off until application.properties turns it on. Canary keeps it off. */
    private boolean office = false;

    /** Insert the checked-in roster when the table is empty. */
    private boolean officeSeed = false;

    /** Production edits from Management and the review queue. Off until an operator turns it on. */
    private boolean managementWrites = false;

    /**
     * Background measurement for Management: monitoring snapshots, drift checks, the daily review sample,
     * and benchmark replays. The field default stays off. The main file turns it on. Canary keeps it off.
     */
    private boolean monitoring = false;

    /**
     * Passwordless administrator login for local testing. Off unless the local profile turns it on.
     */
    private boolean localAdminLogin = false;

    public boolean isMonitoring() {
        return monitoring;
    }

    public void setMonitoring(boolean monitoring) {
        this.monitoring = monitoring;
    }

    public boolean isImageBackfill() {
        return imageBackfill;
    }

    public void setImageBackfill(boolean imageBackfill) {
        this.imageBackfill = imageBackfill;
    }

    public boolean isOpenApiUi() {
        return openApiUi;
    }

    public void setOpenApiUi(boolean openApiUi) {
        this.openApiUi = openApiUi;
    }

    public boolean isIngest() {
        return ingest;
    }

    public void setIngest(boolean ingest) {
        this.ingest = ingest;
    }

    public boolean isCluster() {
        return cluster;
    }

    public void setCluster(boolean cluster) {
        this.cluster = cluster;
    }

    public boolean isOffice() {
        return office;
    }

    public void setOffice(boolean office) {
        this.office = office;
    }

    public boolean isOfficeSeed() {
        return officeSeed;
    }

    public void setOfficeSeed(boolean officeSeed) {
        this.officeSeed = officeSeed;
    }

    public boolean isManagementWrites() {
        return managementWrites;
    }

    public void setManagementWrites(boolean managementWrites) {
        this.managementWrites = managementWrites;
    }

    public boolean isLocalAdminLogin() {
        return localAdminLogin;
    }

    public void setLocalAdminLogin(boolean localAdminLogin) {
        this.localAdminLogin = localAdminLogin;
    }
}
