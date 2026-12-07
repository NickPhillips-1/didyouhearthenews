package com.newsrater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Switches that limit startup work, the public API document, ingestion, and the Watch shelf.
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

    /** Cluster ingest headlines. Off in the field, the main file, and canary until an operator turns it on. */
    private boolean cluster = false;

    /** Poll the Watch series feeds. Off until application.properties turns it on. Canary keeps it off. */
    private boolean watch = false;

    /** Insert one checked-in clip for a series that has no row yet. */
    private boolean watchSeed = false;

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

    public boolean isWatch() {
        return watch;
    }

    public void setWatch(boolean watch) {
        this.watch = watch;
    }

    public boolean isWatchSeed() {
        return watchSeed;
    }

    public void setWatchSeed(boolean watchSeed) {
        this.watchSeed = watchSeed;
    }
}
