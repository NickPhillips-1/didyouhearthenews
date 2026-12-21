package com.newsrater.service;

import com.newsrater.dto.EditorialNoteDto;
import com.newsrater.dto.EditorialNoteDto.Kind;
import com.newsrater.model.Article;
import com.newsrater.model.Story;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Optional reviewed copy. Bind to a specific public edition, never to a reusable database id alone. */
@Component
@ConfigurationProperties(prefix = "news-rater.editorial")
public class EditorialNotes {
    public record Edition(String title, List<String> articleUrls, List<EditorialNoteDto> notes) {}

    private Map<Long, Edition> stories = Map.of();

    public Map<Long, Edition> getStories() {
        return stories;
    }

    public void setStories(Map<Long, Edition> stories) {
        this.stories = stories == null ? Map.of() : stories;
    }

    public List<EditorialNoteDto> forStory(Story story, List<Article> articles) {
        if (stories.isEmpty() || story.getId() == null || articles == null || articles.isEmpty()) {
            return List.of();
        }
        Edition edition = stories.get(story.getId());
        if (edition == null || edition.title() == null || !story.getTitle().equals(edition.title())
                || edition.notes() == null || edition.articleUrls() == null
                || !articles.stream().map(Article::getUrl).toList().equals(edition.articleUrls())) {
            return List.of();
        }
        return edition.notes().stream().filter(EditorialNotes::publishable).toList();
    }

    private static boolean publishable(EditorialNoteDto note) {
        if (note == null || note.kind() == null || blank(note.text()) || blank(note.source())
                || !https(note.url()) || (note.at() != null && note.at().isAfter(Instant.now()))) {
            return false;
        }
        return switch (note.kind()) {
            case CORRECTION, UPDATE -> note.at() != null;
            case PHOTO -> https(note.imageUrl()) && !blank(note.alt());
            default -> true;
        };
    }

    private static boolean https(String value) {
        if (blank(value)) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
