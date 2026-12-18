package com.newsrater.management;

import com.newsrater.cluster.ClusterPublisher;
import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.cluster.ClusterStore;
import com.newsrater.cluster.CorrectionRecorder;
import com.newsrater.cluster.ReviewContext;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.ManagementChangePreviewDto;
import com.newsrater.dto.ManagementChangeRequest;
import com.newsrater.dto.ManagementChangeResultDto;
import com.newsrater.dto.ManagementStoryImpactDto;
import com.newsrater.model.Article;
import com.newsrater.service.BiasDistributionService;
import com.newsrater.service.StoryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Administrative changes on the Stories page. A preview answers what readers would see before and after;
 * apply re-checks the same plan, writes the change and its record in one transaction, and grouping
 * changes go through {@link ClusterReviewService} so the original decision is kept. Combine and separate
 * cannot be undone; every other change can while the story still looks the way the change left it.
 */
@Service
public class ManagementChangeService {

    static final Set<String> SUPPORTED = Set.of(
            "ADD_ARTICLE", "REMOVE_ARTICLE", "MOVE_ARTICLE", "COMBINE_STORIES", "SEPARATE_ARTICLES",
            "EDIT_HEADLINE", "PUBLISH_STORY", "HIDE_STORY", "APPROVE_ARTICLE", "REJECT_ARTICLE");
    static final Set<String> REVERSIBLE = Set.of(
            "ADD_ARTICLE", "REMOVE_ARTICLE", "MOVE_ARTICLE", "EDIT_HEADLINE", "PUBLISH_STORY", "HIDE_STORY",
            "APPROVE_ARTICLE", "REJECT_ARTICLE");
    static final Set<String> ORIGINS = Set.of("STORY_PAGE", "NEEDS_REVIEW", "NEWS_SOURCES");

    private final ManagementIndex index;
    private final ClusterStore clusters;
    private final ClusterReviewService reviews;
    private final ClusterPublisher publisher;
    private final CorrectionRecorder corrections;
    private final StoryService stories;
    private final BiasDistributionService bias;
    private final ChangeLog log;
    private final FeatureFlags flags;
    private final ApplicationEventPublisher events;
    private final JdbcTemplate jdbc;

    public ManagementChangeService(
            ManagementIndex index,
            ClusterStore clusters,
            ClusterReviewService reviews,
            ClusterPublisher publisher,
            CorrectionRecorder corrections,
            StoryService stories,
            BiasDistributionService bias,
            ChangeLog log,
            FeatureFlags flags,
            ApplicationEventPublisher events,
            JdbcTemplate jdbc) {
        this.index = index;
        this.clusters = clusters;
        this.reviews = reviews;
        this.publisher = publisher;
        this.corrections = corrections;
        this.stories = stories;
        this.bias = bias;
        this.log = log;
        this.flags = flags;
        this.events = events;
        this.jdbc = jdbc;
    }

    /** The {@code ManagementChangeKind} of a stored action, including the names legacy endpoints wrote. */
    static String kindOf(String action) {
        if (action == null) {
            return null;
        }
        return switch (action) {
            case "REASSIGN" -> "MOVE_ARTICLE";
            case "APPROVE" -> "APPROVE_ARTICLE";
            case "REJECT" -> "REJECT_ARTICLE";
            case "MERGE" -> "COMBINE_STORIES";
            case "SPLIT" -> "SEPARATE_ARTICLES";
            case "OUTLET_BIAS" -> "SET_LEAN";
            case "REVERSE" -> "UNDO";
            case "ADD_ARTICLE", "REMOVE_ARTICLE", "MOVE_ARTICLE", "COMBINE_STORIES", "SEPARATE_ARTICLES",
                    "EDIT_HEADLINE", "PUBLISH_STORY", "HIDE_STORY", "APPROVE_ARTICLE", "REJECT_ARTICLE",
                    "CONFIRM_ARTICLE", "MARK_DIFFERENT", "NOT_SURE", "SET_LEAN", "UNDO", "RECALCULATE",
                    "RETRY" -> action;
            default -> null;
        };
    }

