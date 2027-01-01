package com.newsrater.service;

import com.newsrater.config.AdminSettings;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.AccountDto;
import com.newsrater.dto.LoginRequest;
import com.newsrater.dto.OnboardingRequest;
import com.newsrater.dto.SignupRequest;
import com.newsrater.model.Onboarding;
import com.newsrater.model.ReaderAccount;
import com.newsrater.repository.ReaderAccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {

    /**
     * Top-level desks in {@code frontend/src/app/topics.ts}, except For you ({@code all}).
     * Subtopic ids are rejected. {@code topicIds} are returned in this order.
     */
    static final List<String> DESKS = List.of(
            "technology",
            "economy",
            "business",
            "politics",
            "media");

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private static final String SIGN_IN = "Sign in to continue.";

    private static final String BAD_LOGIN = "Email or password is incorrect.";

    private static final String DUPLICATE = "That email is already registered.";

    private static final String BAD_EMAIL = "Enter a valid email.";

    private static final String BAD_PASSWORD = "Password must be 8 to 72 characters.";

    private static final String BAD_DESK = "That desk is not on the list.";

    private static final String LOCAL_ADMIN_OFF = "Local administrator login is off.";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ReaderAccountRepository accounts;

    private final PasswordEncoder passwordEncoder;

    private final AuthenticationManager authenticationManager;

    private final AdminGate adminGate;

    private final FeatureFlags flags;

    private final AdminSettings adminSettings;

    private final UserDetailsService users;

    private final SecurityContextRepository securityContexts = new HttpSessionSecurityContextRepository();

    public AccountService(
            ReaderAccountRepository accounts,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            AdminGate adminGate,
            FeatureFlags flags,
            AdminSettings adminSettings,
            UserDetailsService users) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.adminGate = adminGate;
        this.flags = flags;
        this.adminSettings = adminSettings;
        this.users = users;
    }

    @Transactional
    public AccountDto signup(SignupRequest request, HttpServletRequest http, HttpServletResponse response) {
        String email = normalizeEmail(request == null ? null : request.email());
        validateEmail(email);
        validatePassword(request == null ? null : request.password());
        if (accounts.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
        ReaderAccount account = new ReaderAccount(email, passwordEncoder.encode(request.password()));
        adminGate.apply(account);
        try {
            accounts.saveAndFlush(account);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
        Authentication authentication = authenticate(email, request.password());
        establish(authentication, http, response);
        return toDto(account);
    }

    @Transactional
    public AccountDto login(LoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        String email = normalizeEmail(request == null ? null : request.email());
        String password = request == null || request.password() == null ? "" : request.password();
        Authentication authentication = authenticate(email, password);
        establish(authentication, http, response);
        return current().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_LOGIN));
    }

    public boolean localAdminLoginAvailable() {
        return flags.isLocalAdminLogin() && adminSettings.firstEmail().isPresent();
    }

    /**
     * Signs in the first allowlisted administrator for local testing. Creates that
     * account when it is missing, and skips the desk step.
     */
    @Transactional
    public AccountDto localAdminLogin(HttpServletRequest http, HttpServletResponse response) {
        if (!localAdminLoginAvailable()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, LOCAL_ADMIN_OFF);
        }
        String email = adminSettings.firstEmail().orElseThrow();
        ReaderAccount account = accounts.findByEmail(email).orElseGet(() -> createLocalAdmin(email));
        adminGate.apply(account);
        account.setAdmin(true);
        account.setOnboarding(Onboarding.DONE.wire());
        accounts.save(account);
        UserDetails details = users.loadUserByUsername(email);
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                details.getUsername(), null, details.getAuthorities());
        establish(authentication, http, response);
        return toDto(account);
    }

    @Transactional(readOnly = true)
    public Optional<AccountDto> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isReader(authentication)) {
            return Optional.empty();
        }
        return accounts.findByEmail(authentication.getName()).map(this::toDto);
    }

    @Transactional
    public AccountDto saveOnboarding(OnboardingRequest request) {
        ReaderAccount account = requireAccount();
        List<String> requested = request == null || request.topicIds() == null ? List.of() : request.topicIds();
        Set<String> accepted = new LinkedHashSet<>();
        for (String topicId : requested) {
            if (topicId == null || !DESKS.contains(topicId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, BAD_DESK);
            }
            accepted.add(topicId);
        }
        account.getTopicIds().clear();
        account.getTopicIds().addAll(accepted);
        if (!Onboarding.DONE.wire().equals(account.getOnboarding())) {
            account.setOnboarding(Onboarding.READY.wire());
        }
        return toDto(accounts.save(account));
    }

    @Transactional
    public AccountDto finish() {
        ReaderAccount account = requireAccount();
        account.setOnboarding(Onboarding.DONE.wire());
        return toDto(accounts.save(account));
    }

    public void logout(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    private Authentication authenticate(String email, String password) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, password));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            return authentication;
        } catch (AuthenticationException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_LOGIN);
        }
    }

    private void establish(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        if (request.getSession(false) == null) {
            request.getSession(true);
        }
        request.changeSessionId();
        securityContexts.saveContext(context, request, response);
    }

    private ReaderAccount requireAccount() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isReader(authentication)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, SIGN_IN);
        }
        return accounts.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, SIGN_IN));
    }

    private static boolean isReader(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private AccountDto toDto(ReaderAccount account) {
        List<String> topicIds = DESKS.stream().filter(account.getTopicIds()::contains).toList();
        return new AccountDto(account.getEmail(), account.getOnboarding(), topicIds);
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static void validateEmail(String email) {
        if (email.isEmpty() || email.length() > 255 || !EMAIL.matcher(email).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, BAD_EMAIL);
        }
    }

    private static void validatePassword(String password) {
        int length = password == null ? 0 : password.length();
        if (length < 8 || length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, BAD_PASSWORD);
        }
    }

    private ReaderAccount createLocalAdmin(String email) {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ReaderAccount created = new ReaderAccount(email, passwordEncoder.encode(secret));
        created.setAdmin(true);
        created.setOnboarding(Onboarding.DONE.wire());
        try {
            return accounts.saveAndFlush(created);
        } catch (DataIntegrityViolationException ex) {
            return accounts.findByEmail(email)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE));
        }
    }
}
