package com.newsrater.service;

import com.newsrater.config.AdminSettings;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementAccessDto;
import com.newsrater.model.ReaderAccount;
import com.newsrater.repository.ReaderAccountRepository;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Administrator session. The reviewer header does not grant this. */
@Service
public class AdminGate {

    private static final String SIGN_IN = "Sign in to continue.";

    private static final String ADMINS = "Administrators only.";

    private static final String WRITES = "Production changes are off.";

    private final ReaderAccountRepository accounts;

    private final AdminSettings settings;

    private final FeatureFlags flags;

    public AdminGate(ReaderAccountRepository accounts, AdminSettings settings, FeatureFlags flags) {
        this.accounts = accounts;
        this.settings = settings;
        this.flags = flags;
    }

    public ManagementAccessDto access() {
        Optional<ReaderAccount> account = current();
        boolean admin = account.map(ReaderAccount::isAdmin).orElse(false);
        return new ManagementAccessDto(account.isPresent(), admin, admin && flags.isManagementWrites());
    }

    public ReaderAccount requireAdmin() {
        ReaderAccount account = current().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, SIGN_IN));
        if (!account.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, ADMINS);
        }
        return account;
    }

    public ReaderAccount requireWriter() {
        ReaderAccount account = requireAdmin();
        if (!flags.isManagementWrites()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, WRITES);
        }
        return account;
    }

    public void apply(ReaderAccount account) {
        if (account.getEmail() != null && settings.emailSet().contains(account.getEmail())) {
            account.setAdmin(true);
        }
    }

    public Optional<ReaderAccount> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return accounts.findByEmail(authentication.getName());
    }
}
