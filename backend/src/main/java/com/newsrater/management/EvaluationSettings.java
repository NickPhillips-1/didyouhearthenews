package com.newsrater.management;

import java.time.LocalTime;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** The daily accuracy review ({@code news-rater.evaluation.*}). An administrator may override daily pairs. */
@Component
@ConfigurationProperties(prefix = "news-rater.evaluation")
public class EvaluationSettings {

    private int dailyPairs = 15;
    private int minDailyPairs = 10;
    private int maxDailyPairs = 20;
    private int minReviews = 30;
    private int benchmarkSize = 200;
    private int windowDays = 7;
    private String sampleTime = "06:00";

    public int getDailyPairs() {
        return dailyPairs;
    }

    public void setDailyPairs(int dailyPairs) {
        this.dailyPairs = dailyPairs;
    }

    public int getMinDailyPairs() {
        return minDailyPairs;
    }

    public void setMinDailyPairs(int minDailyPairs) {
        this.minDailyPairs = minDailyPairs;
    }

    public int getMaxDailyPairs() {
        return maxDailyPairs;
    }

    public void setMaxDailyPairs(int maxDailyPairs) {
        this.maxDailyPairs = maxDailyPairs;
    }

    public int getMinReviews() {
        return minReviews;
    }

    public void setMinReviews(int minReviews) {
        this.minReviews = minReviews;
    }

    public int getBenchmarkSize() {
        return benchmarkSize;
    }

    public void setBenchmarkSize(int benchmarkSize) {
        this.benchmarkSize = benchmarkSize;
    }

    public int getWindowDays() {
        return windowDays;
    }

    public void setWindowDays(int windowDays) {
        this.windowDays = windowDays;
    }

    public String getSampleTime() {
        return sampleTime;
    }

    public void setSampleTime(String sampleTime) {
        this.sampleTime = sampleTime;
    }

    /** {@code HH:mm} in the server zone. A value that does not parse falls back to 06:00. */
    public LocalTime sampleClock() {
        try {
            return LocalTime.parse(sampleTime == null ? "06:00" : sampleTime.trim());
        } catch (java.time.format.DateTimeParseException ex) {
            return LocalTime.of(6, 0);
        }
    }
}
