package com.newsrater.controller;

import com.newsrater.dto.ManagementAccessDto;
import com.newsrater.dto.ManagementActionRequest;
import com.newsrater.dto.ManagementActionResultDto;
import com.newsrater.dto.ManagementActivityPageDto;
import com.newsrater.dto.ManagementArticleDto;
import com.newsrater.dto.ManagementBiasDto;
import com.newsrater.dto.ManagementClusterDetailDto;
import com.newsrater.dto.ManagementClusterDto;
import com.newsrater.dto.ManagementOverviewDto;
import com.newsrater.dto.ManagementPreviewDto;
import com.newsrater.dto.ManagementQueueDto;
import com.newsrater.dto.ManagementSeriesDto;
import com.newsrater.dto.ManagementSourceDto;
import com.newsrater.management.ManagementActions;
import com.newsrater.management.ManagementEvents;
import com.newsrater.management.ManagementService;
import com.newsrater.model.ReaderAccount;
import com.newsrater.service.AdminGate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Administrator monitor. Reads do not run clustering. Writes need the management-writes flag. */
@RestController
@RequestMapping("/api/management")
public class ManagementController {

    private final AdminGate gate;
    private final ManagementService management;
    private final ManagementActions actions;
    private final ManagementEvents events;

    public ManagementController(
            AdminGate gate,
            ManagementService management,
            ManagementActions actions,
            ManagementEvents events) {
        this.gate = gate;
        this.management = management;
        this.actions = actions;
        this.events = events;
    }

    @GetMapping("/access")
    public ManagementAccessDto access() {
        return gate.access();
    }

    @GetMapping("/overview")
    public ManagementOverviewDto overview() {
        gate.requireAdmin();
        return management.overview();
    }

    @GetMapping("/clusters")
    public List<ManagementClusterDto> clusters() {
        gate.requireAdmin();
        return management.clusters();
    }

    @GetMapping("/clusters/{eventId}")
    public ManagementClusterDetailDto cluster(@PathVariable long eventId) {
        gate.requireAdmin();
        return management.cluster(eventId);
    }

    @GetMapping("/articles/{articleId}")
    public ManagementArticleDto article(@PathVariable long articleId) {
        gate.requireAdmin();
        return management.article(articleId);
    }

    @GetMapping("/bias")
    public List<ManagementBiasDto> bias() {
        gate.requireAdmin();
        return management.bias();
    }

    @GetMapping("/bias/{eventId}")
    public ManagementBiasDto bias(@PathVariable long eventId) {
        gate.requireAdmin();
        return management.bias(eventId);
    }

    @GetMapping("/sources")
    public List<ManagementSourceDto> sources() {
        gate.requireAdmin();
        return management.sources();
    }

    @GetMapping("/queue")
    public ManagementQueueDto queue(@RequestParam(required = false) String kind) {
        gate.requireAdmin();
        return management.queue(kind);
    }

    @GetMapping("/activity")
    public ManagementActivityPageDto activity(
            @RequestParam(required = false) Long before,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String q) {
        gate.requireAdmin();
        return management.activity(before, action, q);
    }

    @GetMapping("/series")
    public ManagementSeriesDto series(
            @RequestParam(defaultValue = "day") String range,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        gate.requireAdmin();
        Instant end = to == null || to.isBlank() ? Instant.now() : Instant.parse(to);
        Instant start = from == null || from.isBlank() ? start(range, end) : Instant.parse(from);
        return management.series(start, end);
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestHeader(value = "Last-Event-ID", required = false) String last) {
        gate.requireAdmin();
        return events.open(last);
    }

    @PostMapping("/preview")
    public ManagementPreviewDto preview(@RequestBody ManagementActionRequest request) {
        gate.requireWriter();
        return actions.preview(request);
    }

    @PostMapping("/actions")
    public ManagementActionResultDto apply(@RequestBody ManagementActionRequest request) {
        ReaderAccount account = gate.requireWriter();
        return actions.apply(request, account.getEmail());
    }

    @PostMapping("/actions/{actionKey}/reverse")
    public ManagementActionResultDto reverse(@PathVariable long actionKey) {
        ReaderAccount account = gate.requireWriter();
        return actions.reverse(actionKey, account.getEmail());
    }

    private static Instant start(String range, Instant end) {
        return switch (range) {
            case "hour" -> end.minus(1, ChronoUnit.HOURS);
            case "week" -> end.minus(7, ChronoUnit.DAYS);
            case "month" -> end.minus(30, ChronoUnit.DAYS);
            default -> end.minus(1, ChronoUnit.DAYS);
        };
    }
}
