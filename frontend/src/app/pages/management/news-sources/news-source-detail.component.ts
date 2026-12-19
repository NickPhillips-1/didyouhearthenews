import { Component, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, catchError, distinctUntilChanged, filter, map, of, switchMap, tap } from 'rxjs';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementApprovalChange, ManagementCollectionRun, ManagementFeed, ManagementLean, ManagementNewsSourceDetail, ManagementSourcePreview } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  ARTICLE_STATE_LABELS,
  BLOCKED_REASON_LABELS,
  LEAN_LABELS,
  LEAN_SOURCE_LABELS,
  RUN_STATUS_LABELS,
  RUN_STATUS_TONE,
  SOURCE_APPROVAL_LABELS,
  SOURCE_HEALTH_LABELS,
  SOURCE_HEALTH_TONE,
} from '../shared/copy';
import { formatDuration, formatPct } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, SkeletonComponent, StatusPillComponent, TechnicalDetailsComponent } from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';

type Result = { ok: true; detail: ManagementNewsSourceDetail } | { ok: false; missing: boolean };

function looksLikeCode(value: string): boolean {
  return /^[A-Z][A-Z0-9_]{3,}$/.test(value) || /^[a-z0-9]+(?:_[a-z0-9]+)+$/.test(value);
}

function feedLabel(feed: ManagementFeed, index: number): string {
  const kind = feed.kind?.trim();
  if (!kind || looksLikeCode(kind)) {
    return `Feed ${index + 1}`;
  }
  return kind.toLowerCase() === 'rss' ? 'RSS feed' : `${kind} feed`;
}

/** One news source: ratings, articles, collection, and approval history. */
@Component({
  selector: 'app-mgmt-news-source-detail',
  imports: [
    RouterLink,
    StatusPillComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    TechnicalDetailsComponent,
    AgoPipe,
    ExactTimePipe,
  ],
  templateUrl: './news-source-detail.component.html',
  styleUrl: './news-source-detail.component.css',
})
export class NewsSourceDetailComponent {
  private readonly api = inject(StoryApiService);
  private readonly hold = inject(ManagementLoadingHold);
  readonly live = inject(ManagementLiveService);

  /** Publication code from the expanded row. */
  readonly sourceCode = input('');

  readonly healthLabels = SOURCE_HEALTH_LABELS;
  readonly healthTones = SOURCE_HEALTH_TONE;
  readonly leanOptions = Object.keys(LEAN_LABELS) as ManagementLean[];
  readonly runLabels = RUN_STATUS_LABELS;
  readonly runTones = RUN_STATUS_TONE;

  readonly detail = signal<ManagementNewsSourceDetail | null>(null);
  readonly error = signal<unknown>(null);
  readonly missing = signal(false);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
  readonly tab = signal<'overview' | 'collection' | 'rating' | 'articles'>('overview');
  readonly articleQuery = signal('');
  readonly testResult = signal<ManagementSourcePreview | null>(null);
  readonly ratingLean = signal('');
  readonly ratingEvidence = signal('');
  readonly ratingNote = signal('');
  readonly readOnlyTitle = BLOCKED_REASON_LABELS.READ_ONLY;
  readonly readOnly = computed(() => this.live.readOnly() === true);

  private code = '';
  private readonly requests = new Subject<string>();
  private readonly opened = toObservable(this.sourceCode).pipe(
    map((value) => value.trim()),
    filter((value) => value.length > 0),
    distinctUntilChanged(),
  );

  readonly source = computed(() => this.detail()?.source ?? null);

  readonly feeds = computed(() =>
    (this.detail()?.feeds ?? []).map((feed, index) => ({
      label: feedLabel(feed, index),
      approval: feed.approved ? SOURCE_APPROVAL_LABELS.APPROVED : SOURCE_APPROVAL_LABELS.WAITING,
      collecting: feed.enabled ? 'Collecting' : 'Not collecting',
      articles: pluralize(feed.articles, 'article'),
      endpoint: feed.endpoint?.trim() || null,
      reviewed: feed.reviewedAt,
      success: feed.lastSuccessAt,
      failure: feed.lastFailureAt,
    })),
  );

