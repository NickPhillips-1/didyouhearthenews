package com.newsrater.service;

import com.newsrater.repository.ReaderAccountRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/** Loads a reader by normalized email. This is not {@link AccountService}. */
public final class ReaderUserDetailsService implements UserDetailsService {

    private final ReaderAccountRepository accounts;

    public ReaderUserDetailsService(ReaderAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        return accounts.findByEmail(username)
                .map(account -> User.withUsername(account.getEmail())
                        .password(account.getPasswordHash())
                        .roles("READER")
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Email or password is incorrect."));
    }
}
