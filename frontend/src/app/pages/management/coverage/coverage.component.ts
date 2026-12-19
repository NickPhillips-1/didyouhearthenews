import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementCoverageFilter,
  ManagementCoverageHistory,
  ManagementCoveragePage,
  ManagementCoverageRange,
  ManagementCoverageRow,
  ManagementCoverageView,
  ManagementStoryArticle,
  ManagementStoryDetail,
  ManagementStoryDevelopment,
} from '../../../models';
import { ManagementCoverageHistoryQuery, ManagementCoverageQuery, StoryApiService } from '../../../story-api.service';
import { frontPageStoryIds } from '../../home/front-page';
import {
  COVERAGE_FILTER_LABELS,
  COVERAGE_RANGE_LABELS,
  COVERAGE_SORT_LABELS,
  COVERAGE_VIEW_LABELS,
  leanLabel,
} from '../shared/copy';
import { formatShare, relativeTime } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';
import { EmptyStateComponent, ErrorStateComponent, ExactTimePipe, AgoPipe, PageHeaderComponent, PluralPipe, SkeletonComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import { CoverageChartComponent } from './coverage-chart.component';
import {
  COVERAGE_FILTERS,
  COVERAGE_RANGES,
  COVERAGE_SORTS,
  CoverageQuery,
  DEFAULT_COVERAGE_QUERY,
  coverageApiQuery,
  coverageRequestKey,
  hasCoverageFilters,
  mergeInPlace,
  readCoverageQuery,
} from './coverage-query';
import {
  METHODOLOGY,
  countUnit,
  denominatorText,
  hasShare,
  measurementShares,
  shareId,
  shareLabel,
  storyPrecise,
} from './coverage-view';

type Result = { ok: true; key: string; page: ManagementCoveragePage } | { ok: false; key: string; error: unknown };

interface RowView {
  row: ManagementCoverageRow;
  headline: string;
  shares: { id: string; label: string; share: number | null; count: number }[];
  enough: boolean;
  ratedText: string;
  categoriesText: string;
}

/**
 * Political coverage for an administrator: the current mix, coverage over time, sources, and stories.
 */
@Component({
  selector: 'app-mgmt-coverage',
  imports: [
    RouterLink,
    PageHeaderComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    AgoPipe,
    ExactTimePipe,
    PluralPipe,
    CoverageChartComponent,
  ],
  templateUrl: './coverage.component.html',
  styleUrl: './coverage.component.css',
})
export class CoverageComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly sorts = COVERAGE_SORTS;
  readonly sortLabels = COVERAGE_SORT_LABELS;
  readonly filters = COVERAGE_FILTERS;
  readonly ranges = COVERAGE_RANGES;
  readonly rangeLabels = COVERAGE_RANGE_LABELS;
  readonly methodology = METHODOLOGY;
  readonly loadFailed = "Political coverage couldn't load.";

  readonly query = signal<CoverageQuery>(DEFAULT_COVERAGE_QUERY);
  readonly searchText = signal('');
  readonly page = signal<ManagementCoveragePage | null>(null);
  readonly rows = signal<ManagementCoverageRow[] | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly replacing = signal(false);
  readonly history = signal<ManagementCoverageHistory | null>(null);
  readonly historyPending = signal(false);
  readonly historyError = signal<unknown>(null);
  readonly detail = signal<ManagementStoryDetail | null>(null);
  readonly detailDevelopment = signal<ManagementStoryDevelopment | null>(null);
  readonly detailError = signal<unknown>(null);
  readonly panelWeight = signal<ManagementCoverageView>('by_article');

  private started = false;
  private shownKey: string | null = null;
  private historyRange: string | null = null;
  private searchPending = false;
  private frontIds: number[] | null = null;
  private readonly requests = new Subject<{ key: string; request: ManagementCoverageQuery }>();
  private readonly histories = new Subject<{ key: string; request: ManagementCoverageHistoryQuery }>();
  private readonly searches = new Subject<string>();
  private readonly details = new Subject<string>();

  readonly viewOptions = computed(() =>
    (Object.keys(COVERAGE_VIEW_LABELS) as ManagementCoverageView[]).map((view) => ({
      view,
      label: COVERAGE_VIEW_LABELS[view],
      pressed: view === this.query().view,
    })),
  );

  readonly denominator = computed(() => denominatorText(this.query().view, 'rated'));

  readonly updated = computed(() => {
    const last = this.live.lastUpdated();
    if (last == null) {
      return null;
    }
    const when = relativeTime(new Date(last).toISOString(), this.live.now());
    return when === 'Just now' ? 'Updated just now' : `Updated ${when}`;
  });

  readonly hero = computed(() => {
    const page = this.page();
    if (!page) {
      return null;
    }
    const precise = this.query().view === 'by_story' ? page.byStory : storyPrecise(page.site, this.query().view);
    const shares = measurementShares(precise, 'rated', 'three');
    return {
      enough: hasShare(shares),
      unit: countUnit(this.query().view),
      segments: shares.map((share) => ({
        id: shareId(share.lean),
        label: shareLabel(share.lean),
        count: share.count,
        share: share.share,
        width: share.share != null && share.share > 0 ? share.share : 0,
        text: formatShare(share.share),
      })),
      omitted: this.query().view === 'by_story' && page.omittedStories > 0 ? pluralize(page.omittedStories, 'story') : null,
    };
  });

  readonly stats = computed(() => {
    const census = this.page()?.census;
    if (!census) {
      return [];
    }
    return [
      { label: 'Published articles', value: formatCount(census.articles) },
      { label: 'Published stories', value: formatCount(census.stories) },
      { label: 'News sources', value: formatCount(census.sources) },
      { label: 'Rated articles', value: formatCount(census.ratedArticles) },
      { label: 'Unrated articles', value: formatCount(census.unratedArticles) },
      { label: 'Rating completeness', value: formatShare(census.completeness) ?? 'Not enough data' },
    ];
  });

  readonly sourceRows = computed(() => {
    const rows = [...(this.page()?.sources ?? [])];
    rows.sort((left, right) => left.name.localeCompare(right.name));
    return rows;
  });

  readonly rowViews = computed<RowView[]>(() => {
    const query = this.query();
    const view = query.view === 'by_story' ? 'by_article' : query.view;
    return (this.rows() ?? []).map((row) => {
      const shares = measurementShares(storyPrecise(row.coverage, view), 'rated', 'three');
      return {
        row,
        headline: row.headline?.trim() || 'Untitled story',
        shares: shares.map((share) => ({
          id: shareId(share.lean),
          label: shareLabel(share.lean),
          share: share.share,
          count: share.count,
        })),
        enough: hasShare(shares),
        ratedText: formatShare(row.completeness) ?? 'Not enough data',
        categoriesText: row.categories === 0 ? 'None' : formatCount(row.categories),
      };
    });
  });

  readonly fresh = computed(() => {
    const page = this.page();
    return !!page && page.total === 0 && (this.rows()?.length ?? 0) === 0 && !hasCoverageFilters(this.query());
  });

  readonly empty = computed<'filtered' | 'page' | null>(() => {
    const page = this.page();
    const rows = this.rows();
    if (!page || !rows || rows.length > 0) {
      return null;
    }
    return page.total > 0 ? 'page' : 'filtered';
  });

  readonly paging = computed(() => {
    const page = this.page();
    const rows = this.rows();
    if (!page || !rows || rows.length === 0 || page.total === 0) {
      return null;
    }
    const start = page.page * page.size + 1;
    const end = page.page * page.size + rows.length;
    const range = start === end ? formatCount(start) : `${formatCount(start)}–${formatCount(end)}`;
    return {
      summary: `Showing ${range} of ${formatCount(page.total)}`,
      page: page.page,
      hasPrevious: page.page > 0,
      hasNext: end < page.total,
    };
  });

  readonly historyHasLine = computed(() => (this.history()?.points ?? []).some((point) => point.sample > 0));

  readonly historyFromPublication = computed(() =>
    (this.history()?.points ?? []).some((point) => point.sample > 0 && point.backfilled),
  );

  readonly panel = computed(() => {
    const detail = this.detail();
    const row = (this.rows() ?? []).find((item) => item.ref === this.query().open);
    if (!detail || !row) {
      return null;
    }
    const weight = this.panelWeight() === 'by_source' ? 'by_source' : 'by_article';
    const shares = measurementShares(storyPrecise(row.coverage, weight), 'rated', 'three');
    const articles = (detail.articles ?? []).filter((article) => article.onWebsite);
    return {
      ref: row.ref,
      headline: row.headline?.trim() || 'Untitled story',
      enough: hasShare(shares),
      unit: countUnit(weight),
      weight,
      shares: shares.map((share) => ({
        id: shareId(share.lean),
        label: shareLabel(share.lean),
        count: share.count,
        text: formatShare(share.share) ?? 'Not enough data',
        width: share.share != null && share.share > 0 ? share.share : 0,
      })),
      articles: articles.map((article) => articleLine(article)),
      unrated: articles.filter((article) => !article.lean).map((article) => article.sourceName),
    };
  });

  readonly panelHistory = computed(() => {
    const development = this.detailDevelopment();
    if (!development?.available) {
      return [];
    }
    return development.left.map((point, index) => ({
      at: point.at,
      left: null,
      leanLeft: null,
      center: percent(development.center[index]?.value),
      leanRight: null,
      right: null,
      leftGroup: percent(point.value),
      rightGroup: percent(development.right[index]?.value),
      unrated: null,
      value: null,
      sample: point.value == null ? 0 : 1,
      backfilled: point.backfilled,
    }));
  });

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key, request }) => {
          const started = Date.now();
          const show = this.page() == null || this.replacing();
          return this.api.managementCoverage(request).pipe(
            map((page): Result => ({ ok: true, key, page })),
            catchError((error: unknown) => of<Result>({ ok: false, key, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.histories
      .pipe(
        switchMap(({ key, request }) => {
          const started = Date.now();
          const show = this.history() == null || this.historyPending();
          return this.api.managementCoverageHistory(request).pipe(
            map((history) => ({ ok: true as const, key, history })),
            catchError((error: unknown) => of({ ok: false as const, key, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result.key !== this.query().range) {
          return;
        }
        if (result.ok) {
          this.history.set(result.history);
          this.historyError.set(null);
          this.historyRange = result.key;
          this.historyPending.set(false);
        } else if (this.historyRange !== result.key) {
          this.historyError.set(result.error);
          this.historyPending.set(false);
        }
      });
    this.details
      .pipe(
        switchMap((ref) => {
          const started = Date.now();
          const show = this.detail() == null;
          return this.api.managementStory(ref).pipe(
            map((detail) => ({ ok: true as const, ref, detail })),
            catchError((error: unknown) => of({ ok: false as const, ref, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result.ref !== this.query().open) {
          return;
        }
        if (result.ok) {
          this.detail.set(result.detail);
          this.detailError.set(null);
        } else {
          this.detailError.set(result.error);
        }
      });
    this.searches.pipe(debounceTime(300), takeUntilDestroyed()).subscribe((text) => {
      if (!this.searchPending) {
        return;
      }
      this.searchPending = false;
      this.navigate({ q: text.trim() || null, page: null });
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => {
      this.load();
      this.loadHistory();
      const open = this.query().open;
      if (open) {
        this.details.next(open);
        this.loadDevelopment(open);
      }
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    const query = this.query();
    if (query.filter === 'front_page' && this.frontIds == null) {
      this.loading.set(true);
      this.api.list().subscribe({
        next: (stories) => {
          this.frontIds = frontPageStoryIds(stories);
          this.load();
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.error.set(error);
        },
      });
      return;
    }
    this.requests.next({ key: coverageRequestKey(query, this.frontIds ?? []), request: coverageApiQuery(query, this.frontIds ?? []) });
  }

  loadHistory(): void {
    const range = this.query().range;
    this.histories.next({
      key: range,
      request: { metric: 'distribution', range, basis: 'recorded', view: 'by_article', base: 'rated' },
    });
  }

  setRange(range: ManagementCoverageRange): void {
    this.navigate({ range: range === '1w' ? null : range });
  }

  setView(view: ManagementCoverageView): void {
    this.navigate({ view: view === 'by_article' ? null : view, page: null });
  }

  setFilter(filter: string): void {
    const chosen = (COVERAGE_FILTERS as string[]).includes(filter) ? (filter as ManagementCoverageFilter) : 'all';
    this.navigate({ filter: chosen === 'all' ? null : chosen, page: null });
  }

  setSort(sort: string): void {
    this.navigate({ sort: sort === 'updated' ? null : sort, page: null });
  }

  onSort(event: Event): void {
    this.setSort((event.target as HTMLSelectElement).value);
  }

  setStorySource(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.navigate({ source: value || null, page: null });
  }

  onSearch(event: Event): void {
    const text = (event.target as HTMLInputElement).value;
    this.searchText.set(text);
    this.searchPending = true;
    this.searches.next(text);
  }

  onFrom(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ from: value || null, page: null });
  }

  onTo(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ to: value || null, page: null });
  }

  clearFilters(): void {
    this.searchPending = false;
    this.searchText.set('');
    this.navigate({ filter: null, q: null, source: null, from: null, to: null, page: null });
  }

  goToPage(page: number): void {
    this.navigate({ page: page > 0 ? page : null }, { keepScroll: false });
  }

  openStory(ref: string): void {
    this.panelWeight.set(this.query().view === 'by_source' ? 'by_source' : 'by_article');
    this.navigate({ open: ref });
  }

  closeStory(): void {
    this.navigate({ open: null });
  }

  setPanelWeight(view: ManagementCoverageView): void {
    this.panelWeight.set(view === 'by_source' ? 'by_source' : 'by_article');
  }

  filterLabel(filter: ManagementCoverageFilter): string {
    return COVERAGE_FILTER_LABELS[filter];
  }

  ariaSort(sort: string): 'ascending' | 'descending' | 'none' {
    return this.query().sort === sort ? 'descending' : 'none';
  }

  private loadDevelopment(ref: string): void {
    this.api.managementStoryDevelopment(ref, 'coverage', 'all').subscribe({
      next: (development) => {
        if (this.query().open === ref) {
          this.detailDevelopment.set(development);
        }
      },
      error: () => {
        if (this.query().open === ref) {
          this.detailDevelopment.set(null);
        }
      },
    });
  }

  private onParams(params: ParamMap): void {
    const query = readCoverageQuery(params);
    const before = coverageRequestKey(this.query(), this.frontIds ?? []);
    const beforeRange = this.query().range;
    const beforeOpen = this.query().open;
    this.query.set(query);
    if (!this.searchPending && query.q !== this.searchText().trim()) {
      this.searchText.set(query.q);
    }
    if (!this.started || coverageRequestKey(query, this.frontIds ?? []) !== before) {
      if (this.started) {
        this.replacing.set(true);
      }
      this.started = true;
      this.load();
    }
    if (!this.historyRange || query.range !== beforeRange) {
      if (this.historyRange) {
        this.historyPending.set(true);
      }
      this.loadHistory();
    }
    if (query.open !== beforeOpen) {
      this.detail.set(null);
      this.detailDevelopment.set(null);
      this.detailError.set(null);
      if (query.open) {
        this.details.next(query.open);
        this.loadDevelopment(query.open);
      }
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    this.replacing.set(false);
    if (result.ok) {
      const shown = this.rows();
      this.rows.set(shown && this.shownKey === result.key ? mergeInPlace(shown, result.page.items, (row) => row.ref) : result.page.items);
      this.page.set(result.page);
      this.shownKey = result.key;
      this.error.set(null);
      this.live.markUpdated();
      return;
    }
    if (this.rows() && this.shownKey === result.key) {
      this.live.markFailed();
      return;
    }
    this.error.set(result.error);
  }

  private navigate(params: Params, options: { keepScroll?: boolean } = {}): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: false,
      ...(options.keepScroll === false ? {} : { scroll: 'manual' as const }),
    });
  }
}

function percent(value: number | null | undefined): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value * 100 : null;
}

function articleLine(article: ManagementStoryArticle): { headline: string; source: string; lean: string; href: string | null } {
  return {
    headline: article.headline?.trim() || 'Untitled article',
    source: article.sourceName,
    lean: article.lean ? leanLabel(article.lean) : 'Unrated',
    href: article.url,
  };
}
