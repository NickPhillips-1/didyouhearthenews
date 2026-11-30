import { Component, ElementRef, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { StoryApiService } from '../../story-api.service';
import { BiasDistribution, CoveragePoint, FeedItem, StorySummary } from '../../models';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { WelcomeDialogComponent } from '../../welcome-dialog/welcome-dialog.component';
import {
  FOR_YOU_TOPIC_ID,
  storyMatchesTopic,
  storySubtopic,
  storyTopic,
  topicLabel,
  TOPICS
} from '../../topics';

type StorySegment =
  | { id: number; kind: 'spread'; lead: StorySummary; side: StorySummary[] }
  | { id: number; kind: 'row'; stories: StorySummary[] }
  | { id: number; kind: 'band'; stories: StorySummary[] };

type TopicBlock = {
  id: string;
  label: string;
  topicId: string;
  subtopicId: string | null;
  storyIds: number[];
  segments: StorySegment[];
};

@Component({
    selector: 'app-home',
    imports: [CommonModule, RouterLink, BiasBarComponent, WelcomeDialogComponent],
    templateUrl: './home.component.html',
    styleUrl: './home.component.css'
})
export class HomeComponent implements OnInit, OnDestroy {
  listError: string | null = null;

  stories: StorySummary[] = [];
  loadingList = true;
  feedItems: FeedItem[] = [];
  loadingFeed = true;
  feedError: string | null = null;
  topicId = FOR_YOU_TOPIC_ID;
  subtopicId: string | null = null;
  query = '';
  railAtStart = true;
  railAtEnd = true;
  private hiddenImages = new Set<number>();
  private hiddenFeedImages = new Set<string>();
  /** Newest story for a headline, so a Latest row can use that story's distribution. */
  private headlineIndex = new Map<string, StorySummary>();
  private urlIndex = new Map<string, StorySummary>();
  private querySub?: Subscription;
  private railRow?: HTMLElement;
  private readonly welcomeDismissedKey = 'news-rater.welcome-dismissed';
  private readonly railSize = 8;
  private readonly gapLimit = 3;
  private welcomeDismissed = this.readWelcomeDismissed();

  @ViewChild('railRow') set railRowRef(ref: ElementRef<HTMLElement> | undefined) {
    this.railRow = ref?.nativeElement;
    this.queueRailMeasure();
  }

  constructor(
    private api: StoryApiService,
    private route: ActivatedRoute
  ) {}

  ngOnInit(): void {
    this.querySub = this.route.queryParamMap.subscribe((params) => {
      const id = params.get('topic');
      this.topicId = id && TOPICS.some((topic) => topic.id === id) ? id : FOR_YOU_TOPIC_ID;
      this.subtopicId = params.get('subtopic');
      this.query = (params.get('q') ?? '').trim();
      this.queueRailMeasure();
    });
    this.loadStories();
    this.loadFeed();
  }

  ngOnDestroy(): void {
    this.querySub?.unsubscribe();
  }

  get visibleStories(): StorySummary[] {
    const q = this.query.toLowerCase();
    return this.stories.filter((story) => {
      if (!storyMatchesTopic(story.title, this.topicId, this.subtopicId)) {
        return false;
      }
      if (!q) {
        return true;
      }
      return story.title.toLowerCase().includes(q) || (story.summary ?? '').toLowerCase().includes(q);
    });
  }

  get activeTopicLabel(): string {
    return topicLabel(this.topicId, this.subtopicId);
  }

  get emptyMatchLabel(): string {
    if (this.query && this.topicId !== FOR_YOU_TOPIC_ID) {
      return `${this.activeTopicLabel} for “${this.query}”`;
    }
    return this.query ? `“${this.query}”` : this.activeTopicLabel;
  }

  get lead(): StorySummary | undefined {
    return this.visibleStories[0];
  }

  /** First visit, and only when the lead still has a photo that loaded. */
  get welcomeOpen(): boolean {
    const story = this.lead;
    return !this.welcomeDismissed && !this.loadingList && !!story && this.showImage(story);
  }

  /** One side dominates. The lead stays out, and the row stops at a few stories. */
  get blindspotStories(): StorySummary[] {
    return this.visibleStories
      .slice(1)
      .filter((story) => this.isBlindspot(story))
      .slice(0, this.gapLimit);
  }

  get feedStories(): StorySummary[] {
    return this.visibleStories.slice(1).filter((story) => !this.isBlindspot(story));
  }

  /** Last stories leave the grid and close the page as a sideways row. */
  get railStories(): StorySummary[] {
    const stories = this.storiesOutsideTopics();
    if (stories.length <= 10) {
      return [];
    }
    return stories.slice(-this.railSize);
  }

  /**
   * Related stories leave the mixed list. Three or more on one desk become a section.
   * Inside a desk, the same rule uses its subtopics.
   */
  get topicBlocks(): TopicBlock[] {
    if (this.subtopicId) {
      return [];
    }
    const stories = this.feedStories;
    const narrowed = this.topicId !== FOR_YOU_TOPIC_ID;
    const buckets = new Map<string, TopicBlock & { firstIndex: number; stories: StorySummary[] }>();
    stories.forEach((story, index) => {
      const match = narrowed ? storySubtopic(story.title, this.topicId) : storyTopic(story.title);
      if (!match) {
        return;
      }
      const id = narrowed ? `${this.topicId}:${match.id}` : match.id;
      let bucket = buckets.get(id);
      if (!bucket) {
        bucket = {
          id,
          label: match.label,
          topicId: narrowed ? this.topicId : match.id,
          subtopicId: narrowed ? match.id : null,
          storyIds: [],
          segments: [],
          stories: [],
          firstIndex: index
        };
        buckets.set(id, bucket);
      }
      bucket.stories.push(story);
      bucket.storyIds.push(story.id);
    });
    return [...buckets.values()]
      .filter((bucket) => bucket.stories.length >= 3)
      .filter((bucket) => !(narrowed && bucket.stories.length === stories.length && buckets.size === 1))
      .sort((a, b) => a.firstIndex - b.firstIndex)
      .map((bucket) => ({
        id: bucket.id,
        label: bucket.label,
        topicId: bucket.topicId,
        subtopicId: bucket.subtopicId,
        storyIds: bucket.storyIds,
        segments: this.segmentsFor(bucket.stories)
      }));
  }

  blockQuery(block: TopicBlock): Record<string, string> {
    return block.subtopicId
      ? { topic: block.topicId, subtopic: block.subtopicId }
      : { topic: block.topicId };
  }

  /**
   * More stories is a sequence of segments, not one grid.
   * Spread, then a row of three, then a wide pair. A short tail closes the list.
   */
  get storySegments(): StorySegment[] {
    const railIds = new Set(this.railStories.map((story) => story.id));
    const stories = this.storiesOutsideTopics().filter((story) => !railIds.has(story.id));
    return this.segmentsFor(stories);
  }

  railKicker(story: StorySummary): string {
    return this.ratedOutletNames(story)[0] ?? 'Briefing';
  }

  scrollRail(direction: -1 | 1): void {
    const row = this.railRow;
    if (!row) {
      return;
    }
    const card = row.querySelector<HTMLElement>('.rail-card');
    const distance = (card?.offsetWidth ?? 240) + 12;
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    row.scrollBy({ left: direction * distance, behavior: reduce ? 'auto' : 'smooth' });
  }

  onRailScroll(): void {
    const row = this.railRow;
    if (!row) {
      return;
    }
    this.railAtStart = row.scrollLeft <= 1;
    this.railAtEnd = row.scrollLeft + row.clientWidth >= row.scrollWidth - 1;
  }

  showImage(story: StorySummary): boolean {
    return !!story.imageUrl && !this.hiddenImages.has(story.id);
  }

  hideImage(id: number): void {
    this.hiddenImages.add(id);
  }

  showFeedImage(item: FeedItem): boolean {
    return !!item.imageUrl && !this.hiddenFeedImages.has(item.url);
  }

  hideFeedImage(url: string): void {
    this.hiddenFeedImages.add(url);
  }

  dismissWelcome(): void {
    this.welcomeDismissed = true;
    try {
      localStorage.setItem(this.welcomeDismissedKey, '1');
    } catch {
      // Storage can be blocked. The flag still closes it for this view.
    }
  }

  /** Rated outlets on the bar, e.g. "1 Center · 1 Right". */
  countLine(story: StorySummary): string | null {
    const dist = story.distribution;
    if (!dist || dist.trackedTotal === 0) {
      return null;
    }
    const parts = [
      dist.left > 0 ? `${dist.left} Left` : null,
      dist.center > 0 ? `${dist.center} Center` : null,
      dist.right > 0 ? `${dist.right} Right` : null
    ].filter((part): part is string => part != null);
    return parts.length > 0 ? parts.join(' · ') : null;
  }

  /** Two sourced ledes, or null when the list has none. */
  differences(story: StorySummary): CoveragePoint[] | null {
    const points = story.difference ?? [];
    return points.length >= 2 ? points : null;
  }

  /** Outlet names for the same rated articles the bar counts. */
  sourceNames(story: StorySummary): string | null {
    const names = (story.sources ?? []).map((source) => source.outletName).filter((name) => !!name);
    return names.length > 0 ? names.join(' · ') : null;
  }

  /**
   * Footer for a tile or an untracked lead.
   * Rated names stay in first-seen order, without repeats, capped at three.
   * articleCount includes failed fetches. One untracked article stays quiet.
   */
  sourceLine(story: StorySummary): string | null {
    const shown = this.ratedOutletNames(story).slice(0, 3);
    const count = story.articleCount;
    if (shown.length === 0) {
      return count >= 2 ? `${count} sources` : null;
    }
    const label = shown.join(', ');
    return count > shown.length ? `${label} · ${count} sources` : label;
  }

  unratedLine(story: StorySummary): string | null {
    const untracked = story.distribution?.untracked ?? 0;
    return untracked > 0 ? `${untracked} unrated` : null;
  }

  /**
   * Distribution for a Latest row. Feed items have no scores of their own;
   * the row uses the story with the same headline, including an all-untracked
   * story. A row with no matching story is one untracked article.
   */
  distributionForFeed(item: FeedItem): BiasDistribution {
    const story =
      this.headlineIndex.get(normalizeHeading(item.headline)) ??
      this.urlIndex.get(normalizeUrl(item.url));
    return story?.distribution ?? untrackedArticle();
  }

  loadStories(): void {
    this.loadingList = true;
    this.listError = null;
    this.api.list().subscribe({
      next: (stories) => {
        this.stories = stories;
        this.reindexHeadlines();
        this.loadingList = false;
        if (this.route.snapshot.fragment === 'blindspot') {
          requestAnimationFrame(() => document.getElementById('blindspot')?.scrollIntoView({ block: 'start' }));
        }
      },
      error: () => {
        this.stories = [];
        this.reindexHeadlines();
        this.loadingList = false;
        this.listError = 'Could not load stories. Is the backend running?';
      }
    });
  }

  loadFeed(): void {
    this.loadingFeed = true;
    this.feedError = null;
    this.api.feed().subscribe({
      next: (items) => {
        this.feedItems = items;
        this.loadingFeed = false;
      },
      error: () => {
        this.loadingFeed = false;
        this.feedError = 'Could not load articles.';
      }
    });
  }

  private readWelcomeDismissed(): boolean {
    try {
      return localStorage.getItem(this.welcomeDismissedKey) === '1';
    } catch {
      return false;
    }
  }

  private storiesOutsideTopics(): StorySummary[] {
    const grouped = new Set(this.topicBlocks.flatMap((block) => block.storyIds));
    return this.feedStories.filter((story) => !grouped.has(story.id));
  }

  private segmentsFor(stories: StorySummary[]): StorySegment[] {
    const segments: StorySegment[] = [];
    let index = 0;
    let pattern = 0;
    while (index < stories.length) {
      const remaining = stories.length - index;
      if (remaining < 3) {
        segments.push({
          id: stories[index].id,
          kind: remaining === 1 ? 'band' : 'row',
          stories: stories.slice(index)
        });
        break;
      }
      const step = pattern % 3;
      if (step === 0) {
        segments.push({
          id: stories[index].id,
          kind: 'spread',
          lead: stories[index],
          side: [stories[index + 1], stories[index + 2]]
        });
        index += 3;
      } else if (step === 1) {
        segments.push({
          id: stories[index].id,
          kind: 'row',
          stories: stories.slice(index, index + 3)
        });
        index += 3;
      } else {
        segments.push({
          id: stories[index].id,
          kind: 'band',
          stories: stories.slice(index, index + 2)
        });
        index += 2;
      }
      pattern += 1;
    }
    return segments;
  }

  private queueRailMeasure(): void {
    requestAnimationFrame(() => this.onRailScroll());
  }

  /** Newest story wins. Side headlines and coverage URLs count as the same story. */
  private reindexHeadlines(): void {
    const headlines = new Map<string, StorySummary>();
    const urls = new Map<string, StorySummary>();
    for (const story of this.stories) {
      this.rememberHeading(headlines, story.title, story);
      for (const side of story.sides ?? []) {
        this.rememberHeading(headlines, side.title, story);
      }
      for (const point of story.difference ?? []) {
        this.rememberUrl(urls, point.url, story);
      }
    }
    this.headlineIndex = headlines;
    this.urlIndex = urls;
  }

  private rememberHeading(index: Map<string, StorySummary>, heading: string | null | undefined, story: StorySummary): void {
    const key = normalizeHeading(heading);
    if (!key || index.has(key)) {
      return;
    }
    index.set(key, story);
  }

  private rememberUrl(index: Map<string, StorySummary>, url: string | null | undefined, story: StorySummary): void {
    const key = normalizeUrl(url);
    if (!key || index.has(key)) {
      return;
    }
    index.set(key, story);
  }

  /** Rated outlet names in order, skipping blanks and repeats. */
  private ratedOutletNames(story: StorySummary): string[] {
    const seen = new Set<string>();
    const names: string[] = [];
    for (const source of story.sources ?? []) {
      const name = source.outletName?.trim();
      if (!name || seen.has(name)) {
        continue;
      }
      seen.add(name);
      names.push(name);
    }
    return names;
  }

  /** One side has at least 60% and is strictly the largest. The lead is excluded by the caller. */
  private isBlindspot(story: StorySummary): boolean {
    const dist = story.distribution;
    if (!dist || dist.trackedTotal === 0) {
      return false;
    }
    const leftWins = dist.leftPct >= 60 && dist.leftPct > dist.centerPct && dist.leftPct > dist.rightPct;
    const rightWins = dist.rightPct >= 60 && dist.rightPct > dist.centerPct && dist.rightPct > dist.leftPct;
    return leftWins || rightWins;
  }
}

function normalizeHeading(value: string | null | undefined): string {
  return (value ?? '').trim().toLowerCase().replace(/\s+/g, ' ');
}

function normalizeUrl(value: string | null | undefined): string {
  return (value ?? '').trim().replace(/\/+$/, '');
}

/** One Latest article that does not match a story. No side is invented. */
function untrackedArticle(): BiasDistribution {
  return {
    left: 0,
    center: 0,
    right: 0,
    untracked: 1,
    trackedTotal: 0,
    leftPct: 0,
    centerPct: 0,
    rightPct: 0
  };
}
