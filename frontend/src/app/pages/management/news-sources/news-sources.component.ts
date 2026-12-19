import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementLean,
  ManagementNewsSource,
  ManagementSourceDraft,
  ManagementSourcePage,
  ManagementSourcePreview,
  ManagementSourceTab,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  LEAN_LABELS,
  SOURCE_APPROVAL_LABELS,
  SOURCE_HEALTH_LABELS,
  SOURCE_HEALTH_TONE,
  SOURCE_SORT_LABELS,
  SOURCE_TAB_LABELS,
  Tone,
} from '../shared/copy';
import { formatCount, pluralize } from '../shared/plural';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import { mergeInPlace } from '../coverage/coverage-query';
import { NewsSourceDetailComponent } from './news-source-detail.component';
import {
  DEFAULT_SOURCES_QUERY,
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
  approvalTone: Tone;
  collection: string;
  collected: string;
  published: string;
  duplicates: string | null;
}

const METRICS: ManagementSourceTab[] = ['all', 'approved', 'collecting', 'issues', 'waiting', 'unrated'];
const EXTRA_FILTERS: ManagementSourceTab[] = ['paused', 'disabled', 'rejected'];
const FREQUENCIES = [
  { seconds: 300, label: 'Every 5 minutes' },
  { seconds: 900, label: 'Every 15 minutes' },
  { seconds: 3600, label: 'Every hour' },
  { seconds: 21600, label: 'Every 6 hours' },
  { seconds: 86400, label: 'Every day' },
];
const PREVIEW_ERRORS: Record<string, string> = {
  MISSING_NAME: 'Enter the news source name.',
  NOT_HTTPS: 'Use an https address. Other addresses are refused.',
  PRIVATE_ADDRESS: 'That address cannot be collected from this server.',
  FETCH_FAILED: 'The feed could not be read.',
  HTTP_ERROR: 'The feed returned an error.',
  EMPTY_FEED: 'The feed did not return any articles.',
  UNSUPPORTED_FEED: 'That feed is not a supported collection format.',
  DUPLICATE_DOMAIN: 'A news source with this website is already registered.',
  DUPLICATE_NAME: 'A news source with this name is already registered.',
  BAD_FREQUENCY: 'Choose a collection frequency.',
  RATING_NEEDS_EVIDENCE: 'A political rating needs an https reference, or leave the source unrated.',
  NOT_CONFIGURED: 'This news source has no collection address.',
};

