import { Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { StoryApiService } from '../../story-api.service';
import { CoveragePoint, FeedItem, SideHeadline, StorySummary } from '../../models';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { MyNewsBiasComponent } from '../../my-news-bias/my-news-bias.component';
import { SimilarTopicsComponent } from '../../similar-topics/similar-topics.component';
import { WelcomeDialogComponent } from '../../welcome-dialog/welcome-dialog.component';
import {
  FOR_YOU_TOPIC_ID,
  storySubtopic,
  storyTopic,
  topicLabel,
  TOPICS
} from '../../topics';
import { DailyBriefing, EditionDesk } from './front-page';
import {
  dailyBriefing,
  edition,
  eventTime,
  FrontPageView,
  latest,
  timestamp,
  topNewsStories,
  supportingTopStories,
  uneven
} from './front-page';

@Component({
  selector: 'app-home',
  imports: [CommonModule, RouterLink, BiasBarComponent, WelcomeDialogComponent, MyNewsBiasComponent, SimilarTopicsComponent],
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
  openError: string | null = null;
  openingUrl: string | null = null;
  topicId = FOR_YOU_TOPIC_ID;
  subtopicId: string | null = null;
  query = '';
  readonly eventTime = eventTime;
  readonly timestamp = timestamp;
  readonly uneven = uneven;
  private hiddenImages = new Set<number>();
  private hiddenFeedImages = new Set<string>();
  private photoEpoch = 0;
  private cachedPage: ReturnType<typeof edition> | null = null;
  private cachedPageStories: StorySummary[] | null = null;
  private cachedPageEpoch = -1;
  private cachedTopicId = '';
  private cachedSubtopicId: string | null = null;
  private cachedQuery: string | null = null;
  private cachedSaved = '';
  private rankingEmail: string | null | undefined = undefined;
  private rankingDesks: string[] = [];
  private cachedLead: StorySummary | undefined;
  private cachedLeadPage: ReturnType<typeof edition> | null = null;
  private cachedLeadEpoch = -1;
  private cachedTopicSections: EditionDesk[] | null = null;
  private cachedTopicPage: ReturnType<typeof edition> | null = null;
  private cachedTopicLeadId: number | undefined;
  private cachedTopicTopicId = '';
  private cachedTopicSubtopicId: string | null = null;
  private cachedDifferenceStories: StorySummary[] | null = null;
  private cachedDifferencePage: ReturnType<typeof edition> | null = null;
  private cachedDifferenceLeadId: number | undefined;
  private querySub?: Subscription;
  private readonly welcomeDismissedKey = 'news-rater.welcome-dismissed';
  private welcomeDismissed = this.readWelcomeDismissed();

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
      this.refreshRankingDesks();
    });
    this.loadStories();
    this.loadFeed();
  }

  ngOnDestroy(): void {
    this.querySub?.unsubscribe();
  }

  get page() {
    const saved = this.savedDeskIds().join('\0');
    if (
      this.cachedPage &&
      this.cachedPageStories === this.stories &&
      this.cachedPageEpoch === this.photoEpoch &&
      this.cachedTopicId === this.topicId &&
      this.cachedSubtopicId === this.subtopicId &&
      this.cachedQuery === this.query &&
      this.cachedSaved === saved
    ) {
      return this.cachedPage;
    }
    this.cachedPage = edition(this.stories.filter((story) => !!this.photo(story)), this.view);
    this.cachedPageStories = this.stories;
    this.cachedPageEpoch = this.photoEpoch;
    this.cachedTopicId = this.topicId;
    this.cachedSubtopicId = this.subtopicId;
    this.cachedQuery = this.query;
    this.cachedSaved = saved;
    this.cachedLeadPage = null;
    this.cachedTopicPage = null;
    this.cachedDifferencePage = null;
    return this.cachedPage;
  }

  get lead(): StorySummary | undefined {
    const page = this.page;
    if (this.cachedLeadPage === page && this.cachedLeadEpoch === this.photoEpoch) {
      return this.cachedLead;
    }
    this.cachedLead = page.all[0];
    this.cachedLeadPage = page;
    this.cachedLeadEpoch = this.photoEpoch;
    this.cachedTopicPage = null;
    this.cachedDifferencePage = null;
    return this.cachedLead;
  }

  get topicSections(): EditionDesk[] {
    const page = this.page;
    const leadId = this.lead?.id;
    if (
      this.cachedTopicSections &&
      this.cachedTopicPage === page &&
      this.cachedTopicLeadId === leadId &&
      this.cachedTopicTopicId === this.topicId &&
      this.cachedTopicSubtopicId === this.subtopicId
    ) {
      return this.cachedTopicSections;
    }
    const held = new Set(page.differences.map((story) => story.id));
    const listed = new Set([
      ...(this.briefing ? this.topNewsStories.map((story) => story.id) : leadId != null ? [leadId] : []),
      ...this.supportingStories.map((story) => story.id),
    ]);
    const desks = new Map<string, EditionDesk>();
    for (const story of page.all) {
      if (listed.has(story.id) || held.has(story.id)) {
        continue;
      }
      const broad = this.topicId === FOR_YOU_TOPIC_ID;
      const desk = broad
        ? storyTopic(story.title)
        : !this.subtopicId
          ? storySubtopic(story.title, this.topicId)
          : null;
      const id = desk?.id ?? 'other';
      if (!desks.has(id)) {
        desks.set(id, {
          label: desk?.label ?? 'More stories',
          query: !desk ? null : broad ? { topic: id } : { topic: this.topicId, subtopic: id },
          stories: [],
        });
      }
      desks.get(id)!.stories.push(story);
    }
    this.cachedTopicSections = [...desks.values()].sort((left, right) =>
      Number(left.label === 'More stories') - Number(right.label === 'More stories')
    );
    this.cachedTopicPage = page;
    this.cachedTopicLeadId = leadId;
    this.cachedTopicTopicId = this.topicId;
    this.cachedTopicSubtopicId = this.subtopicId;
    return this.cachedTopicSections;
  }

  /** Lead emphasis first, then edition stories that clear the uneven-coverage gate. */
  get coverageDifferenceStories(): StorySummary[] {
    const page = this.page;
    const lead = this.lead;
    if (
      this.cachedDifferenceStories &&
      this.cachedDifferencePage === page &&
      this.cachedDifferenceLeadId === lead?.id
    ) {
      return this.cachedDifferenceStories;
    }
    const rows: StorySummary[] = [];
    if (lead && (this.emphasisLine(lead) || this.uneven(lead))) {
      rows.push(lead);
    }
    for (const story of page.differences) {
      if (!rows.some((row) => row.id === story.id)) {
        rows.push(story);
      }
    }
    this.cachedDifferenceStories = rows;
    this.cachedDifferencePage = page;
    this.cachedDifferenceLeadId = lead?.id;
    return rows;
  }

  get latestItems(): FeedItem[] {
    return latest(this.feedItems.filter((item) => this.showFeedImage(item)));
  }

  /** For you with a pictured lead. Topic and search pages keep the current heading. */
  get briefing(): DailyBriefing | null {
    if (this.subject || !this.lead) {
      return null;
    }
    return dailyBriefing(this.page.all);
  }

  /** Headlines under Daily Briefing, in the same column. Empty when the briefing is off. */
  get topNewsStories(): StorySummary[] {
    return this.briefing ? topNewsStories(this.page.all) : [];
  }

  /** Pictured stories under the lead. On For you, up to four in edition order; else remaining top stories. */
  get supportingStories(): StorySummary[] {
    const leadId = this.lead?.id;
    if (leadId == null) {
      return [];
    }
    if (this.briefing) {
      return supportingTopStories(this.page.all, leadId);
    }
    return this.page.top.filter((story) => story.id !== leadId);
  }

  /** Leading API percent, then the publication count when one exists. */
  coverageCaption(story: StorySummary): string | null {
    const dist = story.distribution;
    const sources = story.reading?.publicationCount || story.articleCount;
    if (!sources) {
      return null;
    }
    const noun = sources === 1 ? 'source' : 'sources';
    if (dist.trackedTotal === 0) {
      return `${sources} ${noun}`;
    }
    const sides = [
      { label: 'Left', pct: dist.leftPct },
      { label: 'Center', pct: dist.centerPct },
      { label: 'Right', pct: dist.rightPct },
    ];
    let lead = sides[0];
    for (const side of sides) {
      if (side.pct > lead.pct) {
        lead = side;
      }
    }
    return `${lead.pct}% ${lead.label} coverage: ${sources} ${noun}`;
  }

  get reader() {
    return this.accounts.account();
  }

  get subject(): string {
    const label = this.topicId === FOR_YOU_TOPIC_ID ? '' : topicLabel(this.topicId, this.subtopicId);
    return [label, this.query ? `“${this.query}”` : ''].filter(Boolean).join(' · ');
  }

  get emptyMatchLabel(): string {
    if (this.query && this.topicId !== FOR_YOU_TOPIC_ID) {
      return `${topicLabel(this.topicId, this.subtopicId)} for “${this.query}”`;
    }
    return this.query ? `“${this.query}”` : topicLabel(this.topicId, this.subtopicId);
  }

  /** First visit for a guest, and only when the lead still has a photo that loaded. */
  get welcomeOpen(): boolean {
    if (!this.accounts.settled() || this.accounts.account() !== null) {
      return false;
    }
    const story = this.lead;
    return !this.welcomeDismissed && !this.loadingList && !!story && !!this.photo(story);
  }

  deskFor(story: StorySummary): { id: string; label: string } | null {
    const topic = storyTopic(story.title);
    return topic ? { id: topic.id, label: topic.label } : null;
  }

  deskForFeed(item: FeedItem): string | null {
    const story = this.storyForFeed(item);
    const topic = storyTopic(story?.title ?? item.headline);
    return topic?.label ?? null;
  }

  similarTopicImages(): Record<string, string> {
    const images: Record<string, string> = {};
    const ids = new Set(['business', 'technology', 'economy', 'media']);
    for (const story of this.stories) {
      const id = storyTopic(story.title)?.id;
      const image = id && ids.has(id) ? this.photo(story) : null;
      if (id && image && !images[id]) {
        images[id] = image;
      }
    }
    for (const item of this.feedItems) {
      const id = storyTopic(item.headline)?.id;
      if (id && ids.has(id) && !images[id] && this.showFeedImage(item) && item.imageUrl) {
        images[id] = item.imageUrl;
      }
    }
    return images;
  }

  photo(story: StorySummary): string | null {
    if (this.hiddenImages.has(story.id)) {
      return null;
    }
    return story.reading?.photo?.imageUrl || story.imageUrl;
  }

  hideImage(id: number): void {
    this.hiddenImages.add(id);
    this.photoEpoch += 1;
  }

  showFeedImage(item: FeedItem): boolean {
    return !!item.imageUrl && !this.hiddenFeedImages.has(item.url);
  }

  hideFeedImage(url: string): void {
    this.hiddenFeedImages.add(url);
    this.feedItems = [...this.feedItems];
  }

  publicationLabel(story: StorySummary): string | null {
    const count = story.reading?.publicationCount;
    if (!count) {
      return null;
    }
    return `${count} ${count === 1 ? 'publication' : 'publications'}`;
  }

  timeLabel(story: StorySummary): string {
    const time = eventTime(story);
    if (timestamp(story.reading?.developmentAt) === time) {
      return 'Updated';
    }
    return timestamp(story.reading?.latestReportAt) === time ? 'Latest report' : 'Briefing';
  }

  dek(story: StorySummary): { text: string; source: string | null; url: string | null; headlineOnly: boolean } | null {
    const reading = story.reading;
    if (reading?.summary && reading.source && reading.url) {
      return {
        text: reading.summary,
        source: reading.source,
        url: reading.url,
        headlineOnly: reading.headlineOnly
      };
    }
    if (story.summary && !clusterOverview(story.summary)) {
      return { text: story.summary, source: null, url: null, headlineOnly: false };
    }
    return null;
  }

  differences(story: StorySummary): CoveragePoint[] | null {
    const points = story.difference ?? [];
    return points.length >= 2 ? points : null;
  }

  headlineSides(story: StorySummary): SideHeadline[] | null {
    const sides = story.sides ?? [];
    const titles = new Set(sides.map((side) => side.title.trim().toLowerCase()).filter(Boolean));
    return sides.length >= 2 && titles.size >= 2 ? sides : null;
  }

  emphasisLine(story: StorySummary): string | null {
    const sides = this.headlineSides(story);
    if (sides) {
      const count = sides.length;
      return `${count} ${count === 1 ? 'headline' : 'headlines'} emphasize different parts of the same event.`;
    }
    if (this.differences(story)) {
      return 'The collected ledes emphasize different parts of the same event.';
    }
    return null;
  }

  leanLabel(side: string): string {
    if (side === 'LEFT') {
      return 'Lean left';
    }
    if (side === 'RIGHT') {
      return 'Lean right';
    }
    if (side === 'CENTER') {
      return 'Center';
    }
    return side;
  }

  storyForFeed(item: FeedItem): StorySummary | undefined {
    return item.storyId != null ? this.stories.find((story) => story.id === item.storyId) : undefined;
  }

  feedPublicationLabel(item: FeedItem): string | null {
    const story = this.storyForFeed(item);
    return story ? this.publicationLabel(story) : null;
  }

  /**
   * A known briefing opens that story. Any other headline is stored through
   * the same create path, then opened.
   */
  openLatest(item: FeedItem, event: Event): void {
    if (item.storyId != null) {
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

  private readWelcomeDismissed(): boolean {
    try {
      return localStorage.getItem(this.welcomeDismissedKey) === '1';
    } catch {
      return false;
    }
  }

  private get view(): FrontPageView {
    return {
      topicId: this.topicId,
      subtopicId: this.subtopicId,
      query: this.query,
      savedDeskIds: this.savedDeskIds()
    };
  }

  private savedDeskIds(): string[] {
    const email = this.accounts.account()?.email ?? null;
    if (this.rankingEmail === undefined || this.rankingEmail !== email) {
      this.refreshRankingDesks();
    }
    return this.rankingDesks;
  }

  private refreshRankingDesks(): void {
    const reader = this.accounts.account();
    this.rankingEmail = reader?.email ?? null;
    this.rankingDesks = [...(reader?.topicIds ?? [])];
  }
}

function clusterOverview(summary: string): boolean {
  const text = summary.trim();
  return text.startsWith('Reports on ') || text === 'One report is in.';
}