  readonly ratings = computed(() =>
    (this.detail()?.ratings ?? []).map((rating) => ({
      domain: rating.domain?.trim() || 'Website not recorded',
      outlet: rating.outletName?.trim() || null,
      lean: rating.lean ? LEAN_LABELS[rating.lean] : 'Unrated',
      source: rating.leanSource ? LEAN_SOURCE_LABELS[rating.leanSource] : null,
      proposed: rating.proposedLean ? LEAN_LABELS[rating.proposedLean] : null,
    })),
  );

  readonly articles = computed(() => {
    const needle = this.articleQuery().trim().toLowerCase();
    return (this.detail()?.recentArticles ?? [])
      .map((article) => ({
        headline: article.headline?.trim() || 'Untitled article',
        state: article.onWebsite ? 'On the website' : ARTICLE_STATE_LABELS[article.state] ?? 'Not on the website',
        when: article.collectedAt || article.publishedAt,
        url: article.url,
        story: article.storyRef,
      }))
      .filter((article) => !needle || article.headline.toLowerCase().includes(needle));
  });

  readonly runs = computed(() =>
    (this.detail()?.recentRuns ?? []).map((run) => ({
      status: RUN_STATUS_LABELS[run.status] ?? 'Status not recorded',
      tone: RUN_STATUS_TONE[run.status] ?? 'muted',
      started: run.startedAt,
      duration: formatDuration(run.durationMs) ?? 'Still running',
      arrived: run.newArticles != null ? pluralize(run.newArticles, 'new article') : null,
      technical: technicalRun(run),
    })),
  );

