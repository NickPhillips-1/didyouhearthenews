import { Component, ElementRef, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { StoryApiService } from '../../story-api.service';
import { CoveragePoint, FeedItem, StorySummary, WatchClip } from '../../models';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { TopicMarkComponent } from '../../topic-mark/topic-mark.component';
import { WelcomeDialogComponent } from '../../welcome-dialog/welcome-dialog.component';
import { WatchShelfComponent } from '../../watch-shelf/watch-shelf.component';
import {
  FOR_YOU_TOPIC_ID,
  onboardingDesks,
  storyMatchesTopic,
  storySubtopic,
  storyTopic,
  toggleFollowedTopicIds,
  topicLabel,
  TOPICS,
  Topic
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

type FrontBoard = {
  today: StorySummary[];
  underLead: StorySummary[];
  remainder: StorySummary[];
};

@Component({
    selector: 'app-home',
    imports: [CommonModule, RouterLink, BiasBarComponent, TopicMarkComponent, WelcomeDialogComponent, WatchShelfComponent],
    templateUrl: './home.component.html',
    styleUrl: './home.component.css'
})
export class HomeComponent implements OnInit, OnDestroy {
  listError: string | null = null;

  stories: StorySummary[] = [];
  loadingList = true;
  feedItems: FeedItem[] = [];
  clips: WatchClip[] = [];
  loadingFeed = true;
  feedError: string | null = null;
  openError: string | null = null;
  openingUrl: string | null = null;
  topicId = FOR_YOU_TOPIC_ID;
  subtopicId: string | null = null;
  query = '';
  railAtStart = true;
  railAtEnd = true;
  readonly similarTopics = onboardingDesks().slice(0, 7);
  followingId: string | null = null;
  followError = '';
  private hiddenImages = new Set<number>();
  private hiddenFeedImages = new Set<string>();
  private querySub?: Subscription;
  private railRow?: HTMLElement;
  private readonly welcomeDismissedKey = 'news-rater.welcome-dismissed';
  private readonly railSize = 6;
  private readonly todayLimit = 3;
  private readonly todayMinimum = 5;
  private readonly underLeadLimit = 2;
  private readonly latestLimit = 8;
  /** Desk bands and More stories stop here so the front page stays a finite scroll. */
  private readonly topicBlockLimit = 3;
  private readonly topicBlockStoryLimit = 6;
  private readonly moreStoriesLimit = 9;
  private welcomeDismissed = this.readWelcomeDismissed();

  @ViewChild('railRow') set railRowRef(ref: ElementRef<HTMLElement> | undefined) {
    this.railRow = ref?.nativeElement;
    this.queueRailMeasure();
  }

  constructor(
    private api: StoryApiService,
    private accounts: AccountApiService,
    private route: ActivatedRoute,
    private router: Router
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
    this.loadWatch();
  }

  ngOnDestroy(): void {
    this.querySub?.unsubscribe();
  }

  get visibleStories(): StorySummary[] {
    const q = this.query.toLowerCase();
    const matched = this.stories.filter((story) => {
      if (!storyMatchesTopic(story.title, this.topicId, this.subtopicId)) {
        return false;
      }
      if (!q) {
        return true;
      }
      return story.title.toLowerCase().includes(q) || (story.summary ?? '').toLowerCase().includes(q);
    });
    return this.partitionSavedDesks(matched);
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

  /** Performances sit on For you only, and only when a clip was stored. */
  get showWatch(): boolean {
    return this.topicId === FOR_YOU_TOPIC_ID && !this.subtopicId && this.clips.length > 0;
  }

  get lead(): StorySummary | undefined {
    return this.visibleStories[0];
  }

  /** First visit for a guest, and only when the lead still has a photo that loaded. */
  get welcomeOpen(): boolean {
    if (!this.accounts.settled() || this.accounts.account() !== null) {
      return false;
    }
    const story = this.lead;
    return !this.welcomeDismissed && !this.loadingList && !!story && this.showImage(story);
  }

  /** One story per desk, before the rows under the lead. Omitted when the pool is short. */
  get todayStories(): StorySummary[] {
    return this.frontBoard.today;
  }

  /** The next stories after Today, still above the topic desks. */
  get underLeadStories(): StorySummary[] {
    return this.frontBoard.underLead;
  }

  /** Count of stories on this page, for the line above Today. */
  get pageStoryLabel(): string {
    const count = this.visibleStories.length;
    return `${count} ${count === 1 ? 'story' : 'stories'}`;
  }

  /** Newest articles from the day, capped so Latest stays a short list. */
  get latestItems(): FeedItem[] {
    return this.feedItems.slice(0, this.latestLimit);
  }

  /** Desk name for a row under the lead. The kicker links to that topic. */
  deskFor(story: StorySummary): { id: string; label: string } | null {
    const topic = storyTopic(story.title);
    return topic ? { id: topic.id, label: topic.label } : null;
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
    const stories = this.frontBoard.remainder;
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
      .slice(0, this.topicBlockLimit)
      .map((bucket) => {
        const shown = bucket.stories.slice(0, this.topicBlockStoryLimit);
        return {
          id: bucket.id,
          label: bucket.label,
          topicId: bucket.topicId,
          subtopicId: bucket.subtopicId,
          storyIds: shown.map((story) => story.id),
          segments: this.segmentsFor(shown)
        };
      });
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
    const stories = this.storiesOutsideTopics()
      .filter((story) => !railIds.has(story.id))
      .slice(0, this.moreStoriesLimit);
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

  /**
   * A published event opens that briefing. A headline still on review stays
   * in the list. Any other headline is stored through the same create path,
   * then opened.
   */
  openLatest(item: FeedItem, event: Event): void {
    if (item.storyId != null || item.awaitingReview) {
      return;
    }
    event.preventDefault();
    if (this.openingUrl) {
      return;
    }
    this.openingUrl = item.url;
    this.openError = null;
    this.api.create({ title: item.headline, urls: [item.url] }).subscribe({
      next: (story) => {
        this.openingUrl = null;
        void this.router.navigate(['/stories', story.id]);
      },
      error: () => {
        this.openingUrl = null;
        this.openError = 'Could not open that story.';
      }
    });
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

  loadStories(): void {
    this.loadingList = true;
    this.listError = null;
    this.api.list().subscribe({
      next: (stories) => {
        this.stories = stories;
        this.loadingList = false;
      },
      error: () => {
        this.stories = [];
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

  loadWatch(): void {
    this.api.watch().subscribe({
      next: (clips) => {
        this.clips = clips ?? [];
      },
      error: () => {
        this.clips = [];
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
    return this.frontBoard.remainder.filter((story) => !grouped.has(story.id));
  }

  /**
   * Lead stays the first visible story. Everything else is ranked once:
   * article count, then tracked total, then the current list order.
   * Saved desks then lead the rows under the lead, still in that rank
   * inside each tier. A story id is used once.
   */
  private get frontBoard(): FrontBoard {
    const ordered = this.partitionSavedDesks(this.rankStories(this.visibleStories.slice(1)));
    const today: StorySummary[] = [];
    if (ordered.length >= this.todayMinimum) {
      const seenTopics = new Set<string>();
      for (const story of ordered) {
        if (today.length >= this.todayLimit) {
          break;
        }
        const topicKey = storyTopic(story.title)?.id ?? '';
        if (seenTopics.has(topicKey)) {
          continue;
        }
        seenTopics.add(topicKey);
        today.push(story);
      }
    }
    const todayIds = new Set(today.map((story) => story.id));
    const afterToday = ordered.filter((story) => !todayIds.has(story.id));
    return {
      today,
      underLead: afterToday.slice(0, this.underLeadLimit),
      remainder: afterToday.slice(this.underLeadLimit)
    };
  }

  /** For you, with saved desks and no search: matching stories keep their order and come first. */
  private partitionSavedDesks(stories: StorySummary[]): StorySummary[] {
    if (!this.prefersSavedDesks()) {
      return stories;
    }
    const lead: StorySummary[] = [];
    const rest: StorySummary[] = [];
    for (const story of stories) {
      if (this.matchesSavedDesk(story)) {
        lead.push(story);
      } else {
        rest.push(story);
      }
    }
    return lead.concat(rest);
  }

  private prefersSavedDesks(): boolean {
    return this.topicId === FOR_YOU_TOPIC_ID
      && !this.subtopicId
      && !this.query
      && this.savedDeskIds().length > 0;
  }

  private savedDeskIds(): string[] {
    return this.accounts.account()?.topicIds ?? [];
  }

  isFollowed(id: string): boolean {
    return this.savedDeskIds().includes(id);
  }

  followLabel(topic: Topic): string {
    return this.isFollowed(topic.id) ? `Following ${topic.label}` : `Follow ${topic.label}`;
  }

  follow(topic: Topic): void {
    if (this.followingId) {
      return;
    }
    const account = this.accounts.account();
    if (!account) {
      void this.router.navigate(['/signup']);
      return;
    }
    const topicIds = toggleFollowedTopicIds(account.topicIds, topic.id);
    this.followingId = topic.id;
    this.followError = '';
    this.accounts.onboarding(topicIds).subscribe({
      next: () => {
        this.followingId = null;
      },
      error: () => {
        this.followingId = null;
        this.followError = 'Could not update that desk. Try again.';
      }
    });
  }

  private matchesSavedDesk(story: StorySummary): boolean {
    return this.savedDeskIds().some((id) => storyMatchesTopic(story.title, id));
  }

  private rankStories(stories: StorySummary[]): StorySummary[] {
    return stories
      .map((story, index) => ({ story, index }))
      .sort((left, right) => {
        const byCount = right.story.articleCount - left.story.articleCount;
        if (byCount !== 0) {
          return byCount;
        }
        const byTracked = right.story.distribution.trackedTotal - left.story.distribution.trackedTotal;
        if (byTracked !== 0) {
          return byTracked;
        }
        return left.index - right.index;
      })
      .map((entry) => entry.story);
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
}
