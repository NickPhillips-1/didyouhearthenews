package com.newsrater.controller;

import com.newsrater.dto.AccountDto;
import com.newsrater.dto.LoginRequest;
import com.newsrater.dto.OnboardingRequest;
import com.newsrater.dto.SignupRequest;
import com.newsrater.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping(value = "/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountDto> signup(
            @RequestBody SignupRequest request,
            HttpServletRequest http,
            HttpServletResponse response) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.signup(request, http, response));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountDto login(
            @RequestBody LoginRequest request,
            HttpServletRequest http,
            HttpServletResponse response) {
        return accountService.login(request, http, response);
    }

    @GetMapping("/local-admin")
    public ResponseEntity<Void> localAdmin() {
        return accountService.localAdminLoginAvailable()
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PostMapping("/local-admin")
    public AccountDto localAdminLogin(HttpServletRequest http, HttpServletResponse response) {
        return accountService.localAdminLogin(http, response);
    }

    @GetMapping("/me")
    public ResponseEntity<AccountDto> me() {
        return accountService.current()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping(value = "/onboarding", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountDto onboarding(@RequestBody OnboardingRequest request) {
        return accountService.saveOnboarding(request);
    }

    @PostMapping(value = "/finish", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountDto finish() {
        return accountService.finish();
    }

    @PostMapping(value = "/logout", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        accountService.logout(request);
        return ResponseEntity.noContent().build();
    }
}
