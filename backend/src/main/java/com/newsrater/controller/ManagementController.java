package com.newsrater.controller;

import com.newsrater.dto.ManagementAccessDto;
import com.newsrater.dto.ManagementActionRequest;
import com.newsrater.dto.ManagementActionResultDto;
import com.newsrater.dto.ManagementActivityFeedDto;
import com.newsrater.dto.ManagementActivityPageDto;
import com.newsrater.dto.ManagementArticleDto;
import com.newsrater.dto.ManagementBiasDto;
import com.newsrater.dto.ManagementChangePreviewDto;
import com.newsrater.dto.ManagementChangeRequest;
import com.newsrater.dto.ManagementChangeResultDto;
import com.newsrater.dto.ManagementClusterDetailDto;
import com.newsrater.dto.ManagementClusterDto;
import com.newsrater.dto.ManagementCoveragePageDto;
import com.newsrater.dto.ManagementDashboardDto;
import com.newsrater.dto.ManagementHealthDto;
import com.newsrater.dto.ManagementLiveCountsDto;
import com.newsrater.dto.ManagementNewsSourceDetailDto;
import com.newsrater.dto.ManagementOverviewDto;
import com.newsrater.dto.ManagementPreviewDto;
import com.newsrater.dto.ManagementQueueDto;
import com.newsrater.dto.ManagementReviewAnswerRequest;
import com.newsrater.dto.ManagementReviewAnswerResultDto;
import com.newsrater.dto.ManagementReviewPageDto;
import com.newsrater.dto.ManagementSeriesDto;
import com.newsrater.dto.ManagementSourceDto;
import com.newsrater.dto.ManagementSourcePageDto;
import com.newsrater.dto.ManagementStoryDetailDto;
import com.newsrater.dto.ManagementStoryPageDto;
import com.newsrater.management.ManagementActions;
import com.newsrater.management.ManagementActivityService;
import com.newsrater.management.ManagementChangeService;
import com.newsrater.management.ManagementCoverageService;
import com.newsrater.management.ManagementDashboardService;
import com.newsrater.management.ManagementEvents;
import com.newsrater.management.ManagementHealthService;
import com.newsrater.management.ManagementReviewService;
import com.newsrater.management.ManagementService;
import com.newsrater.management.ManagementSourceService;
import com.newsrater.management.ManagementStoryService;
import com.newsrater.management.StoryQuery;
import com.newsrater.model.ReaderAccount;
import com.newsrater.service.AdminGate;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Administrator monitor. Reads do not run clustering. Writes need the management-writes flag. */
@RestController
@RequestMapping("/api/management")
public class ManagementController {

    private static final int MAX_IDS = 200;

    private final AdminGate gate;
    private final ManagementService management;
    private final ManagementActions actions;
    private final ManagementEvents events;
    private final ManagementDashboardService dashboard;
    private final ManagementStoryService stories;
    private final ManagementChangeService changes;
    private final ManagementReviewService reviews;
    private final ManagementCoverageService coverage;
    private final ManagementSourceService sources;
    private final ManagementActivityService activity;
    private final ManagementHealthService health;

    public ManagementController(
            AdminGate gate,
            ManagementService management,
            ManagementActions actions,
            ManagementEvents events,
            ManagementDashboardService dashboard,
            ManagementStoryService stories,
            ManagementChangeService changes,
            ManagementReviewService reviews,
            ManagementCoverageService coverage,
            ManagementSourceService sources,
            ManagementActivityService activity,
            ManagementHealthService health) {
        this.gate = gate;
        this.management = management;
        this.actions = actions;
        this.events = events;
        this.dashboard = dashboard;
        this.stories = stories;
        this.changes = changes;
        this.reviews = reviews;
        this.coverage = coverage;
        this.sources = sources;
        this.activity = activity;
        this.health = health;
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

    @GetMapping("/dashboard")
    public ManagementDashboardDto dashboard() {
        gate.requireAdmin();
        return dashboard.dashboard();
    }

    @GetMapping("/counts")
    public ManagementLiveCountsDto counts() {
        gate.requireAdmin();
        return dashboard.counts();
    }

    @GetMapping("/stories")
    public ManagementStoryPageDto stories(
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String order,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String ids,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        gate.requireAdmin();
        return stories.page(new StoryQuery(
                filter, q, sort, order, instant(from, "from"), instant(to, "to"), source, ids(ids), page, size));
    }

    @GetMapping("/stories/{ref}")
    public ManagementStoryDetailDto story(@PathVariable String ref) {
        gate.requireAdmin();
        return stories.detail(ref);
    }

    @PostMapping("/changes/preview")
    public ManagementChangePreviewDto previewChange(@RequestBody ManagementChangeRequest request) {
        gate.requireAdmin();
        return changes.preview(request);
    }

    @PostMapping("/changes")
    public ManagementChangeResultDto applyChange(@RequestBody ManagementChangeRequest request) {
        ReaderAccount account = gate.requireWriter();
        return changes.apply(request, account.getEmail());
    }

    @PostMapping("/changes/{changeId}/undo")
    public ManagementChangeResultDto undoChange(@PathVariable long changeId) {
        ReaderAccount account = gate.requireWriter();
        return changes.undo(changeId, account.getEmail());
    }

    @GetMapping("/review-items")
    public ManagementReviewPageDto reviewItems(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int size) {
        gate.requireAdmin();
        return reviews.page(category, cursor, size);
    }

    /** An answer that changes the website needs the write flag; the service answers BLOCKED_READ_ONLY. */
    @PostMapping("/review-items/{itemId}/answer")
    public ManagementReviewAnswerResultDto answerReviewItem(
            @PathVariable String itemId, @RequestBody ManagementReviewAnswerRequest request) {
        ReaderAccount account = gate.requireAdmin();
        return reviews.answer(itemId, request, account.getEmail());
    }

    @GetMapping("/coverage")
    public ManagementCoveragePageDto coverage(
            @RequestParam(required = false) String view,
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        gate.requireAdmin();
        return coverage.page(view, filter, q, sort, page, size);
    }

    @GetMapping("/news-sources")
    public ManagementSourcePageDto newsSources(
            @RequestParam(required = false) String tab,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String order,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        gate.requireAdmin();
        return sources.page(tab, q, sort, order, page, size);
    }

    @GetMapping("/news-sources/{code}")
    public ManagementNewsSourceDetailDto newsSource(@PathVariable String code) {
        gate.requireAdmin();
        return sources.detail(code);
    }

    @PostMapping("/news-sources/{code}/approve")
    public ManagementNewsSourceDetailDto approveNewsSource(@PathVariable String code) {
        ReaderAccount account = gate.requireWriter();
        return sources.approve(code, account.getEmail());
    }

    @GetMapping("/recent-activity")
    public ManagementActivityFeedDto recentActivity(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String storyRef,
            @RequestParam(required = false) Boolean automatic,
            @RequestParam(required = false) String before,
            @RequestParam(defaultValue = "50") int size) {
        gate.requireAdmin();
        return activity.feed(category, q, storyRef, automatic, before, size);
    }

    @GetMapping("/health")
    public ManagementHealthDto health() {
        gate.requireAdmin();
        return health.health();
    }

    /** Story ids for the front-page filter, as the browser sends them: a comma-separated list. */
    private static Set<Long> ids(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Story ids must be numbers.");
            }
            if (ids.size() > MAX_IDS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name at most 200 stories.");
            }
        }
        return ids;
    }

    private static Instant instant(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + " must be an ISO-8601 time.");
        }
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
