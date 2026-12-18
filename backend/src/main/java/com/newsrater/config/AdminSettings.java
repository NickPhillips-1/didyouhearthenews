package com.newsrater.config;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Emails that become administrators. An empty list leaves every account a reader. */
@Component
@ConfigurationProperties(prefix = "news-rater.admin")
public class AdminSettings {

    private String emails = "";

    public String getEmails() {
        return emails;
    }

    public void setEmails(String emails) {
        this.emails = emails;
    }

    public Set<String> emailSet() {
        if (emails == null || emails.isBlank()) {
            return Set.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String part : emails.split(",")) {
            String email = part.trim().toLowerCase(Locale.ROOT);
            if (!email.isEmpty()) {
                values.add(email);
            }
        }
        return Set.copyOf(values);
    }
}
