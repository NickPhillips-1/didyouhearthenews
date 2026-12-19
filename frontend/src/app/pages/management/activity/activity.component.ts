import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementActivityDetail,
  ManagementActivityFeed,
  ManagementActivityItem,
  ManagementActivityRange,
  ManagementActivitySummary,
  ManagementActivityVolume,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  ACTIVITY_CATEGORY_LABELS,
  ACTIVITY_FOCUS_LABELS,
  ACTIVITY_RANGE_LABELS,
  ACTIVITY_TRACE_LABELS,
} from '../shared/copy';
import { formatCount, pluralize } from '../shared/plural';
import { EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, TechnicalDetailsComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  ACTIVITY_CATEGORIES,
  ActivityFocus,
  ActivityQuery,
  ActivityWho,
  CoverageSnapshot,
  activityApiQuery,
  activityHeadline,
  activityKey,
  activityTitle,
  clockTime,
  dayLabel,
  displayChange,
  isFailureChange,
  hasActivityFilters,
  niceChartMax,
  parseCoverage,
  prependActivity,
  readActivityQuery,
  startOfLocalDay,
  volumeAxisIndexes,
  volumeTickLabel,
} from './activity-view';

type Result = { ok: true; feed: ManagementActivityFeed; before: string | null; key: string } | { ok: false; error: unknown; before: string | null; key: string };

interface ActivityRow {
  item: ManagementActivityItem;
  headline: string;
  title: string;
  who: string;
  when: string;
  meta: string;
  previous: string | null;
  updated: string | null;
  failed: boolean;
  before: CoverageSnapshot | null;
  after: CoverageSnapshot | null;
}

interface DayGroup {
  label: string;
  rows: ActivityRow[];
}

const TABS: { id: ActivityFocus; label: string }[] = [
  { id: 'all', label: ACTIVITY_FOCUS_LABELS.ALL },
  { id: 'important', label: ACTIVITY_FOCUS_LABELS.IMPORTANT },
  { id: 'manual', label: ACTIVITY_FOCUS_LABELS.MANUAL },
  { id: 'errors', label: ACTIVITY_FOCUS_LABELS.ERRORS },
];

const RANGES = Object.keys(ACTIVITY_RANGE_LABELS) as ManagementActivityRange[];

interface ChartBar {
  at: string;
  automatic: number;
  manual: number;
  autoHeight: number;
  manualHeight: number;
  label: string;
  showLabel: boolean;
}

interface ChartView {
  max: number;
  ticks: { value: number; label: string }[];
  bars: ChartBar[];
  total: number;
}

/** Recent activity: today's counts, a volume chart, and a filterable audit timeline. */
@Component({
  selector: 'app-mgmt-activity',
  imports: [
    RouterLink, PageHeaderComponent, SkeletonComponent, EmptyStateComponent, ErrorStateComponent,
    ExactTimePipe, TechnicalDetailsComponent,
  ],
  templateUrl: './activity.component.html',
  styleUrl: './activity.component.css',
})
export class ActivityComponent implements OnDestroy {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly tabs = TABS;
  readonly categories = ACTIVITY_CATEGORIES;
  readonly categoryLabels = ACTIVITY_CATEGORY_LABELS;
  readonly ranges = RANGES;
  readonly rangeLabels = ACTIVITY_RANGE_LABELS;
  readonly traceLabels = ACTIVITY_TRACE_LABELS;
  readonly loadFailed = "Recent activity couldn't load.";

  readonly query = signal<ActivityQuery>({
    focus: 'all', category: 'all', who: 'all', q: '', story: '', from: '', to: '', severity: '', service: '', source: '', algorithm: '',
  });
  readonly searchText = signal('');
  readonly items = signal<ManagementActivityItem[] | null>(null);
  readonly cursor = signal<string | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly pendingNew = signal(false);
  readonly filtersOpen = signal(false);
  readonly summary = signal<ManagementActivitySummary | null>(null);
  readonly chart = signal<ManagementActivityVolume | null>(null);
  readonly chartPending = signal(true);
  readonly chartRange = signal<ManagementActivityRange>('7d');
  readonly selectedId = signal<string | null>(null);
  readonly detail = signal<ManagementActivityDetail | null>(null);
  readonly detailError = signal<unknown>(null);
  readonly hover = signal<{ label: string; automatic: number; manual: number } | null>(null);
  /** True once the drawer has slid in. False while it is off-screen or sliding out. */
  readonly drawerOpen = signal(false);
  readonly closing = signal(false);

