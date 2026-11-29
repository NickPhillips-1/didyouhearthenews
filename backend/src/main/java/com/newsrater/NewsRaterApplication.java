package com.newsrater;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class NewsRaterApplication {

    public static void main(String[] args) {
        SpringApplication.run(NewsRaterApplication.class, args);
    }
}
