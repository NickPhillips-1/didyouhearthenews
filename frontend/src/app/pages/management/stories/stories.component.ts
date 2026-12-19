import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, NavigationStart, ParamMap, Params, Router, RouterOutlet } from '@angular/router';
import { Observable, Subject, catchError, debounceTime, map, of, switchMap, tap, throwError } from 'rxjs';
import { ManagementChangeRequest, ManagementDashboardChart, ManagementNewsSource, ManagementStoryFilter, ManagementStoryPage, ManagementStoryRow } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { frontPageStoryIds } from '../../home/front-page';
import { LIVE_STATE_TONE, STORY_FILTER_LABELS, STORY_SORT_LABELS, STORY_STATUS_LABELS, STORY_STATUS_TONE, Tone } from '../shared/copy';
import { formatCount, pluralize } from '../shared/plural';
import { formatShare } from '../shared/format';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import { ChangeDialogComponent } from './change-dialog.component';
import { APPLIED_MESSAGE, changeRequest } from './story-change';
import {
  DEFAULT_STORIES_QUERY,
  ORDER_LABELS,
  STORY_SORTS,
  STORY_TABS,
  StoriesQuery,
  TAB_LABELS,
  hasFilters,
  isStoryTab,
  isDateValue,
  mergeRows,
  readStoriesQuery,
  reviewOf,
  storiesApiQuery,
  storiesQueryKey,
} from './stories-query';
import { StoryLinkDirective, narrowStoriesLayout } from './story-link.directive';
import { changeTone, chartChange } from '../overview/overview-view';

function publishedHint(chart: ManagementDashboardChart | null): { hint: string | null; tone: 'up' | 'down' | 'flat' | 'none' } {
  if (!chart || chart.change == null || chart.change === 0) {
    return { hint: null, tone: 'none' };
  }
  return { hint: chartChange(chart), tone: changeTone(chart) };
}

function shownShare(share: number | null | undefined, fallback: number): string {
  return formatShare(share) ?? `${fallback}%`;
}

function coverageTip(row: ManagementStoryRow): string[] {
  const coverage = row.coverage;
  const total = coverage.trackedTotal + coverage.untracked;
  const rated =
    total > 0 && coverage.trackedTotal > 0
      ? `${Math.round((coverage.trackedTotal / total) * 100)}% of articles are from rated news sources`
      : null;
  return [
    `Left ${shownShare(row.leftShare, coverage.leftPct)} · ${pluralize(coverage.left, 'article')}`,
    `Center ${shownShare(row.centerShare, coverage.centerPct)} · ${pluralize(coverage.center, 'article')}`,
    `Right ${shownShare(row.rightShare, coverage.rightPct)} · ${pluralize(coverage.right, 'article')}`,
    pluralize(coverage.untracked, 'unrated article'),
    rated,
  ].filter((line): line is string => !!line);
}

export const FRONT_PAGE_FAILED = "The front page couldn't be loaded.";
const STORIES_FAILED = "The stories couldn't load.";

type FrontPage = { status: 'loading' } | { status: 'ready'; ids: number[] } | { status: 'failed' };

type StoriesResult =
  | { ok: true; key: string; page: ManagementStoryPage }
  | { ok: false; key: string; error: unknown; frontPage: boolean };

class FrontPageError {
  constructor(readonly cause: unknown) {}
}

interface MetricView {
  filter: ManagementStoryFilter;
  label: string;
  count: string | null;
  hint: string | null;
  tone: 'up' | 'down' | 'flat' | 'none';
  selected: boolean;
  disabled: boolean;
  title: string | null;
}

interface AppliedChip {
  key: string;
  label: string;
  pressed: boolean;
}

interface RowView {
  row: ManagementStoryRow;
  headline: string;
  status: string;
  tone: Tone;
  review: string;
  reviewTone: Tone;
  website: string;
  websiteTone: Tone;
  articles: string;
  sources: string;
  waiting: string | null;
  rated: boolean;
  coverageName: string;
  coverageTip: string[];
}

const CONFIDENCE_NOTE = 'The grouping step records a yes or no. It does not store a confidence score.';

type StoryColumn = 'articles' | 'sources' | 'coverage' | 'confidence' | 'review' | 'website' | 'updated' | 'actions';

interface Paging {
  summary: string;
  page: number;
  hasPrevious: boolean;
  hasNext: boolean;
}

