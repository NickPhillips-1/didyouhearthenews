import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import { ManagementPerformance, ManagementVersion } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { MORE_REVIEWS_NEEDED, NOT_ENOUGH_REVIEWED, REVIEW_ARTICLES } from '../shared/copy';
import { TrendChartComponent } from '../shared/trend-chart.component';
import {
  EmptyStateComponent,
  ErrorStateComponent,
  PageHeaderComponent,
  SkeletonComponent,
  StatusPillComponent,
} from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  DonutSlice,
  barChart,
  clusterStanding,
  driftRows,
  heroView,
  kpiTiles,
  pageStanding,
  reviewDonut,
  versionScores,
} from './performance-dashboard';
import {
  CHART_RANGE_LABELS,
  CHART_RANGES,
  PerformanceQuery,
  ChartMetric,
  performanceApiQuery,
  performanceKey,
  rangeProblem,
  readPerformanceQuery,
  reviewsDone,
} from './performance-view';

type Result = { ok: true; key: string; page: ManagementPerformance } | { ok: false; key: string; error: unknown };

/** Algorithm performance: verified grouping, drift, reviews, behavior, and versions. */
@Component({
  selector: 'app-mgmt-performance',
  imports: [
    RouterLink,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    TrendChartComponent,
  ],
  templateUrl: './performance.component.html',
  styleUrl: './performance.component.css',
})
export class PerformanceComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly ranges = CHART_RANGES;
  readonly rangeLabels = CHART_RANGE_LABELS;
  readonly moreReviews = MORE_REVIEWS_NEEDED;
  readonly notEnough = NOT_ENOUGH_REVIEWED;
  readonly reviewArticles = REVIEW_ARTICLES;
  readonly loadFailed = "Algorithm performance couldn't load.";

  readonly query = signal<PerformanceQuery>({
    tab: 'overview', range: '7d', from: '', to: '', dataset: 'ROLLING', metric: 'precision', baseline: 'ROLLING',
  });
  readonly page = signal<ManagementPerformance | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly replacing = signal(false);
  readonly versions = signal<ManagementVersion[] | null>(null);
  readonly versionsUnavailable = signal(false);

  private started = false;
  private shownKey: string | null = null;
  private readonly requests = new Subject<{ key: string }>();

  readonly problem = computed(() => rangeProblem(this.query()));
  readonly standing = computed(() => {
    const page = this.page();
    return page ? pageStanding(page) : null;
  });
  readonly hero = computed(() => {
    const page = this.page();
    return page ? heroView(page, this.query().metric) : null;
  });
  readonly drift = computed(() => {
    const page = this.page();
    return page ? driftRows(page) : [];
  });
  readonly histogram = computed(() => barChart(this.page()?.sizeBins));
  readonly kpis = computed(() => {
    const page = this.page();
    return page ? kpiTiles(page) : [];
  });
  readonly clusterStatus = computed(() => {
    const page = this.page();
    return page ? clusterStanding(page, this.query().metric) : null;
  });
  readonly donut = computed(() => {
    const page = this.page();
    return page ? reviewDonut(page.accuracy) : null;
  });
  readonly visibleDonut = computed(() => {
    const donut = this.donut();
    const selected = this.selectedSlice();
    if (!donut || !selected) {
      return donut;
    }
    const slice = donut.slices.find((entry) => entry.label === selected);
    return slice ? { ...donut, total: slice.count, slices: [{ ...slice, share: 1, offset: 0 }] } : donut;
  });
  readonly reviews = computed(() => {
    const page = this.page();
    return page ? reviewsDone(page.accuracy) : '';
  });
  readonly versionRows = computed(() => versionScores(this.versions() ?? []));
  readonly selectedSlice = signal<string | null>(null);

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key }) => {
          const started = Date.now();
          const show = this.page() == null || this.replacing();
          return this.api.managementPerformance(performanceApiQuery(this.query())).pipe(
            map((page): Result => ({ ok: true, key, page })),
            catchError((error: unknown) => of<Result>({ ok: false, key, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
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
    this.requests.next({ key: performanceKey(this.query()) });
    this.loadVersions();
  }

  reviewNow(): void {
    void this.router.navigate(['/management/needs-review'], { queryParams: { category: 'daily' } });
  }

  setSpan(range: (typeof CHART_RANGES)[number]): void {
    this.navigate({ range: range === '7d' ? null : range, from: null, to: null });
  }

  setMetric(metric: ChartMetric): void {
    this.navigate({ metric: metric === 'precision' ? null : metric });
  }

  openSlice(slice: DonutSlice): void {
    this.selectedSlice.set(this.selectedSlice() === slice.label ? null : slice.label);
  }

  donutPath(slice: DonutSlice): string {
    const start = slice.offset * Math.PI * 2 - Math.PI / 2;
    const end = (slice.offset + slice.share) * Math.PI * 2 - Math.PI / 2;
    if (slice.share >= 0.999) {
      return 'M80 12 A68 68 0 1 1 79.9 12 L79.9 38 A42 42 0 1 0 80 38 Z';
    }
    const large = slice.share > 0.5 ? 1 : 0;
    const outerStart = point(68, start);
    const outerEnd = point(68, end);
    const innerEnd = point(42, end);
    const innerStart = point(42, start);
    return `M${outerStart} A68 68 0 ${large} 1 ${outerEnd} L${innerEnd} A42 42 0 ${large} 0 ${innerStart} Z`;
  }

  private loadVersions(): void {
    const started = Date.now();
    const show = this.versions() == null;
    this.api.managementVersions().pipe(
      switchMap((versions) => this.hold.hold(versions, started, show)),
    ).subscribe({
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
    this.query.set(query);
    if (this.problem()) {
      this.loading.set(false);
      return;
    }
    if (!this.started || performanceKey(query) !== before) {
      if (this.started) {
        this.replacing.set(true);
      }
      this.started = true;
      this.load();
    } else if (this.versions() == null) {
      this.loadVersions();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    this.replacing.set(false);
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

function point(radius: number, angle: number): string {
  return `${(80 + radius * Math.cos(angle)).toFixed(2)} ${(80 + radius * Math.sin(angle)).toFixed(2)}`;
}
