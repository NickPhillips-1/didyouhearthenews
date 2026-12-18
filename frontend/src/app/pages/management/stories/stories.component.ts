import { Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, NavigationStart, ParamMap, Params, Router, RouterOutlet } from '@angular/router';
import { Observable, Subject, catchError, debounceTime, map, of, switchMap, tap, throwError } from 'rxjs';
import { BiasBarComponent } from '../../../bias-bar/bias-bar.component';
import { ManagementNewsSource, ManagementStoryFilter, ManagementStoryPage, ManagementStoryRow } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { frontPageStoryIds } from '../../home/front-page';
import { STORY_FILTER_LABELS, STORY_SORT_LABELS, STORY_STATUS_LABELS, STORY_STATUS_TONE, Tone } from '../shared/copy';
import { formatCount, pluralize } from '../shared/plural';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent } from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  DEFAULT_STORIES_QUERY,
  ORDER_LABELS,
  STORY_FILTERS,
  STORY_SORTS,
  StoriesQuery,
  filterCount,
  hasFilters,
  isDateValue,
  mergeRows,
  readStoriesQuery,
  storiesApiQuery,
  storiesQueryKey,
} from './stories-query';
import { StoryLinkDirective, narrowStoriesLayout } from './story-link.directive';

export const FRONT_PAGE_FAILED = "The front page couldn't be loaded.";
const STORIES_FAILED = "The stories couldn't load.";

type FrontPage = { status: 'loading' } | { status: 'ready'; ids: number[] } | { status: 'failed' };

type StoriesResult =
  | { ok: true; key: string; page: ManagementStoryPage }
  | { ok: false; key: string; error: unknown; frontPage: boolean };

class FrontPageError {
  constructor(readonly cause: unknown) {}
}

interface FilterChip {
  filter: ManagementStoryFilter;
  label: string;
  count: string | null;
  pressed: boolean;
  disabled: boolean;
  title: string | null;
}

interface RowView {
  row: ManagementStoryRow;
  headline: string;
  status: string;
  tone: Tone;
  facts: string;
  waiting: string | null;
  rated: boolean;
  storyId: string;
}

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
    BiasBarComponent,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    StoryLinkDirective,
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
  readonly live = inject(ManagementLiveService);

  readonly sorts = STORY_SORTS;
  readonly sortLabels = STORY_SORT_LABELS;

  readonly query = signal<StoriesQuery>(DEFAULT_STORIES_QUERY);
  readonly searchText = signal('');
  readonly page = signal<ManagementStoryPage | null>(null);
  readonly rows = signal<ManagementStoryRow[] | null>(null);
  readonly error = signal<unknown>(null);
  readonly errorTitle = signal(STORIES_FAILED);
  readonly loading = signal(false);
  readonly frontPage = signal<FrontPage>({ status: 'loading' });
  readonly sources = signal<ManagementNewsSource[]>([]);
  readonly openRef = signal<string | null>(null);

  private started = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private listScroll: number | null = null;
  private readonly requests = new Subject<{ query: StoriesQuery; key: string }>();
  private readonly frontPageRequests = new Subject<void>();
  private readonly searches = new Subject<string>();

  readonly chips = computed<FilterChip[]>(() => {
    const counts = this.page()?.counts ?? null;
    const front = this.frontPage();
    const active = this.query().filter;
    return STORY_FILTERS.map((filter) => {
      const failed = filter === 'front_page' && front.status === 'failed';
      const count =
        filter === 'front_page' ? (front.status === 'ready' ? front.ids.length : null) : counts ? filterCount(filter, counts) : null;
      return {
        filter,
        label: STORY_FILTER_LABELS[filter],
        count: count == null ? null : formatCount(count),
        pressed: filter === active,
        disabled: failed,
        title: failed ? FRONT_PAGE_FAILED : null,
      };
    });
  });

  readonly rowViews = computed<RowView[]>(() =>
    (this.rows() ?? []).map((row) => ({
      row,
      headline: row.headline?.trim() || 'Untitled story',
      status: STORY_STATUS_LABELS[row.status] ?? 'Status not recorded',
      tone: STORY_STATUS_TONE[row.status] ?? 'muted',
      facts: `${pluralize(row.articleCount, 'article')} · ${pluralize(row.sourceCount, 'news source')}`,
      waiting: row.waitingCount > 0 ? `${formatCount(row.waitingCount)} waiting for review` : null,
      rated: (row.coverage?.trackedTotal ?? 0) > 0,
      storyId: row.storyId != null ? `Story ID ${row.storyId}` : 'Not published yet',
    })),
  );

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
    this.openRef.set(this.childRef());
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ query, key }) =>
          this.fetch(query).pipe(
            map((page): StoriesResult => ({ ok: true, key, page })),
            catchError((error: unknown) =>
              of<StoriesResult>(
                error instanceof FrontPageError
                  ? { ok: false, key, error: error.cause, frontPage: true }
                  : { ok: false, key, error, frontPage: false },
              ),
            ),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.frontPageRequests
      .pipe(
        switchMap(() => this.frontPageIds().pipe(catchError(() => of(null)))),
        takeUntilDestroyed(),
      )
      .subscribe();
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
    if (result.ok) {
      const shown = this.rows();
      this.rows.set(shown && this.shownKey === result.key ? mergeRows(shown, result.page.items) : result.page.items);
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

  private childRef(): string | null {
    return this.route.snapshot.firstChild?.paramMap.get('ref') ?? null;
  }

  private onNavigated(): void {
    const previous = this.openRef();
    const next = this.childRef();
    if (previous === next) {
      return;
    }
    this.openRef.set(next);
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