/** Stories: the searchable list on the left and the open story on the right. */
@Component({
  selector: 'app-mgmt-stories',
  imports: [
    RouterOutlet,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    StoryLinkDirective,
    ChangeDialogComponent,
    AgoPipe,
    ExactTimePipe,
  ],
  templateUrl: './stories.component.html',
  styleUrl: './stories.component.css',
})
export class StoriesComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly sorts = STORY_SORTS;
  readonly sortLabels = STORY_SORT_LABELS;
  readonly tabs = STORY_TABS.map((filter) => ({ filter, label: TAB_LABELS[filter] }));
  readonly confidenceNote = CONFIDENCE_NOTE;
  readonly columnList: { id: StoryColumn; label: string }[] = [
    { id: 'articles', label: 'Articles' },
    { id: 'sources', label: 'News sources' },
    { id: 'coverage', label: 'Political coverage' },
    { id: 'confidence', label: 'Grouping confidence' },
    { id: 'review', label: 'Review' },
    { id: 'website', label: 'Website' },
    { id: 'updated', label: 'Last updated' },
    { id: 'actions', label: 'Actions' },
  ];
  readonly advancedFilters: ManagementStoryFilter[] = [
    'front_page',
    'not_published',
    'single_article',
    'multi_article',
    'multi_source',
    'possible_mistakes',
    'recently_updated',
  ];

  readonly query = signal<StoriesQuery>(DEFAULT_STORIES_QUERY);
  readonly searchText = signal('');
  readonly page = signal<ManagementStoryPage | null>(null);
  readonly rows = signal<ManagementStoryRow[] | null>(null);
  readonly error = signal<unknown>(null);
  readonly errorTitle = signal(STORIES_FAILED);
  readonly loading = signal(false);
  readonly replacing = signal(false);
  readonly frontPage = signal<FrontPage>({ status: 'loading' });
  readonly sources = signal<ManagementNewsSource[]>([]);
  readonly openRef = signal<string | null>(null);
  /** True once the drawer has slid in. False while it is off-screen or sliding out. */
  readonly drawerOpen = signal(false);
  readonly closing = signal(false);
  readonly filtersOpen = signal(false);
  readonly columnsOpen = signal(false);
  readonly listStale = signal(false);
  readonly notice = signal<string | null>(null);
  readonly rowChange = signal<ManagementChangeRequest | null>(null);
  readonly columns = signal<Record<StoryColumn, boolean>>({
    articles: true,
    sources: true,
    coverage: true,
    confidence: true,
    review: true,
    website: true,
    updated: true,
    actions: true,
  });

  private started = false;
  private alive = true;
  private pageScrollLocked = false;
  private closeTimer = 0;
  private closeQueued = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private listScroll: number | null = null;
  private pendingPage: ManagementStoryPage | null = null;
  private readonly requests = new Subject<{ query: StoriesQuery; key: string }>();
  private readonly frontPageRequests = new Subject<void>();
  private readonly searches = new Subject<string>();

  readonly publishedChart = signal<ManagementDashboardChart | null>(null);
  readonly liveTone = computed(() => LIVE_STATE_TONE[this.live.state()]);
  readonly writable = computed(() => this.live.readOnly() === false);
  readonly filtered = computed(() => hasFilters(this.query()));

  readonly metrics = computed<MetricView[]>(() => {
    const counts = this.page()?.counts ?? null;
    const front = this.frontPage();
    const active = this.query().filter;
    const failed = front.status === 'failed';
    const count = (value: number | null): string | null => (value == null ? null : formatCount(value));
    const published = publishedHint(this.publishedChart());
    const waiting = counts?.waitingForReview ?? null;
    return [
      { filter: 'all', label: 'Total stories', count: count(counts ? counts.all : null), hint: null, tone: 'none', selected: active === 'all', disabled: false, title: null },
      { filter: 'published', label: 'Published stories', count: count(counts ? counts.published : null), hint: published.hint, tone: published.tone, selected: active === 'published', disabled: false, title: null },
      {
        filter: 'front_page',
        label: 'On the front page',
        count: front.status === 'ready' ? count(front.ids.length) : null,
        hint: null,
        tone: 'none',
        selected: active === 'front_page',
        disabled: failed,
        title: failed ? FRONT_PAGE_FAILED : null,
      },
      {
        filter: 'waiting_for_review',
        label: 'Needs review',
        count: count(waiting),
        hint: waiting == null ? null : waiting > 0 ? 'Waiting for you' : 'None waiting',
        tone: 'none',
        selected: active === 'waiting_for_review',
        disabled: false,
        title: null,
      },
      {
        filter: 'possible_mistakes',
        label: 'Potential grouping mistakes',
        count: count(counts ? counts.possibleMistakes : null),
        hint: null,
        tone: 'none',
        selected: active === 'possible_mistakes',
        disabled: false,
        title: null,
      },
    ];
  });

  readonly applied = computed<AppliedChip[]>(() => {
    const query = this.query();
    const chips: AppliedChip[] = [];
    if (query.q) {
      chips.push({ key: 'q', label: `Search: ${query.q}`, pressed: false });
    }
    if (query.from) {
      chips.push({ key: 'from', label: `From ${query.from}`, pressed: false });
    }
    if (query.to) {
      chips.push({ key: 'to', label: `To ${query.to}`, pressed: false });
    }
    if (query.source) {
      const name = this.sourceOptions().find((option) => option.code === query.source)?.name ?? query.source;
      chips.push({ key: 'source', label: name, pressed: false });
    }
    if (!isStoryTab(query.filter)) {
      chips.push({ key: 'filter', label: STORY_FILTER_LABELS[query.filter], pressed: true });
    }
    return chips;
  });

  readonly narrowValue = computed(() => (isStoryTab(this.query().filter) ? '' : this.query().filter));

  readonly rowViews = computed<RowView[]>(() => {
    const front = this.frontPage();
    const onFront = new Set(front.status === 'ready' ? front.ids : []);
    return (this.rows() ?? []).map((row) => {
      const review = reviewOf(row);
      const featured = row.status === 'PUBLISHED' && row.storyId != null && onFront.has(row.storyId);
      const rated = (row.coverage?.trackedTotal ?? 0) > 0;
      return {
        row,
        headline: row.headline?.trim() || 'Untitled story',
        status: STORY_STATUS_LABELS[row.status] ?? 'Status not recorded',
        tone: STORY_STATUS_TONE[row.status] ?? 'muted',
        review: review.label,
        reviewTone: review.tone,
        website: featured ? 'On the front page' : (STORY_STATUS_LABELS[row.status] ?? 'Status not recorded'),
        websiteTone: featured || row.status === 'PUBLISHED' ? 'ok' : 'muted',
        articles: pluralize(row.articleCount, 'article'),
        sources: pluralize(row.sourceCount, 'news source'),
        waiting: row.waitingCount > 0 ? `${formatCount(row.waitingCount)} waiting` : null,
        rated,
        coverageName: rated
          ? `Left ${shownShare(row.leftShare, row.coverage.leftPct)}, Center ${shownShare(row.centerShare, row.coverage.centerPct)}, Right ${shownShare(row.rightShare, row.coverage.rightPct)}`
          : 'Not enough data',
        coverageTip: rated ? coverageTip(row) : [],
      };
    });
  });

  readonly empty = computed<'fresh' | 'filtered' | 'page' | null>(() => {
    const page = this.page();
    const rows = this.rows();
    if (!page || !rows || rows.length > 0) {
      return null;
    }
    if (page.total > 0) {
      return 'page';
    }
    return hasFilters(this.query()) ? 'filtered' : 'fresh';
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

  readonly sourceOptions = computed(() => {
    const options = this.sources().map((source) => ({ code: source.code, name: source.name?.trim() || source.code }));
    const current = this.query().source;
    if (current && !options.some((option) => option.code === current)) {
      options.push({ code: current, name: current });
    }
    return options;
  });

  readonly orderLabel = computed(() => ORDER_LABELS[this.query().sort][this.query().order]);

  readonly dateNote = computed(() => {
    const { from, to } = this.query();
    return from && to && from > to ? 'The From date is after the To date, so no story can match.' : null;
  });

  constructor() {
    effect(() => {
      if (this.alive) {
        this.setPageScrollLocked(this.openRef() !== null);
      }
    });
    this.destroyRef.onDestroy(() => {
      this.alive = false;
      window.clearTimeout(this.closeTimer);
      this.setPageScrollLocked(false);
    });
    this.openRef.set(this.childRef());
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ query, key }) => {
          const started = Date.now();
          const show = this.rows() == null || this.replacing();
          return this.fetch(query).pipe(
            map((page): StoriesResult => ({ ok: true, key, page })),
            catchError((error: unknown) =>
              of<StoriesResult>(
                error instanceof FrontPageError
                  ? { ok: false, key, error: error.cause, frontPage: true }
                  : { ok: false, key, error, frontPage: false },
              ),
            ),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.frontPageRequests
      .pipe(
        switchMap(() => this.frontPageIds().pipe(catchError(() => of(null)))),
        takeUntilDestroyed(),
      )
      .subscribe();
    this.api
      .managementDashboardChart('published_stories', '7d')
      .pipe(catchError(() => of(null)), takeUntilDestroyed())
      .subscribe((chart) => this.publishedChart.set(chart));
    this.searches.pipe(debounceTime(300), takeUntilDestroyed()).subscribe((text) => {
      if (!this.searchPending) {
        return;
      }
      this.searchPending = false;
      this.navigate({ q: text.trim() || null, page: null }, { replaceUrl: true });
    });
    this.router.events.pipe(takeUntilDestroyed()).subscribe((event) => {
      if (event instanceof NavigationStart && this.openRef() === null) {
        this.listScroll = window.scrollY;
      } else if (event instanceof NavigationEnd) {
        this.onNavigated();
      }
    });
    this.api
      .managementNewsSources({ tab: 'all', size: 100, sort: 'name', order: 'asc' })
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(),
      )
      .subscribe((page) => this.sources.set(page?.items ?? []));
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  /** Refetches the current page and the front page selection. Rows stay on screen meanwhile. */
  load(): void {
    const query = this.query();
    if (query.filter !== 'front_page') {
      this.frontPageRequests.next();
    }
    this.requests.next({ query, key: storiesQueryKey(query) });
  }

  setFilter(filter: ManagementStoryFilter): void {
    this.navigate({ filter: filter === 'all' ? null : filter, page: null });
  }

  setSort(event: Event): void {
    const sort = (event.target as HTMLSelectElement).value;
    this.navigate({ sort: sort === 'updated' ? null : sort, page: null });
  }

  toggleOrder(): void {
    this.navigate({ order: this.query().order === 'desc' ? 'asc' : null, page: null });
  }

  setDate(which: 'from' | 'to', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ [which]: isDateValue(value) ? value : null, page: null });
  }

  setSource(event: Event): void {
    const source = (event.target as HTMLSelectElement).value;
    this.navigate({ source: source || null, page: null });
  }

  setNarrow(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.navigate({ filter: value && value !== 'all' ? value : null, page: null });
  }

  setColumnSort(sort: string): void {
    const current = this.query();
    if (current.sort === sort) {
      this.navigate({ order: current.order === 'desc' ? 'asc' : null, page: null });
      return;
    }
    this.navigate({ sort: sort === 'updated' ? null : sort, order: null, page: null });
  }

  removeChip(key: string): void {
    if (key === 'q') {
      this.searchPending = false;
      this.searchText.set('');
    }
    this.navigate({ [key]: null, page: null });
  }

  toggleColumn(column: StoryColumn): void {
    this.columns.update((current) => ({ ...current, [column]: !current[column] }));
  }

  previewRow(kind: 'PUBLISH_STORY' | 'HIDE_STORY', ref: string): void {
    this.rowChange.set(changeRequest(kind, ref));
  }

  onRowApplied(): void {
    this.rowChange.set(null);
    this.notice.set(APPLIED_MESSAGE);
    this.load();
  }

  showLatest(): void {
    const pending = this.pendingPage;
    if (!pending) {
      this.listStale.set(false);
      return;
    }
    this.rows.set(pending.items);
    this.page.set(pending);
    this.pendingPage = null;
    this.listStale.set(false);
  }

  filterLabel(filter: ManagementStoryFilter): string {
    return STORY_FILTER_LABELS[filter];
  }

  ariaSort(sort: string): 'ascending' | 'descending' | 'none' {
    if (this.query().sort !== sort) {
      return 'none';
    }
    return this.query().order === 'asc' ? 'ascending' : 'descending';
  }

  coverageSides(view: RowView): { id: string; pct: number }[] {
    return [
      { id: 'left', pct: view.row.leftShare ?? view.row.coverage.leftPct },
      { id: 'center', pct: view.row.centerShare ?? view.row.coverage.centerPct },
      { id: 'right', pct: view.row.rightShare ?? view.row.coverage.rightPct },
    ];
  }

  closeStory(): void {
    if (this.openRef() === null || this.closing()) {
      return;
    }
    if (this.prefersReducedMotion()) {
      this.navigateClosed();
      return;
    }
    this.closing.set(true);
    this.drawerOpen.set(false);
    window.clearTimeout(this.closeTimer);
    this.closeTimer = window.setTimeout(() => this.navigateClosed(), 480);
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
    this.navigate({ filter: null, q: null, from: null, to: null, source: null, page: null });
  }

  goToPage(page: number): void {
    this.navigate({ page: page > 0 ? page : null }, { keepScroll: false });
  }

  private onParams(params: ParamMap): void {
    const query = readStoriesQuery(params);
    const changed = storiesQueryKey(query) !== storiesQueryKey(this.query());
    if (this.started && !changed) {
      return;
    }
    this.query.set(query);
    if (!this.searchPending && query.q !== this.searchText().trim()) {
      this.searchText.set(query.q);
    }
    if (!this.started) {
      this.started = true;
      this.load();
      return;
    }
    this.replacing.set(true);
    this.requests.next({ query, key: storiesQueryKey(query) });
  }

  private fetch(query: StoriesQuery): Observable<ManagementStoryPage> {
    const request = storiesApiQuery(query);
    if (query.filter !== 'front_page') {
      return this.api.managementStories(request);
    }
    return this.frontPageIds().pipe(
      catchError((error: unknown) => throwError(() => new FrontPageError(error))),
      switchMap((ids) => this.api.managementStories({ ...request, ids })),
    );
  }

  /** The home page selection for a signed-out reader, computed the way the home page does it. */
  private frontPageIds(): Observable<number[]> {
    return this.api.list().pipe(
      map((stories) => frontPageStoryIds(stories)),
      tap({
        next: (ids) => this.frontPage.set({ status: 'ready', ids }),
        error: () => this.frontPage.set({ status: 'failed' }),
      }),
    );
  }

  private receive(result: StoriesResult): void {
    this.loading.set(false);
    this.replacing.set(false);
    if (result.ok) {
      const shown = this.rows();
      const same = shown != null && this.shownKey === result.key;
      if (same) {
        const before = new Set(shown.map((row) => row.ref));
        const newcomers = result.page.items.some((row) => !before.has(row.ref));
        this.rows.set(mergeRows(shown, result.page.items));
        if (newcomers) {
          this.pendingPage = result.page;
          this.listStale.set(true);
        }
      } else {
        this.rows.set(result.page.items);
        this.pendingPage = null;
        this.listStale.set(false);
      }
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
    this.errorTitle.set(result.frontPage ? FRONT_PAGE_FAILED : STORIES_FAILED);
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

  /** The list stays where it was. Only the open story scrolls. */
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

  private childRef(): string | null {
    return this.route.snapshot.firstChild?.paramMap.get('ref') ?? null;
  }

  private prefersReducedMotion(): boolean {
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  /** Slides the drawer in. A story that is already showing stays where it is. */
  private presentDrawer(): void {
    if (this.openRef() === null || this.closing()) {
      return;
    }
    this.drawerOpen.set(true);
  }

  private navigateClosed(): void {
    window.clearTimeout(this.closeTimer);
    if (this.closeQueued || this.openRef() === null) {
      if (this.openRef() === null) {
        this.closing.set(false);
      }
      return;
    }
    this.closeQueued = true;
    void this.router
      .navigate(['/management/stories'], {
        queryParams: { detail: null },
        queryParamsHandling: 'merge',
      })
      .finally(() => {
        this.closeQueued = false;
      });
  }

  private onNavigated(): void {
    const previous = this.openRef();
    const next = this.childRef();
    if (previous !== next) {
      this.openRef.set(next);
    }
    if (next !== null) {
      window.clearTimeout(this.closeTimer);
      this.closing.set(false);
      this.closeQueued = false;
      this.presentDrawer();
    } else if (previous !== next) {
      this.closing.set(false);
      this.drawerOpen.set(false);
    }
    if (previous === next) {
      return;
    }
    if (previous !== null && next === null && narrowStoriesLayout()) {
      const scroll = this.listScroll;
      afterNextRender(
        () => {
          if (scroll != null) {
            window.scrollTo({ top: scroll });
          }
          const rows = Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('a[data-ref]'));
          rows.find((row) => row.dataset['ref'] === previous)?.focus({ preventScroll: true });
        },
        { injector: this.injector },
      );
    }
  }
}
