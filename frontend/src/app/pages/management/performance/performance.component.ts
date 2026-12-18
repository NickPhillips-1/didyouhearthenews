import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementBucket,
  ManagementDataset,
  ManagementMetricCode,
  ManagementMetricUnit,
  ManagementPerformance,
  ManagementPoint,
  ManagementRange,
  ManagementStoryRow,
  ManagementVersion,
  ManagementVersionComparison,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { PairReviewComponent } from '../evaluation/pair-review.component';
import {
  DATASET_EXPLANATIONS,
  DATASET_LABELS,
  MORE_REVIEWS_NEEDED,
  RANGE_LABELS,
  REVIEW_ARTICLES,
} from '../shared/copy';
import { TrendChartComponent } from '../shared/trend-chart.component';
import {
  EmptyStateComponent,
  ErrorStateComponent,
  PageHeaderComponent,
  SkeletonComponent,
  StatusPillComponent,
  TechnicalDetailsComponent,
} from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  PERFORMANCE_RANGES,
  PERFORMANCE_TABS,
  PerformanceQuery,
  PerformanceTab,
  PointView,
  STATUS_SENTENCES,
  accuracyViews,
  alertGroups,
  comparisonView,
  correctionActions,
  dateOf,
  isDateValue,
  keyFacts,
  metricGroups,
  newestFirst,
  notCounted,
  performanceApiQuery,
  performanceKey,
  pointView,
  rangeProblem,
  readPerformanceQuery,
  reviewsDone,
  statusView,
  storiesCorrected,
  versionView,
  windowLines,
} from './performance-view';

type Result = { ok: true; key: string; page: ManagementPerformance } | { ok: false; key: string; error: unknown };

const ESTIMATES = ['precision', 'recall', 'f1', 'incorrect_merges', 'incorrect_splits'] as const;

