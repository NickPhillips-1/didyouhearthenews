package com.newsrater.cluster;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Lag and assignment-drift thresholds for the cluster watch page. */
@Component
@ConfigurationProperties(prefix = "news-rater.cluster")
public class ClusterWatchSettings {

    private Duration lagAlert = Duration.ofMinutes(2);
    private Duration driftWindow = Duration.ofHours(24);
    private double driftRate = 0.15;
    private int driftMinDecisions = 20;

    public Duration getLagAlert() {
        return lagAlert;
    }

    public void setLagAlert(Duration lagAlert) {
        this.lagAlert = lagAlert;
    }

    public Duration getDriftWindow() {
        return driftWindow;
    }

    public void setDriftWindow(Duration driftWindow) {
        this.driftWindow = driftWindow;
    }

    public double getDriftRate() {
        return driftRate;
    }

    public void setDriftRate(double driftRate) {
        this.driftRate = driftRate;
    }

    public int getDriftMinDecisions() {
        return driftMinDecisions;
    }

    public void setDriftMinDecisions(int driftMinDecisions) {
        this.driftMinDecisions = driftMinDecisions;
    }
}
