import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EMPTY, Subscription, catchError, forkJoin, of, switchMap } from 'rxjs';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { Article, BiasDistribution, Story, StorySummary } from '../../models';
import { ReadingHistoryService } from '../../reading-history.service';
import { SimilarTopicsComponent } from '../../similar-topics/similar-topics.component';
import { StoryApiService } from '../../story-api.service';
import { StoryArticleTrackComponent } from '../../story-article-track/story-article-track.component';
import { storyTopic } from '../../topics';
import { storiesLikeThis } from './related-stories';
import { briefingView, dateValue } from './briefing';

type CoverageFilter = 'ALL' | 'LEFT' | 'CENTER' | 'RIGHT';

@Component({
  selector: 'app-story',
  imports: [RouterLink, DatePipe, NgTemplateOutlet, StoryArticleTrackComponent, BiasBarComponent, SimilarTopicsComponent],
  templateUrl: './story.component.html',
  styleUrl: './story.component.css',
})
export class StoryComponent implements OnInit, OnDestroy {
  story: Story | null = null;
  view: ReturnType<typeof briefingView> | null = null;
  related: StorySummary[] = [];
  catalog: StorySummary[] = [];
  loading = true;
  error: string | null = null;
  selectedArticleId: number | null = null;
  coverageFilter: CoverageFilter = 'ALL';
  methodOpen = false;
  copied = false;
  photoHidden = false;
  private copiedTimer: ReturnType<typeof setTimeout> | null = null;
  readonly leanTabs: { id: CoverageFilter; label: string }[] = [
    { id: 'ALL', label: 'All' },
    { id: 'LEFT', label: 'Left' },
    { id: 'CENTER', label: 'Center' },
    { id: 'RIGHT', label: 'Right' },
  ];

  private routeSub?: Subscription;
  private readonly hiddenRelatedImages = new Set<number>();

  constructor(
    private route: ActivatedRoute,
    private api: StoryApiService,
    private history: ReadingHistoryService,
  ) {}

  ngOnInit(): void {
    this.routeSub = this.route.paramMap
      .pipe(
        switchMap((params) => {
          const raw = params.get('id');
          const id = Number(raw);
          this.resetForNavigation();
          if (!raw || !Number.isFinite(id) || id <= 0) {
            this.loading = false;
            this.error = 'Story not found.';
            return EMPTY;
          }
          return forkJoin({
            story: this.api.get(id),
            catalog: this.api.list().pipe(catchError(() => of([] as StorySummary[]))),
          }).pipe(
            catchError(() => {
              this.story = null;
              this.loading = false;
              this.error = 'Story not found.';
              return EMPTY;
            }),
          );
        }),
      )
      .subscribe(({ story, catalog }) => {
        this.story = story;
        this.history.record(story.id);
        this.view = briefingView(story);
        this.catalog = catalog;
        this.related = storiesLikeThis(story.title, catalog, story.id);
        this.selectedArticleId = story.articles[0]?.id ?? null;
        this.coverageFilter = 'ALL';
        this.loading = false;
      });
  }

  ngOnDestroy(): void {
    this.routeSub?.unsubscribe();
    if (this.copiedTimer) {
      clearTimeout(this.copiedTimer);
    }
  }

  shareHref(network: 'facebook' | 'x' | 'linkedin' | 'reddit' | 'email'): string {
    const url = encodeURIComponent(this.pageUrl);
    const title = encodeURIComponent(this.story?.title ?? '');
    if (network === 'facebook') {
      return `https://www.facebook.com/sharer/sharer.php?u=${url}`;
    }
    if (network === 'x') {
      return `https://twitter.com/intent/tweet?url=${url}&text=${title}`;
    }
    if (network === 'linkedin') {
      return `https://www.linkedin.com/sharing/share-offsite/?url=${url}`;
    }
    if (network === 'reddit') {
      return `https://www.reddit.com/submit?url=${url}&title=${title}`;
    }
    return `mailto:?subject=${title}&body=${url}`;
  }

  copyLink(): void {
    const write = navigator.clipboard?.writeText(this.pageUrl);
    if (!write) {
      return;
    }
    void write.then(() => {
      this.copied = true;
      if (this.copiedTimer) {
        clearTimeout(this.copiedTimer);
      }
      this.copiedTimer = setTimeout(() => {
        this.copied = false;
        this.copiedTimer = null;
      }, 1600);
    });
  }

  private get pageUrl(): string {
    return typeof window === 'undefined' ? '' : window.location.href;
  }

  get publishedAt(): string | null {
    const times = (this.story?.articles ?? [])
      .map((article) => dateValue(article.publishedAt))
      .filter((value) => value > 0);
    if (times.length > 0) {
      return new Date(Math.min(...times)).toISOString();
    }
    return this.story?.createdAt ?? null;
  }

  get updatedAt(): string | null {
    if (this.view?.latest) {
      return new Date(this.view.latest).toISOString();
    }
    return this.story?.createdAt ?? null;
  }

  get publishedAgo(): string | null {
    const at = this.publishedAt ? Date.parse(this.publishedAt) : NaN;
    return Number.isFinite(at) ? relativeTime(at) : null;
  }

