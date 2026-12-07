import { Component, OnDestroy, OnInit } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EMPTY, Subscription, catchError, forkJoin, of, switchMap } from 'rxjs';
import {
  biasSide,
  centerFirst,
  defaultArticle,
  leadSentence,
  spectrumOrder,
} from '../../bias-axis';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { BiasDistributionComponent, biasShare } from '../../bias-distribution/bias-distribution.component';
import { Article, BiasSide, Story, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { StoryArticleTrackComponent } from '../../story-article-track/story-article-track.component';
import { storiesLikeThis } from './related-stories';

interface BriefingLine {
  id: number;
  text: string;
  outlet: string;
  url: string;
  bias: string;
}

@Component({
  selector: 'app-story',
  imports: [RouterLink, BiasBarComponent, StoryArticleTrackComponent, BiasDistributionComponent],
  templateUrl: './story.component.html',
  styleUrl: './story.component.css',
})
export class StoryComponent implements OnInit, OnDestroy {
  story: Story | null = null;
  articles: Article[] = [];
  related: StorySummary[] = [];
  loading = true;
  error: string | null = null;
  selectedArticleId: number | null = null;
  overviewSide: BiasSide = 'CENTER';
  liveMessage = '';
  private readonly hiddenRelatedImages = new Set<number>();
  readonly overviewSides: { id: BiasSide; label: string }[] = [
    { id: 'LEFT', label: 'Left' },
    { id: 'CENTER', label: 'Center' },
    { id: 'RIGHT', label: 'Right' },
  ];

  private routeSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    private api: StoryApiService,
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
        this.related = storiesLikeThis(story.title, catalog, story.id);
        this.articles = spectrumOrder(story.articles);
        const picked = defaultArticle(this.articles);
        this.selectedArticleId = picked?.id ?? null;
        this.overviewSide = (picked && biasSide(picked.bias)) || 'CENTER';
        this.loading = false;
      });
  }

  ngOnDestroy(): void {
    this.routeSub?.unsubscribe();
  }

  briefing(): BriefingLine[] {
    return centerFirst(this.articles)
      .filter((article) => biasSide(article.bias) === this.overviewSide)
      .filter((article) => article.fetchStatus === 'OK' && !!this.sideText(article))
      .map((article) => ({
        id: article.id,
        text: this.sideText(article)!,
        outlet: article.outletName,
        url: article.url,
        bias: article.bias,
      }));
  }

  private sideText(article: Article): string | null {
    const excerpt = article.excerpt?.trim();
    if (excerpt) {
      return leadSentence(excerpt);
    }
    const title = article.title?.trim();
    return title ? leadSentence(title) : null;
  }

  sideHasCoverage(side: BiasSide): boolean {
    return this.articles.some((article) => biasSide(article.bias) === side);
  }

  setOverviewSide(side: BiasSide): void {
    this.overviewSide = side;
    const match = this.articles.find(
      (article) => biasSide(article.bias) === side,
    );
    if (match) {
      this.selectArticle(match.id);
      return;
    }
    this.liveMessage = this.emptyOverview();
  }

  emptyOverview(): string {
    switch (this.overviewSide) {
      case 'LEFT':
        return 'No left-leaning coverage to compare yet.';
      case 'CENTER':
        return 'No center coverage to compare yet.';
      case 'RIGHT':
        return 'No right-leaning coverage to compare yet.';
    }
  }

  onOverviewKey(event: KeyboardEvent): void {
    const order = this.overviewSides.map((side) => side.id);
    const index = order.indexOf(this.overviewSide);
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const next =
        event.key === 'ArrowRight'
          ? order[(index + 1) % order.length]
          : order[(index - 1 + order.length) % order.length];
      this.setOverviewSide(next);
      queueMicrotask(() =>
        document.getElementById(`overview-${next}`)?.focus(),
      );
    }
  }

  selectArticle(id: number, announce = true): void {
    if (this.selectedArticleId === id) {
      return;
    }
    this.selectedArticleId = id;
    const article = this.articles.find((item) => item.id === id);
    const side = article ? biasSide(article.bias) : null;
    if (side) {
      this.overviewSide = side;
    }
    if (announce) {
      this.liveMessage = this.announcement(id);
    }
  }

  sourceCount(count: number): string {
    return `${count} ${count === 1 ? 'source' : 'sources'}`;
  }

  showRelatedImage(story: StorySummary): boolean {
    return !!story.imageUrl && !this.hiddenRelatedImages.has(story.id);
  }

  hideRelatedImage(id: number): void {
    this.hiddenRelatedImages.add(id);
  }

  /** Counts and the leading share for the coverage card. Percents come from the API. */
  get coverage(): CoverageDetails | null {
    const story = this.story;
    if (!story) {
      return null;
    }
    const dist = story.distribution;
    const counted = dist.trackedTotal + dist.untracked;
    return {
      total: counted > 0 ? counted : story.articles.length,
      left: dist.left,
      right: dist.right,
      center: dist.center,
      untracked: dist.untracked,
      updated: relativeTime(story.createdAt),
      bias: biasShare(dist),
    };
  }

  private announcement(id: number): string {
    const articles = this.articles;
    const index = articles.findIndex((article) => article.id === id);
    const article = articles[index];
    if (!article) {
      return '';
    }
    return `${article.outletName}, ${article.biasLabel}, ${index + 1} of ${articles.length}`;
  }

  private resetForNavigation(): void {
    this.loading = true;
    this.error = null;
    this.story = null;
    this.articles = [];
    this.related = [];
    this.hiddenRelatedImages.clear();
    this.selectedArticleId = null;
    this.overviewSide = 'CENTER';
    this.liveMessage = '';
    window.scrollTo({ top: 0, left: 0, behavior: 'auto' });
  }
}

interface CoverageDetails {
  total: number;
  left: number;
  right: number;
  center: number;
  untracked: number;
  updated: string;
  bias: string;
}

function relativeTime(iso: string): string {
  const then = new Date(iso).getTime();
  if (!Number.isFinite(then)) {
    return '';
  }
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
