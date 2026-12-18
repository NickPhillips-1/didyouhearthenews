import { Component, ElementRef, HostListener, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import { ManagementReviewAnswer, ManagementReviewCounts, ManagementReviewItem, ManagementReviewPage } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { PairReviewComponent } from '../evaluation/pair-review.component';
import {
  BLOCKED_REASON_LABELS,
  REVIEW_ANSWER_LABELS,
  REVIEW_CATEGORY_EXPLANATIONS,
  REVIEW_LATER,
  REVIEW_OUTCOME_LABELS,
  REVIEW_REASON_LABELS,
} from '../shared/copy';
import { formatCount, joinList } from '../shared/plural';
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
  ReviewFilter,
  ReviewQuery,
  answerChangesWebsite,
  countFor,
  filterLabel,
  mergeReviewItems,
  moveToEnd,
  orderedAnswers,
  progressLabel,
  readReviewQuery,
  reviewApiQuery,
  reviewGuidance,
  reviewShortcut,
  scoreLine,
  sideView,
} from './review-view';

type Result = { ok: true; page: ManagementReviewPage; cursor: string | null } | { ok: false; error: unknown; cursor: string | null };

/** Needs review: one item at a time, in a stable order, with today's accuracy pairs on their own tab. */
@Component({
  selector: 'app-mgmt-needs-review',
  imports: [
    RouterLink,
    PageHeaderComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    TechnicalDetailsComponent,
    AgoPipe,
    ExactTimePipe,
    PairReviewComponent,
  ],
  templateUrl: './needs-review.component.html',
  styleUrl: './needs-review.component.css',
})
export class NeedsReviewComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly live = inject(ManagementLiveService);

  readonly query = signal<ReviewQuery>({ category: 'all' });
  readonly items = signal<ManagementReviewItem[] | null>(null);
  readonly counts = signal<ManagementReviewCounts | null>(null);
  readonly cursor = signal<string | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
  readonly currentId = signal<string | null>(null);
  readonly done = signal(0);

  readonly labels = REVIEW_ANSWER_LABELS;
  readonly later = REVIEW_LATER;
  readonly loadFailed = "Needs review couldn't load.";

  private started = false;
  private replacedIds = new Set<string>();
  private focusCurrent = false;
  private readonly requests = new Subject<{ cursor: string | null }>();

  readonly filters = computed(() => {
    const counts = this.counts();
    const active = this.query().category;
    const order: ReviewFilter[] = ['all', 'MAY_BELONG_TOGETHER', 'MAY_BE_WRONG', 'POSSIBLE_DUPLICATES', 'WAITING_FOR_APPROVAL', 'NEEDS_RATING', 'daily'];
    return order.map((category) => {
      const count = counts ? countFor(counts, category) : null;
      return {
        category,
        label: filterLabel(category),
        count: count != null && count > 0 ? formatCount(count) : null,
        selected: category === active,
      };
    });
  });

  readonly current = computed(() => {
    const items = this.items() ?? [];
    const id = this.currentId();
    return items.find((item) => item.id === id) ?? items[0] ?? null;
  });

  readonly progress = computed(() => {
    const counts = this.counts();
    const category = this.query().category;
    if (!counts || category === 'daily') {
      return null;
    }
    const remaining = countFor(counts, category) ?? 0;
    return progressLabel(this.done(), remaining);
  });

  readonly view = computed(() => {
    const item = this.current();
    if (!item) {
      return null;
    }
    const readOnly = this.live.readOnly() === true;
    const answers = orderedAnswers(item.answers).map((answer) => {
      const blocked = readOnly && answerChangesWebsite(item.category, answer);
      return {
        answer,
        label: REVIEW_ANSWER_LABELS[answer],
        blocked,
        title: blocked ? BLOCKED_REASON_LABELS.READ_ONLY : null,
      };
    });
    const shared = item.sharedTerms.map((term) => term.trim()).filter((term) => term.length > 0);
    const scores = [scoreLine('Subject match score', item.objectScore), scoreLine('Word overlap score', item.similarity)].filter(
      (line): line is string => !!line,
    );
    return {
      item,
      left: sideView(item.left),
      right: item.right ? sideView(item.right) : null,
      why: REVIEW_REASON_LABELS[item.reasonCode] ?? 'It was flagged for a person to check.',
      about: REVIEW_CATEGORY_EXPLANATIONS[item.category],
      guidance: reviewGuidance(item.category),
      answers,
      readOnly: readOnly && answers.some((answer) => answer.blocked),
      shared: shared.length > 0 ? `In common: ${joinList(shared)}` : null,
      scores,
      previous: item.previousAnswer ? `Last time you answered “${REVIEW_ANSWER_LABELS[item.previousAnswer]}”.` : null,
      sourceLink: item.sourceCode ? ['/management/news-sources', item.sourceCode] : null,
    };
  });

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ cursor }) =>
          this.api.managementReviewItems(reviewApiQuery(this.query(), cursor)).pipe(
            map((page): Result => ({ ok: true, page, cursor })),
            catchError((error: unknown) => of<Result>({ ok: false, error, cursor })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => {
      if (this.query().category !== 'daily') {
        this.requests.next({ cursor: null });
      }
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    this.requests.next({ cursor: null });
  }

  loadMore(): void {
    const cursor = this.cursor();
    if (cursor) {
      this.requests.next({ cursor });
    }
  }

  select(category: ReviewFilter): void {
    this.navigate({ category: category === 'all' ? null : category });
  }

  answer(answer: ManagementReviewAnswer): void {
    const item = this.current();
    const choice = this.view()?.answers.find((entry) => entry.answer === answer);
    if (!item || !choice || choice.blocked || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.notice.set(null);
    this.api.managementAnswerReview(item.id, { answer, note: null }).subscribe({
      next: (result) => {
        this.saving.set(false);
        this.notice.set(REVIEW_OUTCOME_LABELS[result.outcome] ?? 'Saved.');
        if (result.counts) {
          this.counts.set(result.counts);
        }
        if (result.outcome === 'BLOCKED_READ_ONLY') {
          return;
        }
        this.removeCurrent(result.outcome === 'APPLIED' || result.outcome === 'RECORDED');
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.error.set(error);
      },
    });
  }

  reviewLater(): void {
    const item = this.current();
    const items = this.items();
    if (!item || !items) {
      return;
    }
    const moved = moveToEnd(items, item.id);
    this.items.set(moved.items);
    this.currentId.set(moved.nextId);
    this.notice.set('Moved to the end of this pass. Nothing was saved.');
    this.focusCurrentItem();
  }

  move(step: -1 | 1): void {
    const items = this.items() ?? [];
    const item = this.current();
    if (!item || items.length < 2) {
      return;
    }
    const index = items.findIndex((entry) => entry.id === item.id);
    const next = items[(index + step + items.length) % items.length];
    this.currentId.set(next.id);
    this.focusCurrentItem();
  }

  @HostListener('document:keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    if (this.query().category === 'daily' || this.saving()) {
      return;
    }
    const target = event.target;
    if (target instanceof Element && target.closest('input, textarea, select, [contenteditable="true"]')) {
      return;
    }
    const item = this.current();
    if (!item) {
      return;
    }
    const shortcut = reviewShortcut(event.key, item.answers);
    if (!shortcut) {
      return;
    }
    event.preventDefault();
    if (shortcut === 'later') {
      this.reviewLater();
    } else if (shortcut === 'next') {
      this.move(1);
    } else if (shortcut === 'prev') {
      this.move(-1);
    } else {
      this.answer(shortcut);
    }
  }

  private onParams(params: ParamMap): void {
    const query = readReviewQuery(params);
    const changed = query.category !== this.query().category;
    this.query.set(query);
    if (!this.started || changed) {
      this.started = true;
      this.done.set(0);
      this.notice.set(null);
      this.currentId.set(null);
      this.items.set(null);
      this.replacedIds = new Set();
      if (query.category === 'daily') {
        this.requests.next({ cursor: null });
      } else {
        this.load();
      }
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
    const fresh = result.page.items ?? [];
    if (result.cursor) {
      this.items.update((shown) => mergeReviewItems(shown ?? [], fresh, new Set()));
    } else if (this.query().category === 'daily') {
      this.counts.set(result.page.counts);
    } else {
      const shown = this.items();
      this.items.set(shown ? mergeReviewItems(shown, fresh, this.replacedIds) : fresh);
      this.replacedIds = new Set(fresh.map((item) => item.id));
      this.counts.set(result.page.counts);
      this.cursor.set(result.page.nextCursor);
    }
    if (result.cursor) {
      this.cursor.set(result.page.nextCursor);
    }
    const items = this.items() ?? [];
    if (this.currentId() == null || !items.some((item) => item.id === this.currentId())) {
      this.currentId.set(items[0]?.id ?? null);
    }
    this.error.set(null);
    this.live.markUpdated();
    if (this.focusCurrent) {
      this.focusCurrent = false;
      this.focusCurrentItem();
    }
  }

  private removeCurrent(countIt: boolean): void {
    const item = this.current();
    const items = this.items() ?? [];
    if (!item) {
      return;
    }
    const index = items.findIndex((entry) => entry.id === item.id);
    const next = items[index + 1] ?? items[index - 1] ?? null;
    this.items.set(items.filter((entry) => entry.id !== item.id));
    this.replacedIds.delete(item.id);
    this.currentId.set(next?.id ?? null);
    if (countIt) {
      this.done.update((value) => value + 1);
    }
    this.focusCurrent = true;
    this.focusCurrentItem();
  }

  private focusCurrentItem(): void {
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#nr-current')?.focus(),
      { injector: this.injector },
    );
  }

  private navigate(params: Params): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
    });
  }
}