  private started = false;
  private closeTimer = 0;
  private pageScrollLocked = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private readonly requests = new Subject<{ before: string | null; key: string }>();
  private readonly searches = new Subject<void>();
  private readonly details = new Subject<string>();

  readonly rows = computed<ActivityRow[]>(() =>
    (this.items() ?? []).map((item) => ({
      item,
      headline: activityHeadline(item),
      title: activityTitle(item),
      who: item.automatic ? 'Automatic' : item.actor?.trim() || 'Administrator',
      when: clockTime(item.at),
      meta: rowMeta(item),
      previous: displayChange(item.previousValue),
      updated: displayChange(item.updatedValue),
      failed: isFailureChange(item.updatedValue) || isFailureChange(item.previousValue) || isFailureChange(item.reason),
      before: parseCoverage(item.previousValue),
      after: parseCoverage(item.updatedValue),
    })),
  );

  readonly days = computed<DayGroup[]>(() => {
    const groups: DayGroup[] = [];
    for (const row of this.rows()) {
      const label = dayLabel(row.item.at, new Date(this.live.now()));
      const last = groups.at(-1);
      if (last?.label === label) {
        last.rows.push(row);
      } else {
        groups.push({ label, rows: [row] });
      }
    }
    return groups;
  });

  readonly fresh = computed(() => (this.items()?.length ?? 0) === 0 && this.items() != null && !hasActivityFilters(this.query()));
  readonly chips = computed(() => chipsFor(this.query()));
  readonly chartView = computed<ChartView | null>(() => {
    const volume = this.chart();
    if (!volume) {
      return null;
    }
    const peak = Math.max(0, ...volume.points.map((point) => Math.max(point.automatic, point.manual)));
    const max = niceChartMax(peak);
    const labeled = new Set(volumeAxisIndexes(volume.points.length));
    return {
      max,
      ticks: [1, 0.75, 0.5, 0.25, 0].map((share) => {
        const value = Math.round(max * share);
        return { value, label: formatCount(value) };
      }),
      bars: volume.points.map((point, index) => ({
        at: point.at,
        automatic: point.automatic,
        manual: point.manual,
        autoHeight: max === 0 ? 0 : (point.automatic / max) * 100,
        manualHeight: max === 0 ? 0 : (point.manual / max) * 100,
        label: volumeTickLabel(point.at, volume.bucket, volume.points.length),
        showLabel: labeled.has(index),
      })),
      total: volume.total,
    };
  });

  constructor() {
    this.requests.pipe(
      tap(() => this.loading.set(true)),
      switchMap(({ before, key }) => {
        const started = Date.now();
        const show = !before && this.items() == null;
        return this.api.managementRecentActivity(activityApiQuery(this.query(), before)).pipe(
          map((feed): Result => ({ ok: true, feed, before, key })),
          catchError((error: unknown) => of<Result>({ ok: false, error, before, key })),
          switchMap((result) => this.hold.hold(result, started, show)),
        );
      }),
      takeUntilDestroyed(),
    ).subscribe((result) => this.receive(result));
    this.searches.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => {
      if (!this.searchPending) {
        return;
      }
      this.searchPending = false;
      const q = this.searchText().trim();
      this.navigate({ q: q || null });
    });
    this.details.pipe(
      switchMap((id) => {
        const started = Date.now();
        const show = this.detail() == null;
        return this.api.managementActivityDetail(id).pipe(
          map((detail) => ({ ok: true as const, detail, error: null as unknown })),
          catchError((error: unknown) => of({ ok: false as const, detail: null, error })),
          switchMap((result) => this.hold.hold(result, started, show)),
        );
      }),
      takeUntilDestroyed(),
    ).subscribe((result) => {
      this.detail.set(result.ok ? result.detail : null);
      this.detailError.set(result.ok ? null : result.error);
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.pendingNew.set(true));
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
    this.loadSummary();
    this.loadChart();
  }

  load(): void {
    this.pendingNew.set(false);
    this.requests.next({ before: null, key: activityKey(this.query()) });
    this.loadSummary();
  }

