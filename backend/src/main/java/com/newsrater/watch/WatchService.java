package com.newsrater.watch;

import com.newsrater.dto.WatchClipDto;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.IngestFetchException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** The shelf is two clips per series. A failed feed does not drop the others. */
@Service
public class WatchService {

    static final int PER_SERIES = 2;

    private static final Logger log = LoggerFactory.getLogger(WatchService.class);

    private final WatchStore store;
    private final WatchFeedParser parser;
    private final WatchFetch fetch;

    public WatchService(WatchStore store, WatchFeedParser parser, WatchFetch fetch) {
        this.store = store;
        this.parser = parser;
        this.fetch = fetch;
    }

    public List<WatchClipDto> shelf() {
        List<WatchClipDto> clips = new ArrayList<>();
        for (ParsedClip clip : store.shelf(PER_SERIES)) {
            if (!WatchCatalog.videoId(clip.videoId())) {
                continue;
            }
            clips.add(new WatchClipDto(
                    clip.videoId(),
                    clip.seriesCode(),
                    WatchCatalog.name(clip.seriesCode()),
                    clip.title(),
                    clip.watchUrl(),
                    WatchCatalog.embedUrl(clip.videoId()),
                    clip.imageUrl(),
                    clip.publishedAt()));
        }
        return clips;
    }

    public void poll() {
        for (WatchSeries series : WatchCatalog.series()) {
            for (String feedUrl : series.feedUrls()) {
                try {
                    FetchResponse response = fetch.get(feedUrl);
                    if (response.status() != 200 || response.body() == null || response.body().length == 0) {
                        log.warn("watch.fetch {} status {}", series.code(), response.status());
                        continue;
                    }
                    store.upsert(parser.parse(response.body(), series));
                } catch (IngestFetchException e) {
                    log.warn("watch.fetch {} {}", series.code(), e.getMessage());
                } catch (RuntimeException e) {
                    log.warn("watch.fetch {} failed", series.code());
                }
            }
        }
    }
}