/** News sources: summary counts and one publication at a time. */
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
  private readonly hold = inject(ManagementLoadingHold);

  readonly metrics = METRICS;
  readonly frequencies = FREQUENCIES;
  readonly leans = Object.keys(LEAN_LABELS) as ManagementLean[];
  readonly leanLabels = LEAN_LABELS;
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
  readonly replacing = signal(false);
  readonly openCode = signal<string | null>(null);
  readonly hiddenColumns = signal<string[]>([]);
  readonly filtersOpen = signal(false);
  readonly columnsOpen = signal(false);
  readonly formOpen = signal(false);
  readonly saving = signal(false);
  readonly preview = signal<ManagementSourcePreview | null>(null);
  readonly formError = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  readonly acting = signal<string | null>(null);
  readonly confirmReject = signal<string | null>(null);
  readonly draft = signal<ManagementSourceDraft>({
    name: '',
    website: '',
    feedUrl: '',
    lean: null,
    evidenceUrl: '',
    note: '',
    pollIntervalSeconds: 900,
  });

  private started = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private readonly requests = new Subject<{ key: string; query: SourcesQuery }>();
  private readonly searches = new Subject<string>();

  readonly readOnly = computed(() => this.live.readOnly() === true);

  readonly metricCards = computed(() => {
    const counts = this.page()?.counts;
    const active = this.query().tab;
    return this.metrics.map((tab) => ({
      tab,
      label: this.tabLabels[tab],
      value: counts ? formatCount(countFor(counts, tab)) : null,
      selected: tab === active,
    }));
  });

  readonly extraFilter = computed(() => {
    const tab = this.query().tab;
    return EXTRA_FILTERS.includes(tab) ? this.tabLabels[tab] : null;
  });

  readonly rowViews = computed<SourceRow[]>(() => {
    const names = new Map((this.rows() ?? []).map((source) => [source.code, source.name?.trim() || 'Untitled news source']));
    return (this.rows() ?? []).map((source) => ({
      source,
      name: source.name?.trim() || 'Untitled news source',
      websites: (source.websites ?? []).filter((site) => site.trim().length > 0).join(', ') || 'No website recorded',
      lean: source.lean ? LEAN_LABELS[source.lean] : 'Unrated',
      approval: SOURCE_APPROVAL_LABELS[source.approval] ?? 'Approval not recorded',
      approvalTone: approvalTone(source.approval),
      collection: collectionLabel(source),
      collected: formatCount(source.articlesCollected),
      published: formatCount(source.articlesPublished),
      duplicates: duplicateText(source, names),
    }));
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

  constructor() {
    this.openCode.set(this.childCode());
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ key, query }) => {
          const started = Date.now();
          const show = this.page() == null || this.replacing();
          return this.api.managementNewsSources(sourcesApiQuery(query)).pipe(
            map((page): Result => ({ ok: true, key, page })),
            catchError((error: unknown) => of<Result>({ ok: false, key, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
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
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => {
      this.load();
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    const query = this.query();
    this.requests.next({ key: sourcesRequestKey(query), query });
  }

  setTab(tab: ManagementSourceTab): void {
    this.navigate({ tab: tab === 'all' ? null : tab, page: null });
  }

  columnVisible(id: string): boolean {
    return !this.hiddenColumns().includes(id);
  }

  toggleColumn(id: string): void {
    const hidden = this.hiddenColumns();
    this.hiddenColumns.set(hidden.includes(id) ? hidden.filter((item) => item !== id) : [...hidden, id]);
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

  closePanel(): void {
    void this.router.navigate(['/management/news-sources'], { queryParamsHandling: 'preserve' });
  }

  openForm(): void {
    this.preview.set(null);
    this.formError.set(null);
    this.formOpen.set(true);
  }

  closeForm(): void {
    if (!this.saving()) {
      this.formOpen.set(false);
    }
  }

  updateDraft(partial: Partial<ManagementSourceDraft>): void {
    this.draft.update((draft) => ({ ...draft, ...partial }));
  }

  checkDraft(): void {
    this.formError.set(null);
    this.saving.set(true);
    this.api.previewNewsSource(this.draftBody()).subscribe({
      next: (preview) => {
        this.saving.set(false);
        this.preview.set(preview);
        this.formError.set(preview.ok ? null : previewMessage(preview));
      },
      error: () => {
        this.saving.set(false);
        this.formError.set("The news source couldn't be checked.");
      },
    });
  }

  saveDraft(): void {
    if (this.readOnly() || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.formError.set(null);
    this.api.createNewsSource(this.draftBody()).subscribe({
      next: (detail) => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.notice.set(`${detail.source.name} was added and is waiting for approval.`);
        this.live.refresh(false);
        void this.router.navigate(['/management/news-sources', detail.source.code], { queryParamsHandling: 'preserve' });
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.formError.set(messageOf(error));
      },
    });
  }

  pause(code: string): void {
    this.act(code, this.api.pauseNewsSource(code), 'Collection paused. Existing articles stay on the website.');
  }

  resume(code: string): void {
    this.act(code, this.api.resumeNewsSource(code), 'Collection resumed.');
  }

  reject(code: string): void {
    this.confirmReject.set(null);
    this.act(code, this.api.rejectNewsSource(code), 'The news source was rejected. Existing articles stay on the website.');
  }

  private act(code: string, request: import('rxjs').Observable<unknown>, message: string): void {
    if (this.readOnly() || this.acting()) {
      return;
    }
    this.acting.set(code);
    this.notice.set(null);
    request.subscribe({
      next: () => {
        this.acting.set(null);
        this.notice.set(message);
        this.live.refresh(false);
      },
      error: () => {
        this.acting.set(null);
        this.notice.set('That action could not be completed.');
      },
    });
  }

  private draftBody(): ManagementSourceDraft {
    const draft = this.draft();
    return {
      ...draft,
      name: draft.name.trim(),
      website: draft.website.trim(),
      feedUrl: draft.feedUrl.trim(),
      lean: draft.lean,
      evidenceUrl: draft.evidenceUrl?.trim() || null,
      note: draft.note?.trim() || null,
    };
  }

  private onParams(params: ParamMap): void {
    const query = readSourcesQuery(params);
    const before = sourcesRequestKey(this.query());
    this.query.set(query);
    if (!this.searchPending && query.q !== this.searchText().trim()) {
      this.searchText.set(query.q);
    }
    if (!this.started || sourcesRequestKey(query) !== before) {
      if (this.started) {
        this.replacing.set(true);
      }
      this.started = true;
      this.load();
    }
  }

  private receive(result: Result): void {
    this.loading.set(false);
    this.replacing.set(false);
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

function countFor(counts: ManagementSourcePage['counts'], tab: ManagementSourceTab): number {
  switch (tab) {
    case 'approved':
      return counts.approved;
    case 'collecting':
      return counts.collecting;
    case 'issues':
      return counts.issues;
    case 'waiting':
      return counts.waiting;
    case 'unrated':
      return counts.unrated;
    case 'paused':
      return counts.paused;
    case 'rejected':
      return counts.rejected;
    case 'disabled':
      return counts.disabled;
    default:
      return counts.all;
  }
}

function approvalTone(approval: ManagementNewsSource['approval']): Tone {
  if (approval === 'APPROVED') {
    return 'ok';
  }
  if (approval === 'WAITING') {
    return 'warn';
  }
  if (approval === 'REJECTED') {
    return 'bad';
  }
  return 'muted';
}

function collectionLabel(source: ManagementNewsSource): string {
  if (source.health === 'PAUSED') {
    return 'Paused';
  }
  if (source.health === 'NOT_CONFIGURED') {
    return 'Not configured';
  }
  return source.collecting ? 'Collecting' : 'Not collecting';
}

function duplicateText(source: ManagementNewsSource, names: Map<string, string>): string | null {
  const duplicateNames = (source.possibleDuplicates ?? []).map((code) => names.get(code)).filter((name): name is string => !!name);
  if (duplicateNames.length > 0) {
    return `Possible duplicate of ${duplicateNames.join(', ')}. Nothing is merged automatically.`;
  }
  if ((source.possibleDuplicates ?? []).length > 0) {
    return `Possible duplicate of ${pluralize(source.possibleDuplicates.length, 'other news source')}. Nothing is merged automatically.`;
  }
  return null;
}

function previewMessage(preview: ManagementSourcePreview): string {
  const code = preview.errors[0];
  if (code === 'HTTP_ERROR' && preview.status) {
    return `The feed returned status ${preview.status}.`;
  }
  return PREVIEW_ERRORS[code] ?? "The news source couldn't be checked.";
}

function messageOf(error: unknown): string {
  const code = (error as { error?: { message?: string } })?.error?.message;
  return (code && PREVIEW_ERRORS[code]) || "The news source couldn't be added.";
}