  loadMore(): void {
    const cursor = this.cursor();
    if (cursor) {
      this.requests.next({ before: cursor, key: activityKey(this.query()) });
    }
  }

  setFocus(focus: ActivityFocus): void {
    this.navigate({ focus: focus === 'all' ? null : focus });
  }

  setMetric(metric: 'events' | 'stories' | 'articles' | 'manual' | 'errors'): void {
    const from = startOfLocalDay(new Date(this.live.now()));
    const next: Params = { from, to: null, focus: null, category: null, who: null };
    if (metric === 'stories') {
      next['focus'] = 'stories';
    } else if (metric === 'articles') {
      next['focus'] = 'articles';
    } else if (metric === 'manual') {
      next['category'] = 'CORRECTIONS';
      next['who'] = 'manual';
    } else if (metric === 'errors') {
      next['focus'] = 'errors';
    }
    this.navigate(next);
  }

  setChartRange(range: ManagementActivityRange): void {
    this.chartRange.set(range);
    this.chartPending.set(true);
    this.loadChart();
  }

  onSearch(event: Event): void {
    this.searchText.set((event.target as HTMLInputElement).value);
    this.searchPending = true;
    this.searches.next();
  }

  setFilter(params: Params): void {
    this.navigate(params);
  }

  removeChip(key: string): void {
    this.navigate({ [key]: null });
  }

  clearFilters(): void {
    this.searchPending = false;
    this.searchText.set('');
    this.navigate({
      focus: null, category: null, who: null, q: null, story: null, from: null, to: null,
      severity: null, service: null, source: null, algorithm: null,
    });
  }

  open(id: string): void {
    window.clearTimeout(this.closeTimer);
    this.closing.set(false);
    this.selectedId.set(id);
    this.detail.set(null);
    this.detailError.set(null);
    this.details.next(id);
    this.presentDrawer();
    this.navigate({ event: id });
  }

  closeDetail(): void {
    if (this.selectedId() === null || this.closing()) {
      return;
    }
    if (this.prefersReducedMotion()) {
      this.finishClose();
      return;
    }
    this.closing.set(true);
    this.drawerOpen.set(false);
    window.clearTimeout(this.closeTimer);
    this.closeTimer = window.setTimeout(() => this.finishClose(), 480);
  }

  ngOnDestroy(): void {
    window.clearTimeout(this.closeTimer);
    this.setPageScrollLocked(false);
  }

  showHover(bar: ChartBar): void {
    const when = new Date(bar.at);
    const label = Number.isNaN(when.getTime()) ? bar.at : when.toLocaleString();
    this.hover.set({ label, automatic: bar.automatic, manual: bar.manual });
  }

