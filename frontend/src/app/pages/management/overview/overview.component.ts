import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, catchError, forkJoin, map, of, switchMap } from 'rxjs';
import { ManagementLoadingHold } from '../shared/loading-hold';
import {
  ManagementAttention,
  ManagementDashboard,
  ManagementDashboardChart,
  ManagementHealth,
  ManagementOverviewMetric,
  ManagementOverviewRange,
  ManagementPerformance,
  ManagementSeverity,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  ATTENTION_COPY,
  CHECKING_HEALTH,
  MORE_REVIEWS_NEEDED,
  NO_RATINGS_MESSAGE,
  NOTHING_NEEDS_ATTENTION,
  OVERVIEW_DRIFT_LABELS,
  OVERVIEW_RANGE_LABELS,
  REVIEW_ARTICLES,
  SEVERITY_TONE,
  TARGET_ROUTES,
  Tone,
  targetQuery,
} from '../shared/copy';
import { formatDecimal, formatEstimate, formatInterval, formatMetric, formatPct, formatShare } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';
import { CoverageBarComponent } from '../shared/coverage-bar.component';
import { TrendChartComponent } from '../shared/trend-chart.component';
import {
  AgoPipe,
  ErrorStateComponent,
  ExactTimePipe,
  PageHeaderComponent,
  PluralPipe,
  SkeletonComponent,
  StatusPillComponent,
} from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  OVERVIEW_RANGES,
  changeTone,
  chartChange,
  chartValue,
  clusterSeries,
  healthFailed,
  performanceRange,
  siteMetricLabel,
} from './overview-view';

interface AttentionRow {
  item: ManagementAttention;
  title: string;
  what: string;
  why: string;
  action: string;
  tone: (typeof SEVERITY_TONE)[ManagementSeverity];
  link: string;
  query: Record<string, string>;
}

type Load<T> = { ok: true; value: T } | { ok: false; error: unknown };

const SEVERITY_ORDER: Record<ManagementSeverity, number> = { CRITICAL: 0, WARNING: 1, INFO: 2 };

