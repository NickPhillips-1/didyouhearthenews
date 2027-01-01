package com.newsrater.cluster;

import com.newsrater.ingest.ContentHash;
import com.newsrater.service.ClusteredHeadline;
import com.newsrater.service.CatalogDesk;
import com.newsrater.service.LocalDesk;
import com.newsrater.service.StoryService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Copies granted approved headlines onto a CLUSTERED story, or removes that story. */
@Component
public class ClusterPublisher {

    private final ClusterStore store;
    private final StoryService stories;
    private final DistributionRecorder distributions;

    public ClusterPublisher(ClusterStore store, StoryService stories, DistributionRecorder distributions) {
        this.store = store;
        this.stories = stories;
        this.distributions = distributions;
    }

    public void publish(long eventKey) {
        publish(eventKey, "PUBLISH", null);
    }

    public void publish(long eventKey, String reason, Long articleKey) {
        ClusterStore.PublishSnapshot snapshot = store.loadPublish(eventKey);
        if (snapshot == null) {
            return;
        }
        List<ClusterStore.PublishArticle> counted = new ArrayList<>();
        List<ClusterStore.PublishArticle> copies = new ArrayList<>();
        for (ClusterStore.PublishArticle article : snapshot.articles()) {
            if (article.headline() == null || article.headline().isBlank()
                    || article.url() == null || article.url().isBlank()) {
                continue;
            }
            if (!store.granted(article.publisherCode())) {
                continue;
            }
            if (CatalogDesk.excluded(article.headline())
                    || CatalogDesk.musicPublisher(article.url())
                    || LocalDesk.excludedUrl(article.url())) {
                continue;
            }
            if (article.duplicateOf() == null) {
                counted.add(article);
            } else {
                copies.add(article);
            }
        }
        ClusterStore.EventHeader header = snapshot.header();
        if (counted.isEmpty()) {
            if (header.storyKey() != null) {
                Long storyKey = header.storyKey();
                store.clearStory(eventKey);
                stories.syncClustered(storyKey, header.coreHeadline(), null, List.of());
                store.audit("UNPUBLISH", eventKey, header.coreArticleKey(), "cluster", "no approved article remains");
                distributions.recordStory(storyKey, eventKey, reason, articleKey, null);
            }
            return;
        }
        String hash = hash(counted, copies);
        boolean same = hash.equals(header.approvedHash()) && header.storyKey() != null && store.storyExists(header.storyKey());
        if (same) {
            return;
        }
        String overview = overview(header, counted, copies);
        if (!hash.equals(header.approvedHash())) {
            long version = header.memberVersion() + 1;
            store.appendBriefing(eventKey, version, overview, cited(counted, copies), hash);
            store.audit("BRIEFING", eventKey, header.coreArticleKey(), "cluster", hash);
        } else if (snapshot.overview() != null) {
            overview = snapshot.overview();
        }
        String title = title(header, counted);
        if (CatalogDesk.excluded(title)) {
            if (header.storyKey() != null) {
                Long storyKey = header.storyKey();
                store.clearStory(eventKey);
                stories.syncClustered(storyKey, header.coreHeadline(), null, List.of());
                store.audit("UNPUBLISH", eventKey, header.coreArticleKey(), "cluster", "off catalog");
                distributions.recordStory(storyKey, eventKey, reason, articleKey, null);
            }
            return;
        }
        List<ClusteredHeadline> headlines = new ArrayList<>();
        for (ClusterStore.PublishArticle article : counted) {
            headlines.add(new ClusteredHeadline(
                    article.url(), article.headline(), article.publishedAt(), article.imageUrl()));
        }
        Long storyKey = stories.syncClustered(header.storyKey(), title, overview, headlines);
        store.setStoryKey(eventKey, storyKey);
        distributions.record(eventKey, reason, articleKey);
    }