  exportChart(): void {
    const volume = this.chart();
    if (!volume) {
      return;
    }
    const lines = ['Time,Automatic,Manual', ...volume.points.map((point) => `${point.at},${point.automatic},${point.manual}`)];
    const blob = new Blob([lines.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'activity-over-time.csv';
    link.click();
    URL.revokeObjectURL(url);
  }

  titleOf(item: ManagementActivityItem): string {
    return activityHeadline(item);
  }

  retryDetail(): void {
    const id = this.selectedId();
    if (id) {
      this.open(id);
    }
  }

  relatedText(count: number | null): string | null {
    return count != null && count > 1 ? pluralize(count, 'related event') : null;
  }

  private loadSummary(): void {
    const started = Date.now();
    const show = this.summary() == null;
    this.api.managementActivitySummary(startOfLocalDay(new Date(this.live.now()))).pipe(
      catchError(() => of(null)),
      switchMap((summary) => this.hold.hold(summary, started, show)),
    ).subscribe((summary) => this.summary.set(summary));
  }

  private loadChart(): void {
    const range = this.chartRange();
    const started = Date.now();
    const show = this.chartPending();
    this.api.managementActivityVolume('AUTOMATIC', range).pipe(
      catchError(() => of(null)),
      switchMap((chart) => this.hold.hold(chart, started, show)),
    ).subscribe((chart) => {
      if (this.chartRange() !== range) {
        return;
      }
      this.chart.set(chart);
      this.chartPending.set(false);
    });
  }

  private onParams(params: ParamMap): void {
    const query = readActivityQuery(params);
    const changed = activityKey(query) !== activityKey(this.query());
    this.query.set(query);
    if (!this.searchPending) {
      this.searchText.set(query.q);
    }
    const event = params.get('event');
    if (event && event !== this.selectedId()) {
      window.clearTimeout(this.closeTimer);
      this.closing.set(false);
      this.selectedId.set(event);
      this.details.next(event);
      this.presentDrawer();
    } else if (event) {
      this.presentDrawer();
    } else if (!this.closing()) {
      this.selectedId.set(null);
      this.drawerOpen.set(false);
      this.setPageScrollLocked(false);
    }
    if (!this.started || changed) {
      this.started = true;
      this.items.set(null);
      this.cursor.set(null);
      this.pendingNew.set(false);
      this.load();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    if (!result.ok) {
      if (this.items()) {
        this.live.markFailed();
        return;
      }
      this.error.set(result.error);
      return;
    }
    const fresh = result.feed.items ?? [];
    if (result.before) {
      this.items.update((shown) => {
        const seen = new Set((shown ?? []).map((item) => item.id));
        return [...(shown ?? []), ...fresh.filter((item) => !seen.has(item.id))];
      });
    } else if (this.items() && this.shownKey === result.key) {
      this.items.set(prependActivity(this.items() ?? [], fresh));
    } else {
      this.items.set(fresh);
    }
    this.cursor.set(result.feed.nextCursor);
    this.shownKey = result.key;
    this.error.set(null);
    this.live.markUpdated();
  }

  private presentDrawer(): void {
    if (this.selectedId() === null || this.closing()) {
      return;
    }
    this.drawerOpen.set(true);
    this.setPageScrollLocked(true);
  }

  private finishClose(): void {
    window.clearTimeout(this.closeTimer);
    this.closing.set(false);
    this.drawerOpen.set(false);
    this.selectedId.set(null);
    this.detail.set(null);
    this.setPageScrollLocked(false);
    this.navigate({ event: null });
  }

  private prefersReducedMotion(): boolean {
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  /** The list stays where it was. Only the open event scrolls. */
  private setPageScrollLocked(locked: boolean): void {
    if (locked === this.pageScrollLocked) {
      return;
    }
    const root = document.documentElement;
    const body = document.body;
    this.pageScrollLocked = locked;
    if (!locked) {
      root.style.overflow = '';
      body.style.overflow = '';
      body.style.paddingRight = '';
      return;
    }
    const gap = window.innerWidth - root.clientWidth;
    root.style.overflow = 'hidden';
    body.style.overflow = 'hidden';
    if (gap > 0) {
      body.style.paddingRight = `${gap}px`;
    }
  }

  private navigate(params: Params): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}

function rowMeta(item: ManagementActivityItem): string {
  const parts = [item.automatic ? 'Automatic' : item.actor?.trim() || 'Administrator'];
  if (item.related != null && item.related > 1) {
    parts.push(pluralize(item.related, 'related event'));
  } else if (item.type === 'EVALUATION_RECORDED') {
    parts.push('Evaluation recorded');
  } else if (item.category === 'COLLECTION' || item.category === 'ERRORS') {
    parts.push('Collection service');
  } else if (item.category) {
    parts.push(ACTIVITY_CATEGORY_LABELS[item.category]);
  }
  return parts.join(' · ');
}

function chipsFor(query: ActivityQuery): { key: string; label: string }[] {
  const chips: { key: string; label: string }[] = [];
  if (query.category !== 'all') {
    chips.push({ key: 'category', label: ACTIVITY_CATEGORY_LABELS[query.category] });
  }
  if (query.who !== 'all') {
    chips.push({ key: 'who', label: query.who === 'automatic' ? 'Automatic' : 'Manual' });
  }
  if (query.severity) {
    chips.push({ key: 'severity', label: query.severity === 'ERROR' ? 'Errors' : 'Warnings' });
  }
  if (query.service) {
    chips.push({ key: 'service', label: ACTIVITY_CATEGORY_LABELS[query.service] });
  }
  if (query.source) {
    chips.push({ key: 'source', label: query.source });
  }
  if (query.algorithm) {
    chips.push({ key: 'algorithm', label: query.algorithm });
  }
  if (query.story) {
    chips.push({ key: 'story', label: `Story ${query.story}` });
  }
  if (query.from) {
    chips.push({ key: 'from', label: 'From a chosen time' });
  }
  return chips;
}
