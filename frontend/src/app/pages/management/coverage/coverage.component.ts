import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import { ManagementCoverageFilter, ManagementCoveragePage, ManagementCoverageRow, ManagementCoverageView } from '../../../models';
import { ManagementCoverageQuery, StoryApiService } from '../../../story-api.service';
import {
  COVERAGE_FILTER_LABELS,
  COVERAGE_SORT_LABELS,
  COVERAGE_UPDATES,
  COVERAGE_VIEW_EXPLANATIONS,
  COVERAGE_VIEW_LABELS,
} from '../shared/copy';
import { CoverageBarComponent } from '../shared/coverage-bar.component';
import { formatCount } from '../shared/plural';
import {
  AgoPipe,
  EmptyStateComponent,
  ErrorStateComponent,
  ExactTimePipe,
  PageHeaderComponent,
  SkeletonComponent,
  TechnicalDetailsComponent,
} from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  COVERAGE_FILTERS,
  COVERAGE_SORTS,
  CoverageQuery,
  DEFAULT_COVERAGE_QUERY,
  coverageApiQuery,
  coverageRequestKey,
  hasCoverageFilters,
  mergeInPlace,
  readCoverageQuery,
} from './coverage-query';
import { FIVE_WAY_FOLD, LEAN_BELONGS_TO_SOURCE, THREE_WAY_FOLD, coverageFacts, explainCoverage, unratedNames } from './coverage-view';

type Result = { ok: true; key: string; page: ManagementCoveragePage } | { ok: false; key: string; error: unknown };

interface RowView {
  row: ManagementCoverageRow;
  headline: string;
  facts: string[];
  hasArticles: boolean;
  unrated: string | null;
  how: string[];
}

interface Paging {
  summary: string;
  page: number;
  hasPrevious: boolean;
  hasNext: boolean;
}

/** Political coverage: the whole website, then every published story, server-paged. */
@Component({
  selector: 'app-mgmt-coverage',
  imports: [
    RouterLink,
    PageHeaderComponent,
    CoverageBarComponent,
    TechnicalDetailsComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    AgoPipe,
    ExactTimePipe,
  ],
  templateUrl: './coverage.component.html',
  styleUrl: './coverage.component.css',
})
export class CoverageComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);

  readonly sorts = COVERAGE_SORTS;
  readonly sortLabels = COVERAGE_SORT_LABELS;
  readonly loadFailed = "Political coverage couldn't load.";

  readonly query = signal<CoverageQuery>(DEFAULT_COVERAGE_QUERY);
  readonly searchText = signal('');
  readonly page = signal<ManagementCoveragePage | null>(null);
  readonly rows = signal<ManagementCoverageRow[] | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);

  private started = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private readonly requests = new Subject<{ key: string; request: ManagementCoverageQuery }>();
  private readonly searches = new Subject<string>();

  readonly mode = computed(() => this.query().breakdown);
  readonly view = computed(() => this.query().view);

  readonly viewOptions = computed(() =>
    (Object.keys(COVERAGE_VIEW_LABELS) as ManagementCoverageView[]).map((view) => ({
      view,
      label: COVERAGE_VIEW_LABELS[view],
      pressed: view === this.view(),
    })),
  );

  /** The difference between the two views, always on screen: the chosen one first. */
  readonly explanation = computed(() => {
    const view = this.view();
    const other: ManagementCoverageView = view === 'by_article' ? 'by_source' : 'by_article';
    return {
      label: COVERAGE_VIEW_LABELS[view],
      text: COVERAGE_VIEW_EXPLANATIONS[view],
      other: `${COVERAGE_VIEW_LABELS[other]}: ${COVERAGE_VIEW_EXPLANATIONS[other]}`,
    };
  });

  readonly breakdownButton = computed(() => (this.mode() === 'five' ? 'Show three categories' : 'Show five categories'));

  readonly notes = computed(() => [COVERAGE_UPDATES, this.mode() === 'five' ? FIVE_WAY_FOLD : THREE_WAY_FOLD, LEAN_BELONGS_TO_SOURCE]);

  readonly chips = computed(() =>
    COVERAGE_FILTERS.map((filter) => ({
      filter,
      label: COVERAGE_FILTER_LABELS[filter],
      pressed: filter === this.query().filter,
    })),
  );

  readonly site = computed(() => {
    const site = this.page()?.site;
    if (!site) {
      return null;
    }
    return {
      coverage: site,
      facts: coverageFacts(site, this.view(), 'published article'),
      hasArticles: site.articles > 0,
      unrated: unratedNames(site),
    };
  });

  readonly rowViews = computed<RowView[]>(() => {
    const mode = this.mode();
    const view = this.view();
    return (this.rows() ?? []).map((row) => ({
      row,
      headline: row.headline?.trim() || 'Untitled story',
      facts: coverageFacts(row.coverage, view),
      hasArticles: row.coverage.articles > 0,
      unrated: unratedNames(row.coverage),
      how: explainCoverage(row.coverage, mode, view),
    }));
  });

  /** No published story at all: nothing is filtered, and the server has none. */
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

  readonly paging = computed<Paging | null>(() => {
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

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key, request }) =>
          this.api.managementCoverage(request).pipe(
            map((page): Result => ({ ok: true, key, page })),
            catchError((error: unknown) => of<Result>({ ok: false, key, error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.searches.pipe(debounceTime(300), takeUntilDestroyed()).subscribe((text) => {
      if (!this.searchPending) {
        return;
      }
      this.searchPending = false;
      this.navigate({ q: text.trim() || null, page: null }, { replaceUrl: true });
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  /** Refetches the page on screen. The rows stay put until the answer arrives. */
  load(): void {
    const query = this.query();
    this.requests.next({ key: coverageRequestKey(query), request: coverageApiQuery(query) });
  }

  setView(view: ManagementCoverageView): void {
    this.navigate({ view: view === 'by_article' ? null : view, page: null });
  }

  toggleBreakdown(): void {
    this.navigate({ breakdown: this.mode() === 'five' ? null : 'five' });
  }

  setFilter(filter: ManagementCoverageFilter): void {
    this.navigate({ filter: filter === 'all' ? null : filter, page: null });
  }

  setSort(event: Event): void {
    const sort = (event.target as HTMLSelectElement).value;
    this.navigate({ sort: sort === 'updated' ? null : sort, page: null });
  }

  onSearch(event: Event): void {
    const text = (event.target as HTMLInputElement).value;
    this.searchText.set(text);
    this.searchPending = true;
    this.searches.next(text);
  }

  clearFilters(): void {
    this.searchPending = false;
    this.searchText.set('');
    this.navigate({ filter: null, q: null, page: null });
  }

  goToPage(page: number): void {
    this.navigate({ page: page > 0 ? page : null }, { keepScroll: false });
  }

  private onParams(params: ParamMap): void {
    const query = readCoverageQuery(params);
    const before = coverageRequestKey(this.query());
    this.query.set(query);
    if (!this.searchPending && query.q !== this.searchText().trim()) {
      this.searchText.set(query.q);
    }
    if (!this.started || coverageRequestKey(query) !== before) {
      this.started = true;
      this.load();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    if (result.ok) {
      const shown = this.rows();
      this.rows.set(
        shown && this.shownKey === result.key ? mergeInPlace(shown, result.page.items, (row) => row.ref) : result.page.items,
      );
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

  private navigate(params: Params, options: { replaceUrl?: boolean; keepScroll?: boolean } = {}): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: options.replaceUrl ?? false,
      ...(options.keepScroll === false ? {} : { scroll: 'manual' as const }),
    });
  }
}
