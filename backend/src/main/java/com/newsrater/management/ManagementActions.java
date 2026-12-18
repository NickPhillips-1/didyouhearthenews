package com.newsrater.management;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.cluster.ClusterStore;
import com.newsrater.cluster.DistributionRecorder;
import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.ManagementActionRequest;
import com.newsrater.dto.ManagementActionResultDto;
import com.newsrater.dto.ManagementPreviewDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.repository.ArticleRepository;
import com.newsrater.repository.OutletRepository;
import com.newsrater.repository.ProposalLean;
import com.newsrater.service.BiasDistributionService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Production edits. Each one confirms through a preview and is stored in the admin audit. */
@Service
public class ManagementActions {

    private static final BiasDistributionDto EMPTY = ManagementStore.EMPTY_BAR;

    private final ClusterReviewService reviews;
    private final ClusterPipeline pipeline;
    private final ClusterStore clusters;
    private final DistributionRecorder distributions;
    private final ArticleRepository articles;
    private final OutletRepository outlets;
    private final ProposalLean proposals;
    private final BiasDistributionService bias;
    private final ManagementStore store;

    public ManagementActions(
            ClusterReviewService reviews,
            ClusterPipeline pipeline,
            ClusterStore clusters,
            DistributionRecorder distributions,
            ArticleRepository articles,
            OutletRepository outlets,
            ProposalLean proposals,
            BiasDistributionService bias,
            ManagementStore store) {
        this.reviews = reviews;
        this.pipeline = pipeline;
        this.clusters = clusters;
        this.distributions = distributions;
        this.articles = articles;
        this.outlets = outlets;
        this.proposals = proposals;
        this.bias = bias;
        this.store = store;
    }

    public ManagementPreviewDto preview(ManagementActionRequest request) {
        String action = action(request);
        return switch (action) {
            case "REASSIGN" -> movePreview(request, false);
            case "REJECT" -> movePreview(request, true);
            case "APPROVE" -> approvePreview(request);
            case "MERGE" -> mergePreview(request);
            case "SPLIT" -> splitPreview(request);
            case "OUTLET_BIAS" -> outletPreview(request);
            case "RECALCULATE" -> recalculatePreview(request);
            case "RETRY" -> new ManagementPreviewDto(
                    action, EMPTY, EMPTY, EMPTY, EMPTY,
                    "Runs the existing clustering pass for headlines that have no membership. "
                            + "A cached hash is not embedded again.");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown action.");
        };
    }

