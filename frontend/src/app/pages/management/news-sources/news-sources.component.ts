import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import { ManagementNewsSource, ManagementSourcePage, ManagementSourceTab } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  LEAN_LABELS,
  SOURCE_APPROVAL_LABELS,
  SOURCE_HEALTH_LABELS,
  SOURCE_HEALTH_TONE,
  SOURCE_SORT_LABELS,
  SOURCE_TAB_LABELS,
} from '../shared/copy';
import { formatCount, pluralize } from '../shared/plural';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent } from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import { mergeInPlace } from '../coverage/coverage-query';
import { NewsSourceDetailComponent } from './news-source-detail.component';
import {
  DEFAULT_SOURCES_QUERY,
  SOURCE_TABS,
  SourcesQuery,
  hasSourceFilters,
  readSourcesQuery,
  sourcesApiQuery,
  sourcesRequestKey,
} from './sources-query';

type Result = { ok: true; key: string; page: ManagementSourcePage } | { ok: false; key: string; error: unknown };

interface SourceRow {
  source: ManagementNewsSource;
  name: string;
  websites: string;
  lean: string;
  approval: string;
  collecting: string;
  collected: string;
  published: string;
  duplicates: string | null;
}

interface Paging {
  summary: string;
  page: number;
  hasPrevious: boolean;
  hasNext: boolean;
}

/** News sources: one table, with a publication expanded under its own row. */
@Component({
  selector: 'app-mgmt-news-sources',
  imports: [
    RouterLink,
    RouterOutlet,
    PageHeaderComponent,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    AgoPipe,
    ExactTimePipe,
    NewsSourceDetailComponent,
  ],
  templateUrl: './news-sources.component.html',
  styleUrl: './news-sources.component.css',
})
export class NewsSourcesComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);

  readonly tabs = SOURCE_TABS;
  readonly tabLabels = SOURCE_TAB_LABELS;
  readonly sortLabels = SOURCE_SORT_LABELS;
  readonly healthLabels = SOURCE_HEALTH_LABELS;
  readonly healthTones = SOURCE_HEALTH_TONE;
  readonly loadFailed = "News sources couldn't load.";

  readonly query = signal<SourcesQuery>(DEFAULT_SOURCES_QUERY);
  readonly searchText = signal('');
  readonly page = signal<ManagementSourcePage | null>(null);
  readonly rows = signal<ManagementNewsSource[] | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly openCode = signal<string | null>(null);

  private started = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private readonly requests = new Subject<{ key: string; query: SourcesQuery }>();
  private readonly searches = new Subject<string>();

  readonly chips = computed(() => {
    const counts = this.page()?.counts ?? null;
    const active = this.query().tab;
    return this.tabs.map((tab) => {
      const count = counts ? counts[tab] : null;
      return { tab, label: this.tabLabels[tab], count: count != null && count > 0 ? formatCount(count) : null, selected: tab === active };
    });
  });

  readonly rowViews = computed<SourceRow[]>(() => {
    const names = new Map((this.rows() ?? []).map((source) => [source.code, source.name?.trim() || 'Untitled news source']));
    return (this.rows() ?? []).map((source) => {
      const websites = (source.websites ?? []).map((site) => site.trim()).filter((site) => site.length > 0);
      const duplicateNames = (source.possibleDuplicates ?? [])
        .map((code) => names.get(code))
        .filter((name): name is string => !!name);
      const hidden = (source.possibleDuplicates ?? []).length - duplicateNames.length;
      let duplicates: string | null = null;
      if (duplicateNames.length > 0) {
        duplicates = `Possible duplicate of ${duplicateNames.join(', ')}. Nothing is merged automatically.`;
      } else if ((source.possibleDuplicates ?? []).length > 0) {
        duplicates = `Possible duplicate of ${pluralize(hidden, 'other news source')}. Nothing is merged automatically.`;
      }
      return {
        source,
        name: source.name?.trim() || 'Untitled news source',
        websites: websites.length > 0 ? websites.join(', ') : 'No website recorded',
        lean: source.lean ? LEAN_LABELS[source.lean] : 'Unrated',
        approval: SOURCE_APPROVAL_LABELS[source.approval] ?? 'Approval not recorded',
        collecting: source.collecting ? 'Collecting' : 'Not collecting',
        collected: formatCount(source.articlesCollected),
        published: formatCount(source.articlesPublished),
        duplicates,
      };
    });
  });

  readonly fresh = computed(() => {
    const page = this.page();
    return !!page && page.total === 0 && (this.rows()?.length ?? 0) === 0 && !hasSourceFilters(this.query());
  });

  readonly empty = computed<'filtered' | 'page' | null>(() => {
    const page = this.page();
    const rows = this.rows();
    if (!page || !rows || rows.length > 0) {
      return null;
    }
    return page.total > 0 ? 'page' : 'filtered';
  });

  /** Detail for a publication that is not on the current page of the table. */
  readonly showDetachedDetail = computed(() => {
    const code = this.openCode();
    const rows = this.rows();
    if (!code || rows === null) {
      return false;
    }
    if (this.fresh() || this.empty() !== null) {
      return true;
    }
    return !rows.some((row) => row.code === code);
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
    this.openCode.set(this.childCode());
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key, query }) =>
          this.api.managementNewsSources(sourcesApiQuery(query)).pipe(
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
      this.navigate({ q: text.trim() || null, page: null }, true);
    });
    this.router.events.pipe(takeUntilDestroyed()).subscribe(() => {
      const code = this.childCode();
      if (code !== this.openCode()) {
        this.openCode.set(code);
      }
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    const query = this.query();
    this.requests.next({ key: sourcesRequestKey(query), query });
  }

  setTab(tab: ManagementSourceTab): void {
    this.navigate({ tab: tab === 'all' ? null : tab, page: null });
  }

  ariaSort(sort: string): 'ascending' | 'descending' | 'none' {
    const query = this.query();
    if (query.sort !== sort) {
      return 'none';
    }
    return query.order === 'asc' ? 'ascending' : 'descending';
  }

  setSort(sort: string): void {
    const current = this.query();
    if (sort === current.sort) {
      this.navigate({ order: current.order === 'asc' ? 'desc' : null, page: null });
      return;
    }
    this.navigate({ sort: sort === 'name' ? null : sort, order: null, page: null });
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
    this.navigate({ tab: null, q: null, page: null });
  }

  goToPage(page: number): void {
    this.navigate({ page: page > 0 ? page : null });
  }

  private onParams(params: ParamMap): void {
    const query = readSourcesQuery(params);
    const before = sourcesRequestKey(this.query());
    this.query.set(query);
    if (!this.searchPending && query.q !== this.searchText().trim()) {
      this.searchText.set(query.q);
    }
    if (!this.started || sourcesRequestKey(query) !== before) {
      this.started = true;
      this.load();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    if (result.ok) {
      const shown = this.rows();
      this.rows.set(shown && this.shownKey === result.key ? mergeInPlace(shown, result.page.items, (row) => row.code) : result.page.items);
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

  private navigate(params: Params, replaceUrl = false): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl,
    });
  }

  private childCode(): string | null {
    return this.route.snapshot.firstChild?.paramMap.get('code') ?? null;
  }
}
