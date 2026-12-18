package com.newsrater.service;

import com.newsrater.config.AdminSettings;
import com.newsrater.model.ReaderAccount;
import com.newsrater.repository.ReaderAccountRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Promotes allowlisted accounts that already exist. Signup covers a new account. */
@Component
public class AdminPromoter {

    private final AdminSettings settings;

    private final ReaderAccountRepository accounts;

    public AdminPromoter(AdminSettings settings, ReaderAccountRepository accounts) {
        this.settings = settings;
        this.accounts = accounts;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void promote() {
        for (String email : settings.emailSet()) {
            accounts.findByEmail(email).ifPresent(this::promoteOne);
        }
    }

    private void promoteOne(ReaderAccount account) {
        if (!account.isAdmin()) {
            account.setAdmin(true);
            accounts.save(account);
        }
    }
}