  get updatedAgo(): string | null {
    const at = this.updatedAt ? Date.parse(this.updatedAt) : NaN;
    return Number.isFinite(at) ? relativeTime(at) : null;
  }

  get storyPhoto(): { imageUrl: string; alt: string; source: string | null; url: string | null } | null {
    if (this.photoHidden || !this.story) {
      return null;
    }
    const note = (this.story.notes ?? []).find((item) => item.kind === 'PHOTO' && item.imageUrl);
    if (note?.imageUrl) {
      return { imageUrl: note.imageUrl, alt: note.alt || '', source: note.source, url: note.url };
    }
    const article = this.story.articles.find((item) => item.imageUrl);
    if (!article?.imageUrl) {
      return null;
    }
    return { imageUrl: article.imageUrl, alt: '', source: article.outletName, url: article.url };
  }

  hideStoryPhoto(): void {
    this.photoHidden = true;
  }

  get filteredCoverage() {
    const rows = this.view?.coverage ?? [];
    if (this.coverageFilter === 'ALL') {
      return rows;
    }
    return rows.filter((row) => row.side === this.coverageFilter);
  }

  get breakdown(): CoverageBreakdown | null {
    const story = this.story;
    if (!story) {
      return null;
    }
    const dist = story.distribution;
    const publications = publicationCount(story.articles);
    return {
      publications,
      publicationLabel: publications
        ? `${publications} ${publications === 1 ? 'publication' : 'publications'}`
        : null,
      rated: dist.trackedTotal,
      left: dist.left,
      center: dist.center,
      right: dist.right,
      untracked: dist.untracked,
      leftPct: dist.leftPct,
      centerPct: dist.centerPct,
      rightPct: dist.rightPct,
      distribution: dist,
    };
  }

  selectArticle(id: number): void {
    this.selectedArticleId = id;
  }

  setLean(filter: CoverageFilter): void {
    this.coverageFilter = filter;
  }

  relatedWhen(story: StorySummary): string | null {
    const at = dateValue(story.createdAt);
    return at ? relativeTime(at) : null;
  }

  relatedPublicationLabel(story: StorySummary): string | null {
    const count = story.reading?.publicationCount;
    if (!count) {
      return null;
    }
    return `${count} ${count === 1 ? 'publication' : 'publications'}`;
  }

  showRelatedImage(story: StorySummary): boolean {
    return !!story.imageUrl && !this.hiddenRelatedImages.has(story.id);
  }

  hideRelatedImage(id: number): void {
    this.hiddenRelatedImages.add(id);
  }

  get matchingTopicId(): string | null {
    const title = this.story?.title;
    return title ? storyTopic(title)?.id ?? null : null;
  }

  get similarTopicIds(): string[] {
    const id = this.matchingTopicId;
    return id ? [id] : [];
  }

  similarTopicImages(): Record<string, string> {
    const id = this.matchingTopicId;
    if (!id) {
      return {};
    }
    const openPhoto = this.storyPhoto?.imageUrl;
    if (openPhoto) {
      return { [id]: openPhoto };
    }
    for (const item of this.catalog) {
      if (item.id === this.story?.id) {
        continue;
      }
      if (storyTopic(item.title)?.id !== id) {
        continue;
      }
      const image = item.reading?.photo?.imageUrl || item.imageUrl;
      if (image) {
        return { [id]: image };
      }
    }
    return {};
  }

  private resetForNavigation(): void {
    this.loading = true;
    this.error = null;
    this.story = null;
    this.view = null;
    this.related = [];
    this.catalog = [];
    this.hiddenRelatedImages.clear();
    this.selectedArticleId = null;
    this.coverageFilter = 'ALL';
    this.methodOpen = false;
    this.copied = false;
    this.photoHidden = false;
    window.scrollTo({ top: 0, left: 0, behavior: 'auto' });
  }
}

interface CoverageBreakdown {
  publications: number;
  publicationLabel: string | null;
  rated: number;
  left: number;
  center: number;
  right: number;
  untracked: number;
  leftPct: number;
  centerPct: number;
  rightPct: number;
  distribution: BiasDistribution;
}

function publicationCount(articles: Article[]): number {
  const names = new Set<string>();
  for (const article of articles) {
    if (article.fetchStatus !== 'OK') {
      continue;
    }
    const name = article.outletName?.trim();
    if (!name || name.toLowerCase() === 'unknown') {
      continue;
    }
    names.add(name.toLowerCase());
  }
  return names.size;
}

function relativeTime(then: number): string {
  const minutes = Math.max(0, Math.round((Date.now() - then) / 60000));
  if (minutes < 1) {
    return 'Just now';
  }
  if (minutes < 60) {
    return minutes === 1 ? '1 minute ago' : `${minutes} minutes ago`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return hours === 1 ? '1 hour ago' : `${hours} hours ago`;
  }
  const days = Math.round(hours / 24);
  if (days < 7) {
    return days === 1 ? '1 day ago' : `${days} days ago`;
  }
  return new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' }).format(then);
}
