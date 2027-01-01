package com.newsrater.config;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
        return Set.copyOf(emailsInOrder());
    }

    /** First configured administrator email, in list order. Empty when none are set. */
    public Optional<String> firstEmail() {
        List<String> values = emailsInOrder();
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    private List<String> emailsInOrder() {
        if (emails == null || emails.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String part : emails.split(",")) {
            String email = part.trim().toLowerCase(Locale.ROOT);
            if (!email.isEmpty()) {
                values.add(email);
            }
        }
        return new ArrayList<>(values);
    }
}
