package com.newsrater.controller;

import com.newsrater.dto.WatchClipDto;
import com.newsrater.watch.WatchService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/watch")
public class WatchController {

    private final WatchService watchService;

    public WatchController(WatchService watchService) {
        this.watchService = watchService;
    }

    @GetMapping
    public List<WatchClipDto> list() {
        return watchService.shelf();
    }
}