    /**
     * Sets the public headline from the administrator's override, or back to the core headline
     * when the override is cleared. Membership and the briefing stay as they are.
     */
    public void retitle(long eventKey) {
        ClusterStore.PublishSnapshot snapshot = store.loadPublish(eventKey);
        if (snapshot == null || snapshot.header().storyKey() == null) {
            return;
        }
        List<ClusterStore.PublishArticle> counted = new ArrayList<>();
        for (ClusterStore.PublishArticle article : snapshot.articles()) {
            if (article.headline() != null && !article.headline().isBlank()
                    && article.url() != null && !article.url().isBlank()
                    && !CatalogDesk.excluded(article.headline())
                    && !CatalogDesk.musicPublisher(article.url())
                    && !LocalDesk.excludedUrl(article.url())
                    && article.duplicateOf() == null && store.granted(article.publisherCode())) {
                counted.add(article);
            }
        }
        if (counted.isEmpty()) {
            store.clearStory(eventKey);
            stories.syncClustered(snapshot.header().storyKey(), snapshot.header().coreHeadline(), null, List.of());
            return;
        }
        String next = title(snapshot.header(), counted);
        if (CatalogDesk.excluded(next)) {
            store.clearStory(eventKey);
            stories.syncClustered(snapshot.header().storyKey(), next, null, List.of());
            return;
        }
        stories.setTitle(snapshot.header().storyKey(), next);
    }

    private static String title(ClusterStore.EventHeader header, List<ClusterStore.PublishArticle> counted) {
        if (header.titleOverride() != null && !header.titleOverride().isBlank()) {
            return header.titleOverride();
        }
        for (ClusterStore.PublishArticle article : counted) {
            if (article.articleKey() == header.coreArticleKey()) {
                return article.headline();
            }
        }
        return counted.get(0).headline();
    }

    private static String overview(
            ClusterStore.EventHeader header,
            List<ClusterStore.PublishArticle> counted,
            List<ClusterStore.PublishArticle> copies) {
        ClusterStore.PublishArticle core = counted.get(0);
        for (ClusterStore.PublishArticle article : counted) {
            if (article.articleKey() == header.coreArticleKey()) {
                core = article;
                break;
            }
        }
        List<ClusterBriefing.Line> lines = new ArrayList<>();
        for (ClusterStore.PublishArticle article : counted) {
            lines.add(new ClusterBriefing.Line(
                    name(article),
                    article.url(),
                    article.headline(),
                    features(article)));
        }
        List<ClusterBriefing.Copy> named = new ArrayList<>();
        for (ClusterStore.PublishArticle copy : copies) {
            named.add(new ClusterBriefing.Copy(name(copy), copy.url()));
        }
        return ClusterBriefing.compose(String.join(" ", core.objectTokens()), lines, named);
    }

    private static HeadlineFeatures features(ClusterStore.PublishArticle article) {
        return new HeadlineFeatures(
                article.headline(),
                article.normalized(),
                article.contentHash(),
                null,
                article.lemma(),
                article.objectTokens(),
                java.util.Set.of(),
                article.people(),
                article.organizations(),
                article.places());
    }

    private static String name(ClusterStore.PublishArticle article) {
        if (article.publisherName() != null && !article.publisherName().isBlank()) {
            return article.publisherName();
        }
        return article.publisherCode();
    }

    private static String hash(List<ClusterStore.PublishArticle> counted, List<ClusterStore.PublishArticle> copies) {
        List<ClusterStore.PublishArticle> all = new ArrayList<>();
        all.addAll(counted);
        all.addAll(copies);
        all.sort(Comparator.comparingLong(ClusterStore.PublishArticle::articleKey));
        StringBuilder raw = new StringBuilder();
        for (ClusterStore.PublishArticle article : all) {
            raw.append(article.articleKey()).append(' ').append(article.normalized()).append('\n');
        }
        return ContentHash.sha256(raw.toString());
    }

    private static String cited(List<ClusterStore.PublishArticle> counted, List<ClusterStore.PublishArticle> copies) {
        List<String> keys = new ArrayList<>();
        for (ClusterStore.PublishArticle article : counted) {
            keys.add(Long.toString(article.articleKey()));
        }
        for (ClusterStore.PublishArticle article : copies) {
            keys.add(Long.toString(article.articleKey()));
        }
        return String.join(",", keys);
    }
}
