package com.newsrater.repository;

import com.newsrater.model.ReaderAccount;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReaderAccountRepository extends JpaRepository<ReaderAccount, Long> {

    Optional<ReaderAccount> findByEmail(String email);

    boolean existsByEmail(String email);
}