  readonly history = computed(() =>
    (this.detail()?.approvalHistory ?? []).map((change, index) => ({
      label: historyLabel(change, index),
      from: change.from,
      to: change.to,
    })),
  );

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap((code) => {
          const started = Date.now();
          const show = this.detail() == null;
          return this.api.managementNewsSource(code).pipe(
            map((detail): Result => ({ ok: true, detail })),
            catchError((error: unknown) => of<Result>({ ok: false, missing: isMissing(error) })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result.ok) {
          this.detail.set(result.detail);
          this.missing.set(false);
          this.error.set(null);
          this.live.markUpdated();
          return;
        }
        if (this.detail()) {
          this.live.markFailed();
          return;
        }
        this.missing.set(result.missing);
        this.error.set(result.missing ? null : true);
      });
    this.opened.pipe(takeUntilDestroyed()).subscribe((code) => {
      this.code = code;
      this.detail.set(null);
      this.missing.set(false);
      this.error.set(null);
      this.requests.next(code);
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe((update) => {
      if (!this.code) {
        return;
      }
      if (update.kind === 'refresh' || update.events.some((event) => event.sourceCode === this.code)) {
        this.requests.next(this.code);
      }
    });
  }

  readonly ratingChanges = computed(() =>
    (this.detail()?.ratingHistory ?? []).map((change) => ({
      lean: change.lean ? LEAN_LABELS[change.lean] : 'Unrated',
      evidenceUrl: change.evidenceUrl,
      note: change.note,
      reviewedAt: change.reviewedAt,
    })),
  );

  websites(): string {
    const sites = (this.source()?.websites ?? []).map((site) => site.trim()).filter((site) => site.length > 0);
    return sites.length > 0 ? sites.join(', ') : 'No website recorded';
  }

  leanLabel(): string {
    const lean = this.source()?.lean;
    return lean ? LEAN_LABELS[lean] : 'Unrated';
  }

  leanOf(lean: ManagementLean): string {
    return LEAN_LABELS[lean];
  }

  approvalLabel(): string {
    const approval = this.source()?.approval;
    return approval ? SOURCE_APPROVAL_LABELS[approval] : 'Approval not recorded';
  }

  frequency(): string {
    const seconds = this.source()?.pollIntervalSeconds;
    if (seconds == null) {
      return 'Platform schedule';
    }
    if (seconds % 86400 === 0) {
      return pluralize(seconds / 86400, 'day');
    }
    if (seconds % 3600 === 0) {
      return pluralize(seconds / 3600, 'hour');
    }
    return pluralize(Math.round(seconds / 60), 'minute');
  }

  when(value: string | null): string {
    return value ? value : 'Not recorded';
  }

  retry(): void {
    if (this.code) {
      this.requests.next(this.code);
    }
  }

  approve(): void {
    if (!this.code || this.saving() || this.readOnly()) {
      return;
    }
    this.saving.set(true);
    this.notice.set(null);
    this.api.approveNewsSource(this.code).subscribe({
      next: (detail) => {
        this.saving.set(false);
        this.detail.set(detail);
        this.live.markUpdated();
        this.live.refresh(false);
      },
      error: () => {
        this.saving.set(false);
        this.notice.set(this.readOnly() ? this.readOnlyTitle : "That news source couldn't be approved.");
      },
    });
  }

  recorded(value: number | null, noun: string): string {
    return value == null ? 'Not recorded' : pluralize(value, noun);
  }

  share(pct: number | null): string | null {
    return formatPct(pct);
  }

  count(value: number): string {
    return formatCount(value);
  }

  testCollection(): void {
    if (!this.code || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.testResult.set(null);
    this.api.testNewsSource(this.code).subscribe({
      next: (result) => {
        this.saving.set(false);
        this.testResult.set(result);
      },
      error: () => {
        this.saving.set(false);
        this.notice.set("The feed couldn't be tested.");
      },
    });
  }

  saveRating(): void {
    if (!this.code || this.saving() || this.readOnly()) {
      return;
    }
    this.saving.set(true);
    this.notice.set(null);
    this.api.rateNewsSource(this.code, {
      name: this.source()?.name ?? '',
      website: this.source()?.websites?.[0] ? `https://${this.source()!.websites[0]}` : '',
      feedUrl: '',
      lean: (this.ratingLean() || null) as ManagementLean | null,
      evidenceUrl: this.ratingEvidence().trim() || null,
      note: this.ratingNote().trim() || null,
      pollIntervalSeconds: this.source()?.pollIntervalSeconds ?? 900,
    }).subscribe({
      next: (detail) => {
        this.saving.set(false);
        this.detail.set(detail);
        this.notice.set(this.ratingLean() ? 'The political rating was saved.' : 'The news source was left unrated.');
        this.live.refresh(false);
      },
      error: () => {
        this.saving.set(false);
        this.notice.set('A political rating needs an https reference, or leave the source unrated.');
      },
    });
  }
}

function historyLabel(change: ManagementApprovalChange, index: number): string {
  const approval = change.approved ? 'Approved' : 'Waiting for approval';
  const collecting = change.enabled ? 'collecting' : 'not collecting';
  return `Version ${index + 1}: ${approval}, ${collecting}`;
}

function technicalRun(run: ManagementCollectionRun): string | null {
  const lines: string[] = [];
  if (run.updated != null) {
    lines.push(`${pluralize(run.updated, 'updated article')}`);
  }
  if (run.unchanged != null) {
    lines.push(`${pluralize(run.unchanged, 'unchanged article')}`);
  }
  if (run.rejected != null) {
    lines.push(`${pluralize(run.rejected, 'rejected article')}`);
  }
  if (run.failureCode?.trim() && !looksLikeCode(run.failureCode.trim())) {
    lines.push(run.failureCode.trim());
  } else if (run.failureCode?.trim()) {
    lines.push('A failure code was recorded.');
  }
  return lines.length > 0 ? lines.join(' · ') : null;
}

function isMissing(error: unknown): boolean {
  return !!error && typeof error === 'object' && 'status' in error && (error as { status: unknown }).status === 404;
}