/** Overview: site growth, attention, coverage, and grouping. */
@Component({
  selector: 'app-mgmt-overview',
  imports: [
    RouterLink,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    ErrorStateComponent,
    CoverageBarComponent,
    TrendChartComponent,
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
  private readonly hold = inject(ManagementLoadingHold);

  readonly dashboard = signal<ManagementDashboard | null>(null);
  readonly health = signal<ManagementHealth | null>(null);
  readonly charts = signal<Partial<Record<ManagementOverviewMetric, ManagementDashboardChart | null>>>({});
  readonly chart = computed(() => this.charts()[this.siteMetric()] ?? null);
  readonly performance = signal<ManagementPerformance | null>(null);
  readonly error = signal<unknown>(null);
  readonly chartsPending = signal(true);
  readonly performancePending = signal(true);
  readonly siteMetric = signal<ManagementOverviewMetric>('published_stories');
  readonly range = signal<ManagementOverviewRange>('7d');

  readonly siteMetricLabel = siteMetricLabel;
  readonly ranges = OVERVIEW_RANGES;
  readonly rangeLabels = OVERVIEW_RANGE_LABELS;
  readonly moreReviewsNeeded = MORE_REVIEWS_NEEDED;
  readonly reviewArticles = REVIEW_ARTICLES;
  readonly nothingNeedsAttention = NOTHING_NEEDS_ATTENTION;
  readonly checkingHealth = CHECKING_HEALTH;
  readonly noRatingsMessage = NO_RATINGS_MESSAGE;

  private readonly reload = new Subject<void>();
  private readonly reloadChart = new Subject<void>();
  private readonly reloadPerformance = new Subject<void>();
  private readonly reloadHealth = new Subject<void>();

  readonly siteLabel = computed(() => siteMetricLabel(this.siteMetric()));
  readonly heroValue = computed(() => chartValue(this.chart()));
  readonly heroChange = computed(() => chartChange(this.chart()));
  readonly heroTone = computed(() => changeTone(this.chart()));
  readonly heroUnit = computed(() => this.chart()?.unit ?? 'COUNT');
  readonly heroPoints = computed(() => this.chart()?.series ?? []);
  readonly heroHasChart = computed(() => this.heroPoints().some((point) => point.value != null));
  readonly coverageHasRatings = computed(() => {
    const coverage = this.dashboard()?.coverage;
    return coverage != null && coverage.state !== 'NO_RATINGS' && coverage.ratedArticles > 0;
  });
  readonly clusterHasChart = computed(() => this.cluster().points.some((point) => point.value != null));
  readonly clusterHasValue = computed(() => this.cluster().current != null);

  readonly kpis = computed(() => {
    const site = this.dashboard()?.site;
    const charts = this.charts();
    if (!site) {
      return [];
    }
    const delta = (metric: ManagementOverviewMetric, fallback: string | null = null) => {
      const chart = charts[metric] ?? null;
      return { hint: chartChange(chart) ?? fallback, tone: changeTone(chart) };
    };
    const stories = delta('published_stories');
    const articles = delta('published_articles');
    const sources = delta('active_news_sources', `${formatCount(site.approvedNewsSources)} approved`);
    const collected = delta('articles_collected', `${formatCount(site.articlesCollectedLast24h)} in the last day`);
    return [
      {
        metric: 'published_stories' as const,
        label: siteMetricLabel('published_stories'),
        value: formatCount(site.publishedStories),
        hint: stories.hint,
        tone: stories.tone,
      },
      {
        metric: 'published_articles' as const,
        label: siteMetricLabel('published_articles'),
        value: formatCount(site.publishedArticles),
        hint: articles.hint,
        tone: articles.tone,
      },
      {
        metric: 'active_news_sources' as const,
        label: siteMetricLabel('active_news_sources'),
        value: formatCount(site.activeNewsSources),
        hint: sources.hint,
        tone: sources.tone,
      },
      {
        metric: 'articles_collected' as const,
        label: siteMetricLabel('articles_collected'),
        value: formatCount(site.articlesCollected),
        hint: collected.hint,
        tone: collected.tone,
      },
    ];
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
        tone: SEVERITY_TONE[item.severity],
        link: TARGET_ROUTES[item.target],
        query: targetQuery(item.target, item.targetFilter),
      };
    });
  });

  readonly allClear = computed(() => {
    const health = this.health();
    return health != null && !healthFailed(health) && this.attention().length === 0;
  });

  readonly groupingStatus = computed(() => {
    const status = this.dashboard()?.grouping.status ?? 'MORE_DATA_NEEDED';
    const tone: Tone =
      status === 'NORMAL' ? 'ok' : status === 'NEEDS_ATTENTION' ? 'bad' : status === 'WORTH_CHECKING' ? 'warn' : 'muted';
    return { label: OVERVIEW_DRIFT_LABELS[status], tone };
  });

  readonly cluster = computed(() => clusterSeries(this.performance(), 'f1'));
  readonly clusterValue = computed(() => {
    const cluster = this.cluster();
    if (!cluster.available || cluster.current == null) {
      return '—';
    }
    return formatMetric(cluster.current, cluster.unit) ?? '—';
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

  readonly accuracyNote = computed(() => {
    const grouping = this.dashboard()?.grouping;
    if (!grouping?.precision.enoughData) {
      return null;
    }
    return {
      value: formatEstimate(grouping.precision),
      interval: formatInterval(grouping.precision),
      sample: `Based on ${pluralize(grouping.precision.denominator, 'review')}`,
    };
  });

  readonly clusterFacts = computed(() => {
    const grouping = this.dashboard()?.grouping;
    const merges = this.performance()?.accuracy.incorrectMerges;
    const size = grouping?.metrics.find((metric) => metric.code === 'average_story_size');
    return {
      reviews: grouping ? formatCount(grouping.completedReviews) : '—',
      incorrect: merges && merges.denominator > 0 ? formatCount(merges.numerator) : '—',
      storySize: formatDecimal(size?.current) ?? '—',
    };
  });

  readonly coverageShares = computed(() => {
    const precise = this.dashboard()?.coverage?.precise?.threeRated ?? [];
    if (precise.some((share) => share.share != null)) {
      return precise
        .filter((share) => share.lean !== 'UNRATED')
        .map((share) => ({
          id: share.lean.toLowerCase(),
          label: share.lean === 'RIGHT' ? 'Right' : share.lean === 'CENTER' ? 'Center' : 'Left',
          pct: formatShare(share.share) ?? '0%',
        }));
    }
    const three = this.dashboard()?.coverage?.threeWay;
    if (!three) {
      return [];
    }
    return [
      { id: 'left', label: 'Left', pct: formatPct(three.leftPct) ?? '0%' },
      { id: 'center', label: 'Center', pct: formatPct(three.centerPct) ?? '0%' },
      { id: 'right', label: 'Right', pct: formatPct(three.rightPct) ?? '0%' },
    ];
  });

  readonly coverageMix = computed(() => {
    const coverage = this.dashboard()?.coverage;
    if (!coverage || coverage.articles === 0) {
      return null;
    }
    const share = (count: number) => `${((count / coverage.articles) * 100).toFixed(1)}%`;
    return { rated: share(coverage.ratedArticles), unrated: share(coverage.unratedArticles) };
  });

  constructor() {
    this.reload
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.dashboard() == null;
          return this.api.managementDashboard().pipe(
            map((value): Load<ManagementDashboard> => ({ ok: true, value })),
            catchError((error: unknown) => of<Load<ManagementDashboard>>({ ok: false, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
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
    this.reloadHealth
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.health() == null;
          return this.api.managementHealth().pipe(
            catchError(() => of<ManagementHealth | null>(null)),
            switchMap((health) => this.hold.hold(health, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((health) => this.health.set(health));
    this.reloadChart
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.chartsPending();
          const range = this.range();
          const load = (metric: ManagementOverviewMetric) =>
            this.api.managementDashboardChart(metric, range).pipe(catchError(() => of<ManagementDashboardChart | null>(null)));
          return forkJoin({
            published_stories: load('published_stories'),
            published_articles: load('published_articles'),
            active_news_sources: load('active_news_sources'),
            articles_collected: load('articles_collected'),
          }).pipe(switchMap((charts) => this.hold.hold(charts, started, show)));
        }),
        takeUntilDestroyed(),
      )
      .subscribe((charts) => {
        this.charts.set(charts);
        this.chartsPending.set(false);
      });
    this.reloadPerformance
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.performancePending();
          return this.api.managementPerformance({ range: performanceRange(this.range()) }).pipe(
            catchError(() => of<ManagementPerformance | null>(null)),
            switchMap((page) => this.hold.hold(page, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((page) => {
        this.performance.set(page);
        this.performancePending.set(false);
      });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.load();
  }

  load(): void {
    this.reload.next();
    this.reloadHealth.next();
    this.reloadChart.next();
    this.reloadPerformance.next();
  }

  setSiteMetric(metric: ManagementOverviewMetric): void {
    this.siteMetric.set(metric);
  }

  setRange(range: ManagementOverviewRange): void {
    this.range.set(range);
    this.chartsPending.set(true);
    this.performancePending.set(true);
    this.reloadChart.next();
    this.reloadPerformance.next();
  }
}
