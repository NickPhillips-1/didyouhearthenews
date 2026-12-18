import { Component, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, catchError, distinctUntilChanged, filter, map, of, switchMap, tap } from 'rxjs';
import { ManagementApprovalChange, ManagementCollectionRun, ManagementFeed, ManagementLean, ManagementNewsSourceDetail } from '../../../models';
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
import { formatDuration } from '../shared/format';
import { pluralize } from '../shared/plural';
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
  readonly live = inject(ManagementLiveService);

  /** Publication code from the expanded row. */
  readonly sourceCode = input('');

  readonly healthLabels = SOURCE_HEALTH_LABELS;
  readonly healthTones = SOURCE_HEALTH_TONE;
  readonly runLabels = RUN_STATUS_LABELS;
  readonly runTones = RUN_STATUS_TONE;

  readonly detail = signal<ManagementNewsSourceDetail | null>(null);
  readonly error = signal<unknown>(null);
  readonly missing = signal(false);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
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

  readonly articles = computed(() =>
    (this.detail()?.recentArticles ?? []).map((article) => ({
      headline: article.headline?.trim() || 'Untitled article',
      state: ARTICLE_STATE_LABELS[article.state] ?? 'Status not recorded',
      when: article.publishedAt || article.collectedAt,
      url: article.url,
    })),
  );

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
        switchMap((code) =>
          this.api.managementNewsSource(code).pipe(
            map((detail): Result => ({ ok: true, detail })),
            catchError((error: unknown) => of<Result>({ ok: false, missing: isMissing(error) })),
          ),
        ),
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

  leanOf(lean: ManagementLean): string {
    return LEAN_LABELS[lean];
  }

  failures(count: number): string {
    return `${pluralize(count, 'failed collection')} in the last 24 hours`;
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
