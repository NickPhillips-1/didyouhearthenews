package com.newsrater.controller;

import com.newsrater.dto.FeedItemDto;
import com.newsrater.ingest.IngestFeedService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feed")
public class FeedController {

    private final IngestFeedService ingestFeedService;

    public FeedController(IngestFeedService ingestFeedService) {
        this.ingestFeedService = ingestFeedService;
    }

    @GetMapping
    public List<FeedItemDto> list() {
        return ingestFeedService.list();
    }
}
