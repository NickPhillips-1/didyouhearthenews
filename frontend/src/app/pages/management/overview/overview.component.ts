import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap } from 'rxjs';
import {
  ManagementActivityItem,
  ManagementAttention,
  ManagementDashboard,
  ManagementMetric,
  ManagementSeverity,
  StorySummary,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { frontPageStoryIds } from '../../home/front-page';
import {
  ACTIVITY_SENTENCES,
  ATTENTION_COPY,
  COVERAGE_UPDATES,
  DIRECTION_LABELS,
  METRIC_COPY,
  METRIC_SAMPLE_NOUN,
  MONITOR_STATUS_LABELS,
  MONITOR_STATUS_TONE,
  MORE_REVIEWS_NEEDED,
  NOTHING_NEEDS_ATTENTION,
  REVIEW_ARTICLES,
  SEVERITY_LABELS,
  SEVERITY_TONE,
  TARGET_ROUTES,
  targetQuery,
} from '../shared/copy';
import { formatChange, formatEstimate, formatInterval, formatMetric, ofTotal, shortDate } from '../shared/format';
import { formatCount, nounFor, pluralize } from '../shared/plural';
import { ManagementLiveService } from '../shell/management-live.service';
import { CoverageBarComponent } from '../shared/coverage-bar.component';
import {
  AgoPipe,
  ErrorStateComponent,
  ExactTimePipe,
  PageHeaderComponent,
  PluralPipe,
  SkeletonComponent,
  StatusPillComponent,
} from '../shared/ui';

interface SiteMetric {
  label: string;
  value: string;
  detail: string | null;
  link: string;
  query: Record<string, string>;
}

interface FunnelStep {
  label: string;
  value: string;
  meaning: string;
}

interface AttentionRow {
  item: ManagementAttention;
  title: string;
  what: string;
  why: string;
  action: string;
  severity: string;
  tone: ReturnType<typeof severityTone>;
  link: string;
  query: Record<string, string>;
}

interface AccuracyFact {
  label: string;
  explanation: string;
  value: string;
  interval: string | null;
  sample: string;
}

interface BehaviorFact {
  label: string;
  explanation: string;
  value: string;
  sample: string | null;
  previous: string | null;
  change: string | null;
}

interface ActivityRow {
  item: ManagementActivityItem;
  sentence: string;
}

type Load<T> = { ok: true; value: T } | { ok: false; error: unknown };

const SEVERITY_ORDER: Record<ManagementSeverity, number> = { CRITICAL: 0, WARNING: 1, INFO: 2 };

function severityTone(severity: ManagementSeverity) {
  return SEVERITY_TONE[severity];
}

/** Overview: what is on the website, what needs attention, coverage, grouping, and the newest activity. */
@Component({
  selector: 'app-mgmt-overview',
  imports: [
    RouterLink,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    ErrorStateComponent,
    CoverageBarComponent,
    AgoPipe,
    ExactTimePipe,
    PluralPipe,
  ],
  templateUrl: './overview.component.html',
  styleUrl: './overview.component.css',
})
export class OverviewComponent {
  private readonly api = inject(StoryApiService);
  readonly live = inject(ManagementLiveService);

  readonly dashboard = signal<ManagementDashboard | null>(null);
  readonly error = signal<unknown>(null);
  readonly frontPage = signal<number | null>(null);

  readonly moreReviewsNeeded = MORE_REVIEWS_NEEDED;
  readonly reviewArticles = REVIEW_ARTICLES;
  readonly nothingNeedsAttention = NOTHING_NEEDS_ATTENTION;
  readonly coverageUpdates = COVERAGE_UPDATES;

  private readonly reload = new Subject<void>();
  private readonly reloadFrontPage = new Subject<void>();

  readonly metrics = computed<SiteMetric[]>(() => {
    const site = this.dashboard()?.site;
    if (!site) {
      return [];
    }
    const frontPage = this.frontPage();
    const metrics: SiteMetric[] = [
      {
        label: 'Published stories',
        value: formatCount(site.publishedStories),
        detail: frontPage == null ? null : `${formatCount(frontPage)} on the front page`,
        link: TARGET_ROUTES.STORIES,
        query: { filter: 'published' },
      },
      {
        label: 'Published articles',
        value: formatCount(site.publishedArticles),
        detail: `In ${pluralize(site.publishedStories, 'published story', 'published stories')}`,
        link: TARGET_ROUTES.STORIES,
        query: { filter: 'published', sort: 'articles' },
      },
      {
        label: 'Articles collected',
        value: formatCount(site.articlesCollected),
        detail: `${formatCount(site.articlesCollectedLast24h)} in the last 24 hours`,
        link: TARGET_ROUTES.NEWS_SOURCES,
        query: { sort: 'articles', order: 'desc' },
      },
      {
        label: 'Stories with multiple news sources',
        value: formatCount(site.multiSourceStories),
        detail: `${pluralize(site.singleArticleStories, 'story', 'stories')} with one article`,
        link: TARGET_ROUTES.STORIES,
        query: { filter: 'multi_source' },
      },
      {
        label: 'Articles waiting for review',
        value: formatCount(site.articlesWaitingForReview),
        detail: null,
        link: TARGET_ROUTES.NEEDS_REVIEW,
        query: { category: 'MAY_BELONG_TOGETHER' },
      },
      {
        label: 'Active news sources',
        value: formatCount(site.activeNewsSources),
        detail: `${formatCount(site.approvedNewsSources)} approved of ${pluralize(site.newsSources, 'news source')}`,
        link: TARGET_ROUTES.NEWS_SOURCES,
        query: { tab: 'approved' },
      },
    ];
    return metrics;
  });

  /** Collected, grouped, waiting, left out, and published are different states; each gets its own line. */
  readonly funnel = computed<FunnelStep[]>(() => {
    const site = this.dashboard()?.site;
    if (!site) {
      return [];
    }
    return [
      {
        label: 'Collected',
        value: pluralize(site.articlesCollected, 'article'),
        meaning: "We know the headline, link, photo, and time. The article text isn't stored.",
      },
      {
        label: 'Grouped into stories',
        value: pluralize(site.articlesGrouped, 'article'),
        meaning: 'Placed in a story by the algorithm or by an administrator.',
      },
      {
        label: 'Waiting for review',
        value: pluralize(site.articlesWaitingForReview, 'article'),
        meaning: "The algorithm found a possible story but didn't decide on its own.",
      },
      {
        label: 'Left out',
        value: pluralize(site.articlesLeftOut, 'article'),
        meaning: 'Rejected by an administrator, or missing a headline or link.',
      },
      {
        label: 'On the website',
        value: pluralize(site.publishedArticles, 'article'),
        meaning: 'In a published story, from an approved news source.',
      },
    ];
  });

  readonly storyFacts = computed<string[]>(() => {
    const site = this.dashboard()?.site;
    if (!site) {
      return [];
    }
    const facts = [
      pluralize(site.publishedStories, 'published story', 'published stories'),
      `${formatCount(site.hiddenStories)} hidden`,
      `${formatCount(site.unpublishedStories)} not on the website`,
      `${pluralize(site.singleArticleStories, 'story', 'stories')} with one article`,
      `${pluralize(site.multiArticleStories, 'story', 'stories')} with more than one`,
    ];
    const frontPage = this.frontPage();
    if (frontPage != null) {
      facts.push(`${formatCount(frontPage)} on the front page`);
    }
    return facts;
  });

  readonly attention = computed<AttentionRow[]>(() => {
    const items = [...(this.dashboard()?.attention ?? [])];
    items.sort((a, b) => SEVERITY_ORDER[a.severity] - SEVERITY_ORDER[b.severity]);
    return items.map((item) => {
      const copy = ATTENTION_COPY[item.code];
      return {
        item,
        title: copy.title,
        what: copy.what(item.count),
        why: copy.why,
        action: copy.action,
        severity: SEVERITY_LABELS[item.severity],
        tone: severityTone(item.severity),
        link: TARGET_ROUTES[item.target],
        query: targetQuery(item.target, item.targetFilter),
      };
    });
  });

  readonly groupingStatus = computed(() => {
    const status = this.dashboard()?.grouping.status ?? 'MORE_DATA_NEEDED';
    return { label: MONITOR_STATUS_LABELS[status], tone: MONITOR_STATUS_TONE[status] };
  });

  readonly accuracy = computed<AccuracyFact[] | null>(() => {
    const grouping = this.dashboard()?.grouping;
    if (!grouping || !grouping.precision.enoughData) {
      return null;
    }
    const facts: AccuracyFact[] = [];
    for (const [code, estimate] of [
      ['precision', grouping.precision],
      ['recall', grouping.recall],
      ['f1', grouping.f1],
    ] as const) {
      const value = formatEstimate(estimate);
      if (!value) {
        continue;
      }
      facts.push({
        label: METRIC_COPY[code].label,
        explanation: METRIC_COPY[code].explanation,
        value,
        interval: formatInterval(estimate),
        sample: `Based on ${pluralize(estimate.denominator, 'review')}`,
      });
    }
    return facts;
  });

  readonly reviewsDone = computed(() => {
    const grouping = this.dashboard()?.grouping;
    if (!grouping) {
      return '';
    }
    const done = `${pluralize(grouping.completedReviews, 'review')} completed`;
    const minimum = grouping.precision.minimum;
    return minimum > 0 ? `${done} · ${formatCount(minimum)} needed` : done;
  });

  readonly behavior = computed<BehaviorFact[]>(() =>
    (this.dashboard()?.grouping.metrics ?? []).map((metric) => this.behaviorFact(metric)),
  );

  readonly comparedWith = computed(() => {
    const grouping = this.dashboard()?.grouping;
    const from = shortDate(grouping?.baselineFrom);
    const to = shortDate(grouping?.baselineTo);
    return from && to ? `Compared with ${from} to ${to}` : null;
  });

  readonly activity = computed<ActivityRow[]>(() =>
    (this.dashboard()?.recent ?? []).slice(0, 10).map((item) => ({ item, sentence: ACTIVITY_SENTENCES[item.type](item) })),
  );

  constructor() {
    this.reload
      .pipe(
        switchMap(() =>
          this.api.managementDashboard().pipe(
            map((value): Load<ManagementDashboard> => ({ ok: true, value })),
            catchError((error: unknown) => of<Load<ManagementDashboard>>({ ok: false, error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result.ok) {
          this.dashboard.set(result.value);
          this.error.set(null);
          this.live.readOnly.set(result.value.readOnly);
          this.live.markUpdated();
        } else if (this.dashboard()) {
          this.live.markFailed();
        } else {
          this.error.set(result.error);
        }
      });
    this.reloadFrontPage
      .pipe(
        switchMap(() => this.api.list().pipe(catchError(() => of<StorySummary[] | null>(null)))),
        takeUntilDestroyed(),
      )
      .subscribe((stories) => this.frontPage.set(stories ? frontPageStoryIds(stories).length : null));
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.load();
  }

  load(): void {
    this.reload.next();
    this.reloadFrontPage.next();
  }

  private behaviorFact(metric: ManagementMetric): BehaviorFact {
    const copy = METRIC_COPY[metric.code];
    const noun = METRIC_SAMPLE_NOUN[metric.code];
    const hasValue = metric.available && metric.current != null && !(metric.unit === 'RATIO' && !(metric.currentSample ?? 0));
    const value = hasValue ? formatMetric(metric.current, metric.unit) : null;
    const sample =
      hasValue && metric.unit === 'RATIO' && metric.currentNumerator != null && metric.currentSample != null
        ? `${ofTotal(metric.currentNumerator, metric.currentSample)} ${nounFor(metric.currentSample, noun)}`
        : hasValue && metric.currentSample != null
          ? `Based on ${pluralize(metric.currentSample, noun)}`
          : null;
    const hasBaseline = metric.baseline != null && !(metric.unit === 'RATIO' && !(metric.baselineSample ?? 0));
    const previous = hasBaseline ? formatMetric(metric.baseline, metric.unit) : null;
    const change = hasValue && hasBaseline ? formatChange(metric.change, metric.unit) : null;
    return {
      label: copy.label,
      explanation: copy.explanation,
      value: value ?? (metric.available ? 'No data yet' : 'Not available yet'),
      sample,
      previous,
      change: change && metric.direction ? `${change} (${DIRECTION_LABELS[metric.direction].toLowerCase()})` : change,
    };
  }
}