    @Transactional
    public ManagementActionResultDto apply(ManagementActionRequest request, String administrator) {
        requireReason(request);
        String action = action(request);
        ManagementPreviewDto preview = preview(request);
        String previous = describe(preview.before());
        String updated = describe(preview.after());
        boolean reversible = false;
        if ("REASSIGN".equals(action)) {
            Optional<ClusterStore.Membership> found = clusters.membership(require(request.membershipId()));
            previous = found.map(member -> member.eventKey() == null ? "" : Long.toString(member.eventKey())).orElse("");
            updated = Long.toString(require(request.destinationEventId()));
            reversible = true;
        } else if ("APPROVE".equals(action) || "REJECT".equals(action)) {
            previous = "APPROVE".equals(action) ? "PENDING" : "APPROVED";
            updated = "APPROVE".equals(action) ? "APPROVED" : "REJECTED";
            reversible = true;
        } else if ("OUTLET_BIAS".equals(action)) {
            Outlet outlet = outlet(request.domain());
            previous = outlet.getBias().name();
            updated = parseBias(request.bias()).name();
            reversible = true;
        }
        boolean ok = switch (action) {
            case "REASSIGN" -> reviews.reassign(require(request.membershipId()), require(request.destinationEventId()), administrator);
            case "REJECT" -> reviews.reject(require(request.membershipId()), administrator);
            case "APPROVE" -> reviews.approve(require(request.membershipId()), administrator);
            case "MERGE" -> reviews.merge(require(request.eventId()), require(request.absorbedEventId()), administrator);
            case "SPLIT" -> reviews.split(require(request.eventId()), request.articleKeys(), administrator);
            case "OUTLET_BIAS" -> correctOutlet(request);
            case "RECALCULATE" -> recalculate(request);
            case "RETRY" -> {
                pipeline.run();
                yield true;
            }
            default -> false;
        };
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That change could not be applied.");
        }
        long key = store.insertAdminAction(
                administrator,
                action,
                previous,
                updated,
                request.reason().trim(),
                request.membershipId() == null ? null : Long.toString(request.membershipId()),
                request.storyId() == null ? null : Long.toString(request.storyId()),
                request.domain() == null ? ids(request) : request.domain().trim().toLowerCase(Locale.ROOT),
                reversible);
        return new ManagementActionResultDto(key, reversible, preview.summary());
    }

    @Transactional
    public ManagementActionResultDto reverse(long actionKey, String administrator) {
        ManagementStore.AdminAction action = store.loadAction(actionKey);
        if (action == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Action not found");
        }
        if (!action.reversible() || action.reversed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The row has moved on.");
        }
        boolean restored = switch (action.action()) {
            case "REASSIGN" -> reverseReassign(action, administrator);
            case "APPROVE" -> reverseApprove(action, administrator);
            case "REJECT" -> reverseReject(action, administrator);
            case "OUTLET_BIAS" -> reverseOutlet(action);
            default -> false;
        };
        if (!restored) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The row has moved on.");
        }
        store.markReversed(actionKey);
        store.insertAdminAction(
                administrator, "REVERSE", action.updated(), action.previous(),
                "Reverse " + actionKey, action.articleKeys(), action.storyKeys(), action.eventKeys(), false);
        return new ManagementActionResultDto(actionKey, false, "Reversed.");
    }

    private ManagementPreviewDto movePreview(ManagementActionRequest request, boolean remove) {
        long membershipId = require(request.membershipId());
        Optional<ClusterStore.Membership> found = clusters.membership(membershipId);
        if (found.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        ClusterStore.Membership membership = found.get();
        Long sourceEvent = membership.eventKey();
        Long destination = remove ? sourceEvent : request.destinationEventId();
        BiasDistributionDto before = bar(sourceEvent);
        BiasDistributionDto otherBefore = remove ? EMPTY : bar(destination);
        BiasDistributionDto after = before;
        BiasDistributionDto otherAfter = otherBefore;
        String url = clusters.canonicalUrl(membership.articleKey());
        if (url != null && sourceEvent != null) {
            Long sourceStory = clusters.storyKey(sourceEvent);
            List<Article> source = copy(sourceStory);
            Article moving = source.stream().filter(article -> url.equals(article.getUrl())).findFirst().orElse(null);
            if (moving != null) {
                source.remove(moving);
                after = compute(source);
                if (!remove && destination != null) {
                    List<Article> dest = copy(clusters.storyKey(destination));
                    dest.add(moving);
                    otherAfter = compute(dest);
                }
            }
        }
        String summary = remove
                ? "The article leaves its story. Confirm to reject it."
                : "The article moves to event " + destination + ". Confirm to reassign it.";
        return new ManagementPreviewDto(remove ? "REJECT" : "REASSIGN", before, after, otherBefore, otherAfter, summary);
    }

    private ManagementPreviewDto approvePreview(ManagementActionRequest request) {
        long membershipId = require(request.membershipId());
        Optional<ClusterStore.Membership> found = clusters.membership(membershipId);
        if (found.isEmpty() || found.get().eventKey() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        BiasDistributionDto before = bar(found.get().eventKey());
        return new ManagementPreviewDto(
                "APPROVE", before, before, EMPTY, EMPTY,
                "Approving publishes the headline when the source is already approved. "
                        + "The bar is the story as it is stored now.");
    }

    private ManagementPreviewDto mergePreview(ManagementActionRequest request) {
        long survivor = require(request.eventId());
        long absorbed = require(request.absorbedEventId());
        List<Article> left = copy(clusters.storyKey(survivor));
        List<Article> right = copy(clusters.storyKey(absorbed));
        BiasDistributionDto before = compute(left);
        BiasDistributionDto other = compute(right);
        List<Article> combined = new ArrayList<>(left);
        combined.addAll(right);
        return new ManagementPreviewDto(
                "MERGE", before, compute(combined), other, EMPTY,
                "Event " + absorbed + " folds into event " + survivor + ".");
    }

    private ManagementPreviewDto splitPreview(ManagementActionRequest request) {
        long eventId = require(request.eventId());
        List<Article> current = copy(clusters.storyKey(eventId));
        return new ManagementPreviewDto(
                "SPLIT", compute(current), compute(current), EMPTY, EMPTY,
                "Split moves the chosen articles onto a new event. Confirm to split.");
    }

    private ManagementPreviewDto outletPreview(ManagementActionRequest request) {
        Outlet outlet = outlet(request.domain());
        Bias next = parseBias(request.bias());
        BiasDistributionDto before = EMPTY;
        BiasDistributionDto after = EMPTY;
        Long storyId = request.storyId();
        if (storyId != null) {
            List<Article> rows = copy(storyId);
            before = compute(rows);
            for (Article article : rows) {
                if (article.getOutlet() != null && outlet.getDomain().equals(article.getOutlet().getDomain())) {
                    article.setOutlet(new Outlet(outlet.getDomain(), outlet.getName(), next));
                }
            }
            after = compute(rows);
        }
        return new ManagementPreviewDto(
                "OUTLET_BIAS", before, after, EMPTY, EMPTY,
                "Catalog lean for " + outlet.getDomain() + " changes from " + outlet.getBias() + " to " + next
                        + ". This edits the demo catalog. It does not measure the outlet.");
    }

    private ManagementPreviewDto recalculatePreview(ManagementActionRequest request) {
        Long eventId = request.eventId();
        Long storyId = request.storyId() != null ? request.storyId() : eventId == null ? null : clusters.storyKey(eventId);
        BiasDistributionDto now = storyId == null ? EMPTY : compute(copy(storyId));
        BiasDistributionDto previous = eventId == null ? EMPTY : store.latestBar(eventId);
        return new ManagementPreviewDto(
                "RECALCULATE", previous, now, EMPTY, EMPTY,
                "Calculates the bar from the articles already stored. Clustering does not run again.");
    }

    private boolean correctOutlet(ManagementActionRequest request) {
        Outlet outlet = outlet(request.domain());
        Bias next = parseBias(request.bias());
        outlet.setBias(next);
        outlets.save(outlet);
        if (request.storyId() != null) {
            Long eventId = clusters.eventForStory(request.storyId());
            if (eventId != null) {
                distributions.record(eventId, "CATALOG", null);
            } else {
                distributions.recordStory(request.storyId(), null, "CATALOG", null, next.name());
            }
        }
        return true;
    }

    private boolean recalculate(ManagementActionRequest request) {
        Long eventId = request.eventId();
        if (eventId == null && request.storyId() != null) {
            eventId = clusters.eventForStory(request.storyId());
        }
        if (eventId != null) {
            distributions.record(eventId, "RECALCULATE", null);
            return true;
        }
        if (request.storyId() != null) {
            distributions.recordStory(request.storyId(), null, "RECALCULATE", null, null);
            return true;
        }
        return false;
    }

    private boolean reverseReassign(ManagementStore.AdminAction action, String administrator) {
        Long membershipId = firstLong(action.articleKeys());
        Long previousEvent = firstLong(action.previous());
        Long current = membershipId == null ? null : store.membershipEvent(membershipId);
        Long updated = firstLong(action.updated());
        if (membershipId == null || previousEvent == null || current == null || updated == null || !current.equals(updated)) {
            return false;
        }
        return reviews.reassign(membershipId, previousEvent, administrator);
    }

    private boolean reverseApprove(ManagementStore.AdminAction action, String administrator) {
        Long membershipId = firstLong(action.articleKeys());
        if (membershipId == null || !"APPROVED".equals(store.membershipState(membershipId))) {
            return false;
        }
        return reviews.reject(membershipId, administrator);
    }

    private boolean reverseReject(ManagementStore.AdminAction action, String administrator) {
        Long membershipId = firstLong(action.articleKeys());
        if (membershipId == null || !"REJECTED".equals(store.membershipState(membershipId))) {
            return false;
        }
        return reviews.approve(membershipId, administrator);
    }

    private boolean reverseOutlet(ManagementStore.AdminAction action) {
        String domain = action.eventKeys();
        Bias previous = biasIn(action.previous());
        if (domain == null || previous == null) {
            return false;
        }
        Outlet outlet = outlets.findByDomain(domain).orElse(null);
        Bias updated = biasIn(action.updated());
        if (outlet == null || updated == null || outlet.getBias() != updated) {
            return false;
        }
        outlet.setBias(previous);
        outlets.save(outlet);
        return true;
    }

    private List<Article> copy(Long storyId) {
        if (storyId == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(articles.findByStory_Id(storyId));
    }

    private BiasDistributionDto bar(Long eventId) {
        if (eventId == null) {
            return EMPTY;
        }
        Long storyId = clusters.storyKey(eventId);
        return storyId == null ? store.latestBar(eventId) : compute(copy(storyId));
    }

    private BiasDistributionDto compute(List<Article> rows) {
        return bias.compute(rows, proposals.latestNonAbstain());
    }

    private Outlet outlet(String domain) {
        if (domain == null || domain.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the publication domain.");
        }
        return outlets.findByDomain(domain.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That publication is not in the catalog."));
    }

    private static Bias parseBias(String value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the catalog lean.");
        }
        try {
            return Bias.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the catalog lean.");
        }
    }

    private static void requireReason(ManagementActionRequest request) {
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give a reason for the change.");
        }
    }

    private static String action(ManagementActionRequest request) {
        if (request == null || request.action() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown action.");
        }
        return request.action().trim().toUpperCase(Locale.ROOT);
    }

    private static long require(Long value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That change needs an id.");
        }
        return value;
    }

    private static String describe(BiasDistributionDto bar) {
        if (bar == null) {
            return "none";
        }
        return "L " + bar.leftPct() + " C " + bar.centerPct() + " R " + bar.rightPct();
    }

    private static String values(ManagementActionRequest request) {
        if (request.destinationEventId() != null) {
            return " dest=" + request.destinationEventId();
        }
        if (request.domain() != null) {
            return " domain=" + request.domain() + " bias=" + request.bias();
        }
        return "";
    }

    private static String ids(ManagementActionRequest request) {
        if (request.domain() != null) {
            return request.domain();
        }
        if (request.eventId() != null && request.destinationEventId() != null) {
            return request.eventId() + "," + request.destinationEventId();
        }
        if (request.eventId() != null) {
            return Long.toString(request.eventId());
        }
        return request.absorbedEventId() == null ? null : Long.toString(request.absorbedEventId());
    }

    private static Long firstLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.split(",")[0].trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Long firstEvent(String previous) {
        if (previous == null) {
            return null;
        }
        int dest = previous.indexOf("dest=");
        if (dest < 0) {
            return null;
        }
        String rest = previous.substring(dest + 5).trim();
        int end = 0;
        while (end < rest.length() && Character.isDigit(rest.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        return Long.valueOf(rest.substring(0, end));
    }

    private static Bias biasIn(String text) {
        if (text == null) {
            return null;
        }
        try {
            return Bias.valueOf(text.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
