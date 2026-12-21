package com.newsrater.service;

import com.newsrater.dto.EditorialNoteDto;
import com.newsrater.dto.EditorialNoteDto.Kind;
import com.newsrater.dto.ReadingDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Story;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class ReadingMetadata {
    private ReadingMetadata() {}

    static ReadingDto from(Story story, List<Article> articles, List<EditorialNoteDto> notes,
                           String image, Map<String, Bias> proposals) {
        List<EditorialNoteDto> reviewed = notes == null ? List.of() : notes;
        Map<String, Bias> counted = BiasDistributionService.normalize(proposals);
        Set<String> publications = new HashSet<>();
        Set<String> rated = new HashSet<>();
        Instant now = Instant.now();
        Instant latest = null;
        Article summary = null;
        Article photo = null;
        boolean sawExcerpt = false;
        boolean sawNonHeadline = false;
        if (articles != null) {
            for (Article article : articles) {
                if (article.getFetchStatus() != Article.FetchStatus.OK) {
                    continue;
                }
                String name = publisher(article);
                if (name != null && !name.isBlank() && !"unknown".equalsIgnoreCase(name)) {
                    String key = name.strip().toLowerCase(Locale.ROOT);
                    publications.add(key);
                    if (BiasDistributionService.counted(article, counted) != null) {
                        rated.add(key);
                    }
                }
                Instant time = article.getPublishedAt();
                if (time != null && !time.isAfter(now) && (latest == null || latest.isBefore(time))) {
                    latest = time;
                }
                if (photo == null && image != null && image.equals(article.getImageUrl())) {
                    photo = article;
                }
                if (article.getExcerpt() != null && !article.getExcerpt().isBlank()) {
                    sawExcerpt = true;
                    if (!headlineExcerpt(article)) {
                        sawNonHeadline = true;
                        if (summary == null) {
                            summary = article;
                        }
                    }
                }
            }
        }
        EditorialNoteDto lead = reviewed.stream().filter(n -> n.kind() == Kind.SUMMARY).findFirst().orElse(null);
        Instant change = reviewed.stream().filter(n -> n.kind() == Kind.UPDATE || n.kind() == Kind.CORRECTION)
                .map(EditorialNoteDto::at).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
        return new ReadingDto(story.getOrigin().name(), publications.size(), rated.size(), latest, change,
                reviewed.stream().anyMatch(n -> n.kind() == Kind.IMPACT),
                reviewed.stream().anyMatch(n -> n.kind() == Kind.FACT || n.primary()),
                lead == null && sawExcerpt && !sawNonHeadline,
                lead != null ? lead.text() : summary == null ? null : CoverageComparison.firstSentence(summary.getExcerpt()),
                lead != null ? lead.source() : summary == null ? null : publisher(summary),
                lead != null ? lead.url() : summary == null ? null : summary.getUrl(),
                photo == null ? null : publisher(photo), photo == null ? null : photo.getUrl(),
                reviewed.stream().filter(n -> n.kind() == Kind.PHOTO).findFirst().orElse(null));
    }

    private static boolean headlineExcerpt(Article article) {
        String title = article.getTitle();
        String excerpt = article.getExcerpt();
        return title != null && excerpt != null && excerpt.strip().equals(title.strip());
    }

    private static String publisher(Article article) {
        return article.getOutlet() == null ? article.getDomain() : article.getOutlet().getName();
    }
}