/** Algorithm performance: status, changes over time, accuracy reviews, and model versions. */
@Component({
  selector: 'app-mgmt-performance',
  imports: [
    RouterLink,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    TechnicalDetailsComponent,
    TrendChartComponent,
    PairReviewComponent,
  ],
  templateUrl: './performance.component.html',
  styleUrl: './performance.component.css',
})
export class PerformanceComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);

  readonly tabs = PERFORMANCE_TABS;
  readonly ranges = PERFORMANCE_RANGES;
  readonly rangeLabels = RANGE_LABELS;
  readonly datasetLabels = DATASET_LABELS;
  readonly datasetExplanations = DATASET_EXPLANATIONS;
  readonly moreReviews = MORE_REVIEWS_NEEDED;
  readonly reviewArticles = REVIEW_ARTICLES;
  readonly loadFailed = "Algorithm performance couldn't load.";

  readonly query = signal<PerformanceQuery>({ tab: 'overview', range: '7d', from: '', to: '', dataset: 'ROLLING' });
  readonly page = signal<ManagementPerformance | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly versions = signal<ManagementVersion[] | null>(null);
  readonly versionsUnavailable = signal(false);
  readonly comparison = signal<ManagementVersionComparison | null>(null);
  readonly compareFirst = signal('');
  readonly compareSecond = signal('');
  readonly point = signal<PointView | null>(null);
  readonly pointLabel = signal('');
  readonly pointLoading = signal(false);

  private started = false;
  private shownKey: string | null = null;
  private pointCode: ManagementMetricCode | null = null;
  private pointAt = '';
  private pointPage = 0;
  private pointStories: ManagementStoryRow[] = [];
  private readonly requests = new Subject<{ key: string }>();

  readonly problem = computed(() => rangeProblem(this.query()));

  readonly status = computed(() => {
    const page = this.page();
    return page ? statusView(page.status) : null;
  });

  readonly statusSentence = computed(() => {
    const page = this.page();
    return page ? STATUS_SENTENCES[page.status] : null;
  });

  readonly window = computed(() => {
    const page = this.page();
    return page ? windowLines(page) : null;
  });

  readonly facts = computed(() => {
    const page = this.page();
    return page ? keyFacts(page) : [];
  });

  readonly groups = computed(() => {
    const page = this.page();
    return page ? metricGroups(page) : [];
  });

  readonly alerts = computed(() => {
    const page = this.page();
    return page ? alertGroups(page, this.live.now()) : [];
  });

  readonly estimates = computed(() => {
    const page = this.page();
    return page ? accuracyViews(page.accuracy, ESTIMATES) : [];
  });

  readonly needsReviews = computed(() => {
    const page = this.page();
    return page != null && !page.accuracy.precision.enoughData;
  });

  readonly reviews = computed(() => {
    const page = this.page();
    return page ? reviewsDone(page.accuracy) : null;
  });

  readonly corrected = computed(() => {
    const page = this.page();
    return page ? storiesCorrected(page.accuracy.storiesCorrected) : null;
  });

  readonly actions = computed(() => {
    const page = this.page();
    return page ? correctionActions(page.accuracy.correctionActions) : null;
  });

  readonly aside = computed(() => {
    const page = this.page();
    return page ? notCounted(page.accuracy) : null;
  });

  readonly versionRows = computed(() => newestFirst(this.versions() ?? []).map((version) => versionView(version, this.live.now())));

  readonly compared = computed(() => (this.comparison() ? comparisonView(this.comparison()!) : null));

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key }) =>
          this.api.managementPerformance(performanceApiQuery(this.query())).pipe(
            map((page): Result => ({ ok: true, key, page })),
            catchError((error: unknown) => of<Result>({ ok: false, key, error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.live.updates.pipe(takeUntilDestroyed()).subscribe((update) => {
      if (update.kind === 'refresh' || update.events.some((event) => event.category === 'ALGORITHM' || event.type === 'PERFORMANCE_ALERT' || event.type === 'PERFORMANCE_ALERT_CLEARED')) {
        this.load();
      }
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    if (this.problem()) {
      this.loading.set(false);
      return;
    }
    const key = performanceKey(this.query());
    this.requests.next({ key });
    if (this.query().tab === 'versions') {
      this.loadVersions();
    }
  }

  setTab(tab: PerformanceTab): void {
    this.navigate({ tab: tab === 'overview' ? null : tab });
  }

  setRange(event: Event): void {
    const range = (event.target as HTMLSelectElement).value as ManagementRange;
    if (range !== 'custom') {
      this.navigate({ range: range === '7d' ? null : range, from: null, to: null });
      return;
    }
    const page = this.page();
    this.navigate({
      range: 'custom',
      from: page ? dateOf(page.from) || null : null,
      to: page ? dateOf(page.to, -1) || null : null,
    });
  }

  setDate(which: 'from' | 'to', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ range: 'custom', [which]: isDateValue(value) ? value : null });
  }

  setDataset(dataset: ManagementDataset): void {
    this.navigate({ dataset: dataset === 'ROLLING' ? null : dataset });
  }

  openPoint(code: ManagementMetricCode, unit: ManagementMetricUnit, label: string, point: ManagementPoint): void {
    const page = this.page();
    if (!page) {
      return;
    }
    this.pointCode = code;
    this.pointAt = point.at;
    this.pointLabel.set(label);
    this.pointPage = 0;
    this.pointStories = [];
    this.point.set(null);
    this.fetchPoint(unit, page.bucket, false);
  }

  moreStories(): void {
    const page = this.page();
    const metric = this.metricUnit();
    if (!page || !metric) {
      return;
    }
    this.pointPage += 1;
    this.fetchPoint(metric, page.bucket, true);
  }

  closePoint(): void {
    this.point.set(null);
    this.pointCode = null;
  }

  chooseVersion(which: 'first' | 'second', event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (which === 'first') {
      this.compareFirst.set(value);
    } else {
      this.compareSecond.set(value);
    }
    this.comparison.set(null);
  }

  compare(): void {
    const first = this.compareFirst();
    const second = this.compareSecond();
    if (!first || !second || first === second) {
      return;
    }
    this.api.managementCompareVersions(first, second).subscribe({
      next: (comparison) => this.comparison.set(comparison),
      error: () => this.versionsUnavailable.set(true),
    });
  }

  private metricUnit() {
    const code = this.pointCode;
    const page = this.page();
    if (!code || !page) {
      return null;
    }
    return [...page.incoming, ...page.grouping].find((metric) => metric.code === code)?.unit ?? null;
  }

  private fetchPoint(unit: ManagementMetricUnit, bucket: ManagementBucket, append: boolean): void {
    if (!this.pointCode) {
      return;
    }
    this.pointLoading.set(true);
    this.api.managementMetricPoint(this.pointCode, this.pointAt, bucket, this.pointPage).subscribe({
      next: (detail) => {
        this.pointStories = append ? [...this.pointStories, ...detail.stories] : detail.stories;
        this.point.set(pointView(detail, this.pointStories, unit, bucket));
        this.pointLoading.set(false);
      },
      error: () => {
        this.pointLoading.set(false);
        this.point.set({
          time: 'Unknown time',
          value: 'Not available',
          sample: null,
          stories: [],
          count: 'The stories behind this point are not available yet.',
          more: false,
        });
      },
    });
  }

  private loadVersions(): void {
    this.api.managementVersions().subscribe({
      next: (versions) => {
        this.versions.set(versions ?? []);
        this.versionsUnavailable.set(false);
      },
      error: () => {
        this.versions.set([]);
        this.versionsUnavailable.set(true);
      },
    });
  }

  private onParams(params: ParamMap): void {
    const query = readPerformanceQuery(params);
    const before = performanceKey(this.query());
    const tabChanged = query.tab !== this.query().tab;
    this.query.set(query);
    if (query.tab === 'versions' && (tabChanged || this.versions() == null)) {
      this.loadVersions();
    }
    if (this.problem()) {
      this.loading.set(false);
      return;
    }
    if (!this.started || performanceKey(query) !== before) {
      this.started = true;
      this.load();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    if (result.ok) {
      this.page.set(result.page);
      this.shownKey = result.key;
      this.error.set(null);
      this.live.markUpdated();
      return;
    }
    if (this.page() && this.shownKey === result.key) {
      this.live.markFailed();
      return;
    }
    this.error.set(result.error);
  }

  private navigate(params: Params): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
    });
  }
}
