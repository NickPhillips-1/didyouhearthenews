import { Component, DestroyRef, HostListener, OnDestroy, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, forkJoin, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementAvailabilityReport,
  ManagementHealth,
  ManagementHealthMetric,
  ManagementHealthRange,
  ManagementHealthSeries,
  ManagementServiceDetail,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { HEALTH_METRIC_LABELS, HEALTH_RANGE_LABELS } from '../shared/copy';
import { formatDuration, formatRatio } from '../shared/format';
import { formatCount } from '../shared/plural';
import { TrendChartComponent } from '../shared/trend-chart.component';
import { AgoPipe, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent, TechnicalDetailsComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  ServiceRow,
  SortKey,
  availabilityOrder,
  banner,
  intervalTitle,
  serviceLabel,
  serviceRows,
  sortRows,
  stages,
} from './health-view';

type Result = { ok: true; health: ManagementHealth } | { ok: false; error: unknown };

const METRICS = Object.keys(HEALTH_METRIC_LABELS) as ManagementHealthMetric[];
const RANGES = (Object.keys(HEALTH_RANGE_LABELS) as ManagementHealthRange[]).filter((range) => range !== 'all');
const SERVICES = ['COLLECTION', 'PROCESSING', 'EMBEDDING', 'GROUPING', 'COVERAGE', 'PUBLISHING', 'LIVE_UPDATES', 'DATABASE'];

/** System health: is the news engine running, and where is it stuck. */
@Component({
  selector: 'app-mgmt-health',
  imports: [
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    ErrorStateComponent,
    TechnicalDetailsComponent,
    TrendChartComponent,
    AgoPipe,
    ExactTimePipe,
  ],
  templateUrl: './health.component.html',
  styleUrl: './health.component.css',
})
export class HealthComponent implements OnDestroy {
  private readonly api = inject(StoryApiService);
  private readonly destroyRef = inject(DestroyRef);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly health = signal<ManagementHealth | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(true);
  readonly seriesError = signal<unknown>(null);
  readonly detail = signal<ManagementServiceDetail | null>(null);
  readonly selected = signal<string | null>(null);
  readonly drawerOpen = signal(false);
  readonly closing = signal(false);
  private closeTimer = 0;
  readonly tab = signal<'overview' | 'jobs' | 'errors' | 'performance' | 'dependencies'>('overview');
  readonly sortKey = signal<SortKey>('status');
  readonly sortDir = signal<'asc' | 'desc'>('asc');
  readonly metric = signal<ManagementHealthMetric>('latency');
  readonly range = signal<ManagementHealthRange>('24h');
  readonly chartService = signal('COLLECTION');
  readonly confirming = signal<string | null>(null);
  readonly actionError = signal<string | null>(null);
  readonly actionMessage = signal<string | null>(null);
  readonly copied = signal<string | null>(null);
  readonly series = signal<ManagementHealthSeries | null>(null);
  readonly seriesPending = signal(false);
  readonly availability = signal<ManagementAvailabilityReport | null>(null);
  readonly availabilityError = signal(false);
  readonly loadFailed = "System health couldn't load.";
  readonly metrics = METRICS;
  readonly ranges = RANGES;
  readonly services = SERVICES;
  readonly metricLabel = HEALTH_METRIC_LABELS;
  readonly rangeLabel = HEALTH_RANGE_LABELS;
  readonly serviceLabel = serviceLabel;
  readonly intervalTitle = intervalTitle;

  private readonly requests = new Subject<void>();
  private readonly historyRequests = new Subject<void>();
  private historyAt = 0;

  readonly rows = computed(() => serviceRows(this.health()?.processes ?? []));
  readonly shown = computed(() => sortRows(this.rows(), this.sortKey(), this.sortDir()));
  readonly pipeline = computed(() => stages(this.health()?.processes ?? [], this.live.now()));
  readonly availabilityRows = computed(() => availabilityOrder(this.availability()?.services ?? []));
  readonly banner = computed(() => banner(this.health()?.summary ?? null));
  readonly selectedRow = computed(() => this.rows().find((row) => row.code === this.selected()) ?? null);

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(() => {
          const started = Date.now();
          const show = this.health() == null;
          return this.api.managementHealth().pipe(
            map((health): Result => ({ ok: true, health })),
            catchError((error: unknown) => of<Result>({ ok: false, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result.ok) {
          this.health.set(result.health);
          this.error.set(null);
          this.live.markUpdated();
          return;
        }
        if (this.health()) {
          this.live.markFailed();
          return;
        }
        this.error.set(result.error);
      });
    this.historyRequests
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.series() == null || this.seriesPending();
          return forkJoin({
            series: this.api.managementHealthSeries(this.chartService(), this.metric(), this.range()).pipe(
              map((series) => ({ ok: true as const, series })),
              catchError((error: unknown) => of({ ok: false as const, error })),
            ),
            availability: this.api.managementHealthAvailability().pipe(
              map((report) => ({ ok: true as const, report })),
              catchError(() => of({ ok: false as const, report: null })),
            ),
          }).pipe(switchMap((result) => this.hold.hold(result, started, show)));
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result.series.ok) {
          this.series.set(result.series.series);
          this.seriesError.set(null);
        } else {
          this.seriesError.set(result.series.error);
        }
        this.seriesPending.set(false);
        if (result.availability.ok && result.availability.report) {
          this.availability.set(result.availability.report);
          this.availabilityError.set(false);
        } else {
          this.availabilityError.set(true);
        }
      });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => {
      this.load();
      this.loadHistory(false);
    });
    this.load();
    this.loadHistory(true);
  }

  load(): void {
    this.requests.next();
  }

  loadHistory(force = false): void {
    const now = Date.now();
    if (!force && now - this.historyAt < 60_000) {
      return;
    }
    this.historyAt = now;
    this.historyRequests.next();
  }

  setMetric(metric: ManagementHealthMetric): void {
    this.metric.set(metric);
    this.seriesPending.set(true);
    this.loadHistory(true);
  }

  setRange(range: ManagementHealthRange): void {
    this.range.set(range);
    this.seriesPending.set(true);
    this.loadHistory(true);
  }

  setChartService(service: string): void {
    this.chartService.set(service);
    this.seriesPending.set(true);
    this.loadHistory(true);
  }

  select(code: string): void {
    if (this.selected() === code && !this.closing()) {
      this.close();
      return;
    }
    window.clearTimeout(this.closeTimer);
    this.closing.set(false);
    this.selected.set(code);
    this.drawerOpen.set(true);
    this.tab.set('overview');
    this.confirming.set(null);
    this.actionError.set(null);
    this.detail.set(null);
    const started = Date.now();
    this.api.managementHealthService(code).pipe(
      switchMap((detail) => this.hold.hold(detail, started, true)),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe({
      next: (detail) => {
        if (this.selected() === code) {
          this.detail.set(detail);
        }
      },
      error: () => {
        if (this.selected() === code) {
          this.actionError.set("Technical details couldn't load.");
        }
      },
    });
  }

  @HostListener('document:keydown.escape')
  close(): void {
    this.confirming.set(null);
    if (!this.selected() || this.closing()) {
      return;
    }
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      this.finishClose();
      return;
    }
    this.drawerOpen.set(false);
    this.closing.set(true);
    window.clearTimeout(this.closeTimer);
    this.closeTimer = window.setTimeout(() => this.finishClose(), 460);
  }

  ngOnDestroy(): void {
    window.clearTimeout(this.closeTimer);
  }

  private finishClose(): void {
    window.clearTimeout(this.closeTimer);
    this.selected.set(null);
    this.detail.set(null);
    this.drawerOpen.set(false);
    this.closing.set(false);
  }

  showOnChart(row: ServiceRow): void {
    this.chartService.set(row.code);
    this.tab.set('performance');
    this.seriesPending.set(true);
    this.loadHistory(true);
  }

  chartTitle(): string {
    return this.metric() === 'latency' ? 'Processing time' : this.metricLabel[this.metric()];
  }

  chartKicker(): string {
    if (this.metric() === 'latency') {
      return '95th percentile processing duration';
    }
    return `${this.metricLabel[this.metric()]} · ${this.serviceLabel(this.chartService())}`;
  }

  exportChart(): void {
    const series = this.series();
    if (!series) {
      return;
    }
    const lines = ['Time,Value', ...series.points.map((point) => `${point.at},${point.value ?? ''}`)];
    const blob = new Blob([lines.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'system-health-history.csv';
    link.click();
    URL.revokeObjectURL(url);
  }

  hero(): string {
    const series = this.series();
    if (!series) {
      return 'Loading';
    }
    if (this.metric() === 'latency') {
      return series.p95 == null ? 'No percentile yet' : formatDuration(series.p95) ?? 'Not recorded';
    }
    if (series.current == null) {
      return 'No data yet';
    }
    if (series.unit === 'RATIO') {
      return formatRatio(series.current) ?? 'No data yet';
    }
    if (series.unit === 'MILLISECONDS') {
      return formatDuration(series.current) ?? 'No data yet';
    }
    return formatCount(series.current);
  }

  ms(value: number | null): string {
    return value == null ? 'Not recorded' : formatDuration(value) ?? 'Not recorded';
  }

  jobLabel(status: string): string {
    return status === 'SUCCEEDED' ? 'Completed' : status === 'FAILED' ? 'Failed' : 'Running';
  }

  jobTone(status: string): 'ok' | 'bad' | 'busy' {
    return status === 'SUCCEEDED' ? 'ok' : status === 'FAILED' ? 'bad' : 'busy';
  }

  labels(codes: readonly string[]): string {
    return codes.length === 0 ? 'None recorded' : codes.map((code) => serviceLabel(code)).join(', ');
  }

  runCheck(): void {
    if (this.confirming() !== 'check') {
      this.confirming.set('check');
      return;
    }
    this.confirming.set(null);
    this.api.managementHealthCheck({ confirm: 'CHECK' }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (health) => {
        this.health.set(health);
        this.actionMessage.set('Health check finished.');
        this.actionError.set(null);
      },
      error: () => this.actionError.set("The health check couldn't finish."),
    });
  }

  retry(row: ServiceRow): void {
    if (this.live.readOnly() !== false) {
      this.actionError.set('Production changes are off.');
      return;
    }
    if (row.code !== 'COLLECTION' && row.code !== 'GROUPING') {
      this.actionError.set('This step cannot be retried from here.');
      return;
    }
    if (this.confirming() !== 'retry') {
      this.confirming.set('retry');
      return;
    }
    const job = this.detail()?.jobs.find((item) => item.status === 'FAILED');
    this.confirming.set(null);
    this.api.managementHealthRetry(row.code, { confirm: 'RETRY', jobId: job?.id ?? null }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (result) => {
        this.actionMessage.set(result.message);
        this.actionError.set(null);
        this.load();
      },
      error: () => this.actionError.set('The retry did not run.'),
    });
  }

  copy(id: string): void {
    const clipboard = navigator.clipboard;
    if (!clipboard) {
      this.copied.set(null);
      return;
    }
    void clipboard.writeText(id).then(
      () => this.copied.set(id),
      () => this.copied.set(null),
    );
  }

}