    public ManagementChangePreviewDto preview(ManagementChangeRequest request) {
        Plan plan = plan(request, index.snapshot());
        String blocked = plan.blocked != null ? plan.blocked : flags.isManagementWrites() ? null : "READ_ONLY";
        return new ManagementChangePreviewDto(
                plan.kind,
                blocked == null,
                blocked,
                plan.visible(),
                plan.story,
                plan.other);
    }

    @Transactional
    public ManagementChangeResultDto apply(ManagementChangeRequest request, String actor) {
        return apply(request, actor, null, null);
    }

    /** Applies a change; {@code reviewItem} and {@code answer} are set when a Needs review answer made it. */
    @Transactional
    public ManagementChangeResultDto apply(ManagementChangeRequest request, String actor, String reviewItem,
                                           String answer) {
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give a reason for the change.");
        }
        Plan plan = plan(request, index.snapshot());
        if (plan.blocked != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, plan.blocked);
        }
        String origin = origin(request.origin());
        String reason = request.reason().trim();
        Map<String, String> undo = new LinkedHashMap<>();
        List<Long> articleKeys = plan.member == null ? List.of() : List.of(plan.member.articleKey());
        List<Long> storyKeys = keys(plan.subject == null ? null : plan.subject.storyKey(),
                plan.target == null ? null : plan.target.storyKey());
        List<Long> eventKeys = keys(plan.subject == null ? null : plan.subject.eventKey(),
                plan.target == null ? null : plan.target.eventKey());
        String previous = null;
        String updated = null;
        switch (plan.kind) {
            case "ADD_ARTICLE", "MOVE_ARTICLE", "REMOVE_ARTICLE", "APPROVE_ARTICLE", "REJECT_ARTICLE" -> {
                ClusterStore.Membership member = plan.member;
                undo.put("membership", Long.toString(member.membershipKey()));
                undo.put("state", member.state());
                undo.put("event", member.eventKey() == null ? null : Long.toString(member.eventKey()));
                undo.put("veto", member.veto());
                undo.put("duplicate", member.duplicateOf() == null ? null : Long.toString(member.duplicateOf()));
                previous = articleState(member.state());
                updated = switch (plan.kind) {
                    case "REMOVE_ARTICLE", "REJECT_ARTICLE" -> "REJECTED";
                    default -> "GROUPED";
                };
                if ("ADD_ARTICLE".equals(plan.kind) || "MOVE_ARTICLE".equals(plan.kind)) {
                    ManagementIndex.Entry from = index.snapshot().byEvent(member.eventKey());
                    previous = from == null ? previous : from.ref();
                    updated = plan.destination().ref();
                    undo.put("to", Long.toString(plan.destination().eventKey()));
                    eventKeys = keys(member.eventKey(), plan.destination().eventKey());
                    storyKeys = keys(from == null ? null : from.storyKey(), plan.destination().storyKey());
                }
            }
            case "COMBINE_STORIES" -> {
                previous = plan.target.ref();
                updated = plan.subject.ref();
            }
            case "SEPARATE_ARTICLES" -> {
                previous = plan.subject.ref();
                articleKeys = List.copyOf(plan.separating);
            }
            case "EDIT_HEADLINE" -> {
                previous = plan.subject.headline();
                updated = plan.headline;
                undo.put("story", plan.subject.storyKey() == null ? null : Long.toString(plan.subject.storyKey()));
                undo.put("event", plan.subject.eventKey() == null ? null : Long.toString(plan.subject.eventKey()));
                undo.put("override", plan.priorOverride);
                undo.put("title", plan.subject.headline());
            }
            case "HIDE_STORY" -> {
                previous = "PUBLISHED";
                updated = "HIDDEN";
                undo.put("story", Long.toString(plan.subject.storyKey()));
            }
            case "PUBLISH_STORY" -> {
                previous = "HIDDEN";
                updated = "PUBLISHED";
                undo.put("story", Long.toString(plan.subject.storyKey()));
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported change.");
        }
        boolean reversible = REVERSIBLE.contains(plan.kind);
        long changeId = log.insert(new ChangeLog.Entry(actor, plan.kind, previous, updated, reason, articleKeys,
                storyKeys, eventKeys, reversible, origin, undo, null));
        ReviewContext context = new ReviewContext(changeId, origin, reviewItem, answer, reason);
        String otherRef = null;
        switch (plan.kind) {
            case "ADD_ARTICLE", "MOVE_ARTICLE" -> {
                must(reviews.adminAssign(plan.member.membershipKey(), plan.destination().eventKey(), actor, plan.kind,
                        context));
                otherRef = plan.member.eventKey() == null ? null : refOf(plan.member.eventKey());
            }
            case "REMOVE_ARTICLE", "REJECT_ARTICLE" -> must(reviews.reject(plan.member.membershipKey(), actor, context));
            case "APPROVE_ARTICLE" -> must(reviews.approve(plan.member.membershipKey(), actor, context));
            case "COMBINE_STORIES" -> must(reviews.merge(plan.subject.eventKey(), plan.target.eventKey(), actor, context));
            case "SEPARATE_ARTICLES" -> {
                Long created = reviews.split(plan.subject.eventKey(), List.copyOf(plan.separating), actor, context);
                must(created != null);
                otherRef = refOf(created);
                clustersEventKeys(changeId, plan.subject.eventKey(), created);
            }
            case "EDIT_HEADLINE" -> {
                if (plan.subject.eventKey() != null && "CLUSTERED".equals(plan.subject.origin())) {
                    clusters.setTitleOverride(plan.subject.eventKey(), plan.headline);
                }
                if (plan.subject.storyKey() != null) {
                    stories.setTitle(plan.subject.storyKey(), plan.headline);
                }
                events.publishEvent(new ManagementChanged("HEADLINE_EDITED", "CORRECTIONS", plan.subject.ref(), null, null));
            }
            case "HIDE_STORY" -> {
                must(stories.setHidden(plan.subject.storyKey(), true, actor));
                events.publishEvent(new ManagementChanged("STORY_HIDDEN", "CORRECTIONS", plan.subject.ref(), null, null));
            }
            case "PUBLISH_STORY" -> {
                must(stories.setHidden(plan.subject.storyKey(), false, actor));
                events.publishEvent(new ManagementChanged("STORY_SHOWN", "CORRECTIONS", plan.subject.ref(), null, null));
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported change.");
        }
        index.changed();
        String storyRef = plan.subject.eventKey() != null && !"MOVE_ARTICLE".equals(plan.kind)
                ? refOf(plan.subject.eventKey()) : plan.subject.ref();
        if ("MOVE_ARTICLE".equals(plan.kind)) {
            storyRef = refOf(plan.destination().eventKey());
        }
        return new ManagementChangeResultDto(changeId, reversible, storyRef, otherRef);
    }

    @Transactional
    public ManagementChangeResultDto undo(long changeId, String actor) {
        ChangeLog.Row row = log.load(changeId);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Change not found");
        }
        if (row.origin() == null || !row.reversible() || row.reversed() || !REVERSIBLE.contains(row.kind())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NOT_REVERSIBLE");
        }
        Map<String, String> undo = row.undo();
        String storyRef;
        String otherRef = null;
        switch (row.kind()) {
            case "ADD_ARTICLE", "MOVE_ARTICLE", "REMOVE_ARTICLE", "APPROVE_ARTICLE", "REJECT_ARTICLE" -> {
                long membershipKey = Long.parseLong(undo.get("membership"));
                ClusterStore.Membership now = clusters.membership(membershipKey).orElse(null);
                String expectedState = switch (row.kind()) {
                    case "REMOVE_ARTICLE", "REJECT_ARTICLE" -> "REJECTED";
                    default -> "APPROVED";
                };
                Long expectedEvent = "ADD_ARTICLE".equals(row.kind()) || "MOVE_ARTICLE".equals(row.kind())
                        ? Long.valueOf(undo.get("to")) : number(undo.get("event"));
                if (now == null || !expectedState.equals(now.state()) || !Objects.equals(expectedEvent, now.eventKey())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "STORY_CHANGED");
                }
                Long priorEvent = number(undo.get("event"));
                String priorState = undo.get("state");
                if (priorEvent == null) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "NOT_REVERSIBLE");
                }
                must(reviews.restore(membershipKey, priorEvent, priorState, undo.get("veto"),
                        number(undo.get("duplicate")), actor));
                storyRef = refOf(priorEvent);
                if (!Objects.equals(priorEvent, now.eventKey())) {
                    otherRef = refOf(now.eventKey());
                }
            }
            case "EDIT_HEADLINE" -> {
                Long storyKey = number(undo.get("story"));
                Long eventKey = number(undo.get("event"));
                String current = storyKey == null ? null : currentTitle(storyKey);
                if (storyKey != null && !Objects.equals(current, row.updated())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "STORY_CHANGED");
                }
                if (eventKey != null) {
                    clusters.setTitleOverride(eventKey, undo.get("override"));
                }
                if (storyKey != null) {
                    if (eventKey != null && undo.get("override") == null) {
                        publisher.retitle(eventKey);
                    } else {
                        stories.setTitle(storyKey, undo.get("override") != null ? undo.get("override") : undo.get("title"));
                    }
                }
                storyRef = storyKey != null ? Refs.story(storyKey) : Refs.event(eventKey);
                events.publishEvent(new ManagementChanged("HEADLINE_EDITED", "CORRECTIONS", storyRef, null, null));
            }
            case "HIDE_STORY", "PUBLISH_STORY" -> {
                long storyKey = Long.parseLong(undo.get("story"));
                boolean hide = "PUBLISH_STORY".equals(row.kind());
                if (!stories.setHidden(storyKey, hide, actor)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "STORY_CHANGED");
                }
                storyRef = Refs.story(storyKey);
                events.publishEvent(new ManagementChanged(hide ? "STORY_HIDDEN" : "STORY_SHOWN", "CORRECTIONS",
                        storyRef, null, null));
            }
            default -> throw new ResponseStatusException(HttpStatus.CONFLICT, "NOT_REVERSIBLE");
        }
        log.markReversed(changeId);
        corrections.reverse(changeId);
        clusters.reverseLessonsForAction(changeId);
        long undoKey = log.insert(new ChangeLog.Entry(actor, "UNDO", row.updated(), row.previous(),
                "Undo " + changeId, keysOf(row.articleKeys()), keysOf(row.storyKeys()), keysOf(row.eventKeys()),
                false, row.origin(), Map.of(), changeId));
        index.changed();
        return new ManagementChangeResultDto(undoKey, false, storyRef, otherRef);
    }

    private Plan plan(ManagementChangeRequest request, ManagementIndex.Snapshot snapshot) {
        if (request == null || request.kind() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown change.");
        }
        String kind = request.kind().trim();
        if (!SUPPORTED.contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported change.");
        }
        if (request.storyRef() == null || Refs.parse(request.storyRef()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the story.");
        }
        Plan plan = new Plan(kind);
        plan.subject = ManagementStoryService.resolve(snapshot, request.storyRef());
        if (plan.subject == null) {
            plan.blocked = "STORY_CHANGED";
            plan.story = empty(request.storyRef());
            return plan;
        }
        if (request.targetStoryRef() != null && !request.targetStoryRef().isBlank()) {
            if (Refs.parse(request.targetStoryRef()) == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the other story.");
            }
            plan.target = ManagementStoryService.resolve(snapshot, request.targetStoryRef());
        }
        if (request.articleId() != null) {
            plan.member = clusters.membershipOfArticle(request.articleId()).orElse(null);
            plan.memberHeadline = headline(request.articleId());
        }
        List<Article> before = plain(plan.subject);
        List<Article> after = new ArrayList<>(before);
        String headlineAfter = plan.subject.headline();
        String statusAfter = plan.subject.status();
        boolean clustered = "CLUSTERED".equals(plan.subject.origin()) && plan.subject.eventKey() != null;
        switch (kind) {
            case "ADD_ARTICLE", "MOVE_ARTICLE" -> {
                ManagementIndex.Entry destination = "MOVE_ARTICLE".equals(kind) ? plan.target : plan.subject;
                if (!clustered || destination == null || !"CLUSTERED".equals(destination.origin())
                        || destination.eventKey() == null) {
                    plan.blocked = destination == null && "MOVE_ARTICLE".equals(kind) ? "STORY_CHANGED" : "MANUAL_STORY";
                    break;
                }
                if (plan.member == null || clusters.loadFeatures(plan.member.articleKey()) == null) {
                    plan.blocked = "NOT_PROCESSED";
                    break;
                }
                if ("MOVE_ARTICLE".equals(kind)) {
                    if (!Objects.equals(plan.member.eventKey(), plan.subject.eventKey())) {
                        plan.blocked = "NOT_IN_STORY";
                        break;
                    }
                    if (Objects.equals(destination.eventKey(), plan.subject.eventKey())) {
                        plan.blocked = "SAME_STORY";
                        break;
                    }
                } else if (Objects.equals(plan.member.eventKey(), destination.eventKey())
                        && "APPROVED".equals(plan.member.state())) {
                    plan.blocked = "ALREADY_IN_STORY";
                    break;
                }
                plan.destinationEntry = destination;
                Article moving = publicArticleFor(snapshot, plan.member, plan.memberHeadline);
                ManagementIndex.Entry from = snapshot.byEvent(plan.member.eventKey());
                if ("MOVE_ARTICLE".equals(kind)) {
                    plan.story = impact(snapshot, plan.subject, without(before, plan.member), plan.subject.headline(),
                            statusFor(plan.subject, without(before, plan.member)));
                    List<Article> destinationAfter = with(plain(destination), moving);
                    plan.other = impact(snapshot, destination, destinationAfter, destination.headline(),
                            statusFor(destination, destinationAfter));
                    plan.blocked = null;
                    return plan;
                }
                after = with(before, moving);
                if (from != null && !Objects.equals(from.eventKey(), plan.subject.eventKey())
                        && "APPROVED".equals(plan.member.state())) {
                    List<Article> fromAfter = without(plain(from), plan.member);
                    plan.other = impact(snapshot, from, fromAfter, from.headline(), statusFor(from, fromAfter));
                }
                statusAfter = statusFor(plan.subject, after);
            }
            case "REMOVE_ARTICLE" -> {
                if (!clustered) {
                    plan.blocked = "MANUAL_STORY";
                    break;
                }
                if (plan.member == null || !Objects.equals(plan.member.eventKey(), plan.subject.eventKey())
                        || !"APPROVED".equals(plan.member.state())) {
                    plan.blocked = "NOT_IN_STORY";
                    break;
                }
                after = without(before, plan.member);
                statusAfter = statusFor(plan.subject, after);
            }
            case "APPROVE_ARTICLE", "REJECT_ARTICLE" -> {
                if (!clustered) {
                    plan.blocked = "MANUAL_STORY";
                    break;
                }
                if (plan.member == null || !Objects.equals(plan.member.eventKey(), plan.subject.eventKey())
                        || !"PENDING".equals(plan.member.state())) {
                    plan.blocked = "NOT_IN_STORY";
                    break;
                }
                if ("APPROVE_ARTICLE".equals(kind)) {
                    if (!clusters.granted(plan.member.publisherCode())) {
                        plan.blocked = "SOURCE_NOT_APPROVED";
                        break;
                    }
                    after = with(before, publicArticleFor(snapshot, plan.member, plan.memberHeadline));
                    statusAfter = statusFor(plan.subject, after);
                }
            }
            case "COMBINE_STORIES" -> {
                if (plan.target == null) {
                    plan.blocked = "STORY_CHANGED";
                    break;
                }
                if (!clustered || !"CLUSTERED".equals(plan.target.origin()) || plan.target.eventKey() == null) {
                    plan.blocked = "MANUAL_STORY";
                    break;
                }
                if (Objects.equals(plan.target.eventKey(), plan.subject.eventKey())) {
                    plan.blocked = "SAME_STORY";
                    break;
                }
                after = new ArrayList<>(before);
                after.addAll(plain(plan.target));
                statusAfter = statusFor(plan.subject, after);
                plan.other = impact(snapshot, plan.target, List.of(), plan.target.headline(),
                        plan.target.storyKey() == null ? "NOT_PUBLISHED" : "REMOVED");
            }
            case "SEPARATE_ARTICLES" -> {
                if (!clustered) {
                    plan.blocked = "MANUAL_STORY";
                    break;
                }
                List<Long> ids = request.articleIds() == null ? List.of() : request.articleIds();
                if (ids.isEmpty()) {
                    plan.blocked = "NO_ARTICLES_SELECTED";
                    break;
                }
                List<ClusterStore.Membership> leaving = new ArrayList<>();
                for (Long id : new LinkedHashSet<>(ids)) {
                    Optional<ClusterStore.Membership> found = id == null ? Optional.empty() : clusters.membershipOfArticle(id);
                    if (found.isEmpty() || !Objects.equals(found.get().eventKey(), plan.subject.eventKey())
                            || !"APPROVED".equals(found.get().state())) {
                        plan.blocked = "NOT_IN_STORY";
                        break;
                    }
                    leaving.add(found.get());
                }
                if (plan.blocked != null) {
                    break;
                }
                plan.separating = leaving.stream().map(ClusterStore.Membership::articleKey).toList();
                List<Article> leavingPublic = new ArrayList<>();
                after = new ArrayList<>(before);
                for (ClusterStore.Membership member : leaving) {
                    Article shown = find(before, member);
                    if (shown != null) {
                        after.remove(shown);
                        leavingPublic.add(shown);
                    }
                }
                statusAfter = statusFor(plan.subject, after);
                String newHeadline = headline(leaving.get(0).articleKey());
                plan.other = new ManagementStoryImpactDto(
                        null, null, newHeadline, "NOT_PUBLISHED",
                        leavingPublic.isEmpty() ? "NOT_PUBLISHED" : "PUBLISHED",
                        0, leavingPublic.size(), 0, sources(snapshot, leavingPublic).size(),
                        bias.compute(List.of(), snapshot.proposals()),
                        bias.compute(leavingPublic, snapshot.proposals()),
                        List.copyOf(sources(snapshot, leavingPublic)), List.of());
            }
            case "EDIT_HEADLINE" -> {
                String headline = request.headline() == null ? "" : request.headline().trim();
                if (headline.isEmpty()) {
                    plan.blocked = "EMPTY_HEADLINE";
                    break;
                }
                if (plan.subject.storyKey() == null && !clustered) {
                    plan.blocked = "NOT_PUBLISHED";
                    break;
                }
                plan.headline = headline;
                headlineAfter = headline;
                plan.priorOverride = clustered ? override(plan.subject.eventKey()) : null;
            }
            case "HIDE_STORY" -> {
                if ("HIDDEN".equals(plan.subject.status())) {
                    plan.blocked = "ALREADY_HIDDEN";
                } else if (!plan.subject.published() || plan.subject.storyKey() == null) {
                    plan.blocked = "NOT_PUBLISHED";
                } else {
                    statusAfter = "HIDDEN";
                }
            }
            case "PUBLISH_STORY" -> {
                if ("HIDDEN".equals(plan.subject.status())) {
                    statusAfter = "PUBLISHED";
                } else if ("NOT_PUBLISHED".equals(plan.subject.status())) {
                    plan.blocked = "NOT_PUBLISHED";
                } else {
                    plan.blocked = "NOT_HIDDEN";
                }
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported change.");
        }
        plan.story = impact(snapshot, plan.subject, after, headlineAfter, statusAfter);
        return plan;
    }

    private ManagementStoryImpactDto impact(
            ManagementIndex.Snapshot snapshot,
            ManagementIndex.Entry entry,
            List<Article> after,
            String headlineAfter,
            String statusAfter) {
        List<Article> before = plain(entry);
        Set<String> sourcesBefore = sources(snapshot, before);
        Set<String> sourcesAfter = sources(snapshot, after);
        List<String> added = new ArrayList<>(sourcesAfter);
        added.removeAll(sourcesBefore);
        List<String> removed = new ArrayList<>(sourcesBefore);
        removed.removeAll(sourcesAfter);
        return new ManagementStoryImpactDto(
                entry.ref(),
                entry.headline(),
                headlineAfter,
                entry.status(),
                statusAfter,
                before.size(),
                after.size(),
                sourcesBefore.size(),
                sourcesAfter.size(),
                bias.compute(before, snapshot.proposals()),
                bias.compute(after, snapshot.proposals()),
                List.copyOf(added),
                List.copyOf(removed));
    }

    private ManagementStoryImpactDto empty(String ref) {
        BiasDistributionDto none = bias.compute(List.of(), Map.of());
        return new ManagementStoryImpactDto(ref, null, null, "NOT_PUBLISHED", "NOT_PUBLISHED", 0, 0, 0, 0, none, none,
                List.of(), List.of());
    }

    private static String statusFor(ManagementIndex.Entry entry, List<Article> after) {
        if ("HIDDEN".equals(entry.status())) {
            return after.isEmpty() && "CLUSTERED".equals(entry.origin()) ? "REMOVED" : "HIDDEN";
        }
        if (after.isEmpty() && "CLUSTERED".equals(entry.origin())) {
            return entry.storyKey() == null ? "NOT_PUBLISHED" : "REMOVED";
        }
        return "PUBLISHED";
    }

    private static List<Article> plain(ManagementIndex.Entry entry) {
        return new ArrayList<>(entry.articles().stream().map(ManagementIndex.PublicArticle::article).toList());
    }

    private List<Article> without(List<Article> articles, ClusterStore.Membership member) {
        List<Article> copy = new ArrayList<>(articles);
        Article shown = find(copy, member);
        if (shown != null) {
            copy.remove(shown);
        }
        return copy;
    }

    private List<Article> with(List<Article> articles, Article added) {
        List<Article> copy = new ArrayList<>(articles);
        if (added != null) {
            copy.add(added);
        }
        return copy;
    }

    private Article find(List<Article> articles, ClusterStore.Membership member) {
        String url = clusters.canonicalUrl(member.articleKey());
        if (url == null) {
            return null;
        }
        for (Article article : articles) {
            if (url.equals(article.getUrl())) {
                return article;
            }
        }
        return null;
    }

    /** The public article a grouped member becomes, or null when it would stay off the public story. */
    private Article publicArticleFor(ManagementIndex.Snapshot snapshot, ClusterStore.Membership member, String headline) {
        String url = clusters.canonicalUrl(member.articleKey());
        if (url == null || url.isBlank() || headline == null || headline.isBlank()
                || !clusters.granted(member.publisherCode())) {
            return null;
        }
        return snapshot.articleFor(url, headline);
    }

    private static Set<String> sources(ManagementIndex.Snapshot snapshot, List<Article> articles) {
        Set<String> names = new LinkedHashSet<>();
        for (Article article : articles) {
            names.add(snapshot.sourceName(article));
        }
        return names;
    }

    private String headline(long articleKey) {
        List<String> rows = clustersJdbcHeadline(articleKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<String> clustersJdbcHeadline(long articleKey) {
        return jdbc.queryForList("""
                SELECT COALESCE(fa.headline, f.headline)
                FROM ingest.dim_article a
                LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                WHERE a.article_key = ?
                """, String.class, articleKey);
    }

    private String override(Long eventKey) {
        if (eventKey == null) {
            return null;
        }
        ClusterStore.EventHeader header = clusters.eventHeader(eventKey);
        return header == null ? null : header.titleOverride();
    }

    private String currentTitle(long storyKey) {
        List<String> rows = jdbc.queryForList(
                "SELECT title FROM PUBLIC.dim_story WHERE story_key = ?", String.class, storyKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void clustersEventKeys(long changeId, long original, long created) {
        jdbc.update("UPDATE cluster.fact_admin_action SET event_keys = ? WHERE action_key = ?",
                original + "," + created, changeId);
    }

    private String refOf(Long eventKey) {
        if (eventKey == null) {
            return null;
        }
        Long storyKey = clusters.storyKey(eventKey);
        return storyKey != null && clusters.storyExists(storyKey) ? Refs.story(storyKey) : Refs.event(eventKey);
    }

    private static String articleState(String state) {
        if (state == null) {
            return null;
        }
        return switch (state) {
            case "APPROVED" -> "GROUPED";
            case "PENDING" -> "WAITING";
            default -> "REJECTED";
        };
    }

    private static String origin(String origin) {
        return origin != null && ORIGINS.contains(origin) ? origin : "STORY_PAGE";
    }

    private static void must(boolean applied) {
        if (!applied) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "STORY_CHANGED");
        }
    }

    private static List<Long> keys(Long first, Long second) {
        List<Long> keys = new ArrayList<>();
        if (first != null) {
            keys.add(first);
        }
        if (second != null && !second.equals(first)) {
            keys.add(second);
        }
        return keys;
    }

    private static List<Long> keysOf(String raw) {
        List<Long> keys = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return keys;
        }
        for (String part : raw.split(",")) {
            Long key = number(part.trim());
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    private static Long number(String value) {
        if (value == null || value.isBlank() || value.length() > 18 || !value.chars().allMatch(Character::isDigit)) {
            return null;
        }
        return Long.parseLong(value);
    }

    private static final class Plan {
        final String kind;
        String blocked;
        ManagementIndex.Entry subject;
        ManagementIndex.Entry target;
        ManagementIndex.Entry destinationEntry;
        ClusterStore.Membership member;
        String memberHeadline;
        List<Long> separating = List.of();
        String headline;
        String priorOverride;
        ManagementStoryImpactDto story;
        ManagementStoryImpactDto other;

        Plan(String kind) {
            this.kind = kind;
        }

        ManagementIndex.Entry destination() {
            return destinationEntry != null ? destinationEntry : subject;
        }

        boolean visible() {
            return changed(story) || changed(other);
        }

        private static boolean changed(ManagementStoryImpactDto impact) {
            if (impact == null) {
                return false;
            }
            boolean readable = "PUBLISHED".equals(impact.statusBefore()) || "PUBLISHED".equals(impact.statusAfter());
            return readable && (!Objects.equals(impact.statusBefore(), impact.statusAfter())
                    || !Objects.equals(impact.headlineBefore(), impact.headlineAfter())
                    || impact.articlesBefore() != impact.articlesAfter()
                    || !Objects.equals(impact.coverageBefore(), impact.coverageAfter())
                    || !impact.sourcesAdded().isEmpty() || !impact.sourcesRemoved().isEmpty());
        }
    }
}
