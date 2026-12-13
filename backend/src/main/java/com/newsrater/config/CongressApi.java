package com.newsrater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Congress.gov API key. Empty skips the House and Senate refresh.
 * An environment variable overrides the properties file. Do not commit a key.
 */
@Component
@ConfigurationProperties(prefix = "news-rater.congress")
public class CongressApi {

    private String apiKey = "";

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }
}
