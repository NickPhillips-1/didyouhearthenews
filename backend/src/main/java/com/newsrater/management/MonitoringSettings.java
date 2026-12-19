package com.newsrater.management;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Windows, minimum samples, and the initial drift thresholds ({@code news-rater.monitoring.*}).
 * The thresholds are starting values to calibrate, not measured limits.
 */
@Component
@ConfigurationProperties(prefix = "news-rater.monitoring")
public class MonitoringSettings {

    private int currentDays = 7;
    private int baselineDays = 28;
    private int sustainedDays = 3;
    private int sustainedWindow = 4;
    private int minHistoryDays = 7;
    private int minDailyDecisions = 50;
    private int minCohortStories = 30;
    private final Drift drift = new Drift();
    /** Unset targets stay null. An unset target is not a pass and is not drawn. */
    private final Targets targets = new Targets();

    public int getCurrentDays() {
        return currentDays;
    }

    public void setCurrentDays(int currentDays) {
        this.currentDays = currentDays;
    }

    public int getBaselineDays() {
        return baselineDays;
    }

    public void setBaselineDays(int baselineDays) {
        this.baselineDays = baselineDays;
    }

    public int getSustainedDays() {
        return sustainedDays;
    }

    public void setSustainedDays(int sustainedDays) {
        this.sustainedDays = sustainedDays;
    }

    public int getSustainedWindow() {
        return sustainedWindow;
    }

    public void setSustainedWindow(int sustainedWindow) {
        this.sustainedWindow = sustainedWindow;
    }

    public int getMinHistoryDays() {
        return minHistoryDays;
    }

    public void setMinHistoryDays(int minHistoryDays) {
        this.minHistoryDays = minHistoryDays;
    }

    public int getMinDailyDecisions() {
        return minDailyDecisions;
    }

    public void setMinDailyDecisions(int minDailyDecisions) {
        this.minDailyDecisions = minDailyDecisions;
    }

    public int getMinCohortStories() {
        return minCohortStories;
    }

    public void setMinCohortStories(int minCohortStories) {
        this.minCohortStories = minCohortStories;
    }

    public Drift getDrift() {
        return drift;
    }

    public Targets getTargets() {
        return targets;
    }

    /** Optional ratios in [0, 1]. A null field is not configured. */
    public static class Targets {

        private Double precision;
        private Double recall;
        private Double f1;
        private Double maxIncorrectGrouping;
        private Double maxMissedConnection;
        private Double maxCorrectionRate;

        public Double getPrecision() {
            return precision;
        }

        public void setPrecision(Double precision) {
            this.precision = precision;
        }

        public Double getRecall() {
            return recall;
        }

        public void setRecall(Double recall) {
            this.recall = recall;
        }

        public Double getF1() {
            return f1;
        }

        public void setF1(Double f1) {
            this.f1 = f1;
        }

        public Double getMaxIncorrectGrouping() {
            return maxIncorrectGrouping;
        }

        public void setMaxIncorrectGrouping(Double maxIncorrectGrouping) {
            this.maxIncorrectGrouping = maxIncorrectGrouping;
        }

        public Double getMaxMissedConnection() {
            return maxMissedConnection;
        }

        public void setMaxMissedConnection(Double maxMissedConnection) {
            this.maxMissedConnection = maxMissedConnection;
        }

        public Double getMaxCorrectionRate() {
            return maxCorrectionRate;
        }

        public void setMaxCorrectionRate(Double maxCorrectionRate) {
            this.maxCorrectionRate = maxCorrectionRate;
        }
    }

    public static class Drift {

        private double singleArticleSharePoints = 10;
        private double averageSizeDrop = 0.25;
        private double precisionDropPoints = 3;
        private double recallDropPoints = 5;
        private double correctionRateMultiplier = 2.0;
        private int correctionMinStories = 20;
        private double processingFailureRate = 0.01;
        private double factorVolumeChange = 0.25;
        private double factorSourceMix = 0.2;
        private long factorSourceMinArticles = 5;
        private double factorVocabulary = 0.3;

        public double getFactorVolumeChange() {
            return factorVolumeChange;
        }

        public void setFactorVolumeChange(double factorVolumeChange) {
            this.factorVolumeChange = factorVolumeChange;
        }

        public double getFactorSourceMix() {
            return factorSourceMix;
        }

        public void setFactorSourceMix(double factorSourceMix) {
            this.factorSourceMix = factorSourceMix;
        }

        public long getFactorSourceMinArticles() {
            return factorSourceMinArticles;
        }

        public void setFactorSourceMinArticles(long factorSourceMinArticles) {
            this.factorSourceMinArticles = factorSourceMinArticles;
        }

        public double getFactorVocabulary() {
            return factorVocabulary;
        }

        public void setFactorVocabulary(double factorVocabulary) {
            this.factorVocabulary = factorVocabulary;
        }

        public double getSingleArticleSharePoints() {
            return singleArticleSharePoints;
        }

        public void setSingleArticleSharePoints(double singleArticleSharePoints) {
            this.singleArticleSharePoints = singleArticleSharePoints;
        }

        public double getAverageSizeDrop() {
            return averageSizeDrop;
        }

        public void setAverageSizeDrop(double averageSizeDrop) {
            this.averageSizeDrop = averageSizeDrop;
        }

        public double getPrecisionDropPoints() {
            return precisionDropPoints;
        }

        public void setPrecisionDropPoints(double precisionDropPoints) {
            this.precisionDropPoints = precisionDropPoints;
        }

        public double getRecallDropPoints() {
            return recallDropPoints;
        }

        public void setRecallDropPoints(double recallDropPoints) {
            this.recallDropPoints = recallDropPoints;
        }

        public double getCorrectionRateMultiplier() {
            return correctionRateMultiplier;
        }

        public void setCorrectionRateMultiplier(double correctionRateMultiplier) {
            this.correctionRateMultiplier = correctionRateMultiplier;
        }

        public int getCorrectionMinStories() {
            return correctionMinStories;
        }

        public void setCorrectionMinStories(int correctionMinStories) {
            this.correctionMinStories = correctionMinStories;
        }

        public double getProcessingFailureRate() {
            return processingFailureRate;
        }

        public void setProcessingFailureRate(double processingFailureRate) {
            this.processingFailureRate = processingFailureRate;
        }
    }
}
