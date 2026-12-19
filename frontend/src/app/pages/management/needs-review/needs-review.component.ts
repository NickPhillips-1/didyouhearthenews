import { Component, ElementRef, HostListener, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  ManagementChangePreview,
  ManagementLean,
  ManagementNewsSourceDetail,
  ManagementReviewAnswer,
  ManagementReviewCounts,
  ManagementReviewHistoryItem,
  ManagementReviewHistoryPage,
  ManagementReviewItem,
  ManagementReviewPage,
  ManagementStoryDetail,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { PairReviewComponent } from '../evaluation/pair-review.component';
import { CoverageBarComponent } from '../shared/coverage-bar.component';
import {
  BLOCKED_REASON_LABELS,
  LEAN_LABELS,
  LEAN_SOURCE_LABELS,
  LIVE_STATE_TONE,
  REVIEW_CATEGORY_EXPLANATIONS,
  REVIEW_OUTCOME_LABELS,
} from '../shared/copy';
import { formatCount, joinList } from '../shared/plural';
import {
  AgoPipe,
  EmptyStateComponent,
  ErrorStateComponent,
  ExactTimePipe,
  PageHeaderComponent,
  SkeletonComponent,
  StatusPillComponent,
  TechnicalDetailsComponent,
} from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  INBOX_CATEGORY_LABELS,
  REVIEW_CATEGORIES,
  REVIEW_PRIORITY_LABELS,
  ReviewQuery,
  ReviewShortcut,
  ReviewTab,
  actionLabel,
  answerChangesWebsite,
  countFor,
  historyAnswer,
  historyApiQuery,
  historyCategory,
  historyCorrection,
  historyDecision,
  historyHeadline,
  inboxFiltered,
  itemHeadline,
  mergeReviewItems,
  moveToEnd,
  orderedAnswers,
  previewSentence,
  readReviewQuery,
  reviewApiQuery,
  reviewGuidance,
  reviewShortcut,
  sameHistoryFetch,
  sameInboxFetch,
  scoreLine,
  sideView,
  storedSuggestion,
  whyFlagged,
} from './review-view';

type Result = { ok: true; page: ManagementReviewPage; cursor: string | null; live: boolean } | { ok: false; error: unknown; cursor: string | null };
type HistoryResult = { ok: true; page: ManagementReviewHistoryPage; cursor: string | null } | { ok: false; error: unknown };

type Confirming = ManagementReviewAnswer | 'approve-source' | 'apply-rating' | 'move';

/** Needs review: metrics, one inbox, a daily accuracy check, and completed reviews. */
@Component({
  selector: 'app-mgmt-needs-review',
  imports: [
    RouterLink,
    PageHeaderComponent,
    SkeletonComponent,
    StatusPillComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    TechnicalDetailsComponent,
    AgoPipe,
    ExactTimePipe,
    PairReviewComponent,
    CoverageBarComponent,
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
  private readonly hold = inject(ManagementLoadingHold);
  readonly liveTone = computed(() => LIVE_STATE_TONE[this.live.state()]);

  readonly query = signal<ReviewQuery>(readReviewQuery(this.route.snapshot.queryParamMap));
  readonly items = signal<ManagementReviewItem[] | null>(null);
  readonly history = signal<ManagementReviewHistoryItem[] | null>(null);
  readonly counts = signal<ManagementReviewCounts | null>(null);
  readonly cursor = signal<string | null>(null);
  readonly historyCursor = signal<string | null>(null);
  readonly error = signal<unknown>(null);
  readonly historyError = signal<unknown>(null);
  readonly actionError = signal<unknown>(null);
  readonly loading = signal(false);
  readonly replacing = signal(false);
  readonly historyLoading = signal(false);
  readonly historyReplacing = signal(false);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
  readonly arrival = signal<string | null>(null);
  readonly currentId = signal<string | null>(null);
  readonly panelOpen = signal(false);
  /** True once the drawer has finished sliding in. False while it is off-screen or sliding out. */
  readonly panelReady = signal(false);
  readonly dailySeen = signal(false);
  readonly confirming = signal<Confirming | null>(null);
  readonly story = signal<ManagementStoryDetail | null>(null);
  readonly otherStory = signal<ManagementStoryDetail | null>(null);
  readonly source = signal<ManagementNewsSourceDetail | null>(null);
  readonly moveTarget = signal('');
  readonly movePreview = signal<ManagementChangePreview | null>(null);
  readonly filtersOpen = signal(false);

  readonly categoryLabels = INBOX_CATEGORY_LABELS;
  readonly categoryOptions: readonly { value: string; label: string }[] = [
    { value: '', label: 'All' },
    ...REVIEW_CATEGORIES.map((category) => ({ value: category, label: INBOX_CATEGORY_LABELS[category] })),
  ];
  readonly priorityOptions: readonly { value: string; label: string }[] = [
    { value: '', label: 'All' },
    { value: 'HIGH', label: 'High' },
    { value: 'MEDIUM', label: 'Medium' },
    { value: 'LOW', label: 'Low' },
  ];
  readonly statusOptions: readonly { value: string; label: string }[] = [
    { value: '', label: 'All' },
    { value: 'new', label: 'Not answered' },
    { value: 'answered', label: 'Answered before' },
  ];
  readonly priorityLabels = REVIEW_PRIORITY_LABELS;
  readonly leanLabels = LEAN_LABELS;
  readonly leanSourceLabels = LEAN_SOURCE_LABELS;
  readonly loadFailed = "Needs review couldn't load.";
  readonly historyFailed = "Completed reviews couldn't load.";

  private started = false;
  private panelTimer = 0;
  private loaded = false;
  private replacedIds = new Set<string>();
  private focusTarget: 'row' | 'panel' | null = null;
  private readonly requests = new Subject<{ cursor: string | null; live: boolean }>();
  private readonly historyRequests = new Subject<{ cursor: string | null }>();

  readonly metrics = computed(() => {
    const counts = this.counts();
    const query = this.query();
    const high = counts?.highPriority ?? 0;
    const waiting = counts?.total ?? null;
    return [
      {
        id: 'waiting',
        label: 'Waiting for review',
        value: counts ? formatCount(counts.total) : null,
        hint: waiting == null ? null : waiting > 0 ? 'Waiting for you' : 'None waiting',
        tone: waiting != null && waiting > 0 ? 'bad' : null,
        selected: query.tab === 'inbox' && !inboxFiltered(query),
      },
      {
        id: 'high',
        label: 'High priority',
        value: counts ? formatCount(high) : null,
        hint: null,
        tone: high > 0 ? 'bad' : null,
        selected: query.tab === 'inbox' && query.priority === 'HIGH' && query.category === 'all',
      },
      {
        id: 'reviewed',
        label: 'Reviewed today',
        value: counts ? formatCount(counts.reviewedToday) : null,
        hint: null,
        tone: null,
        selected: query.tab === 'completed' && query.scope === 'today' && !query.corrections,
      },
      {
        id: 'corrections',
        label: 'Corrections made today',
        value: counts ? formatCount(counts.correctionsToday) : null,
        hint: null,
        tone: null,
        selected: query.tab === 'completed' && query.scope === 'today' && query.corrections,
      },
    ];
  });

  readonly current = computed(() => {
    const items = this.items() ?? [];
    const id = this.currentId();
    return items.find((item) => item.id === id) ?? null;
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
        label: actionLabel(item.category, answer),
        blocked,
        title: blocked ? BLOCKED_REASON_LABELS.READ_ONLY : null,
        destructive: answerChangesWebsite(item.category, answer),
      };
    });
    const shared = item.sharedTerms.map((term) => term.trim()).filter((term) => term.length > 0);
    const scores = [scoreLine('Subject match score', item.objectScore), scoreLine('Word overlap score', item.similarity)].filter(
      (line): line is string => !!line,
    );
    const suggestion = storedSuggestion(this.story(), item.left.articleId) ?? storedSuggestion(this.otherStory(), item.left.articleId);
    return {
      item,
      left: sideView(item.left),
      right: item.right ? sideView(item.right) : null,
      why: whyFlagged(item),
      about: REVIEW_CATEGORY_EXPLANATIONS[item.category],
      guidance: reviewGuidance(item.category),
      answers,
      readOnly: readOnly && answers.some((answer) => answer.blocked),
      shared: shared.length > 0 ? `In common: ${joinList(shared)}` : null,
      scores,
      suggestion,
      summary: this.story()?.publicStory?.summary?.trim() || this.otherStory()?.publicStory?.summary?.trim() || null,
      priority: REVIEW_PRIORITY_LABELS[item.priority],
      sourceLink: item.sourceCode ? ['/management/news-sources', item.sourceCode] : null,
    };
  });

  readonly filtered = computed(() => inboxFiltered(this.query()));

  readonly historyRows = computed(() =>
    (this.history() ?? []).map((item) => ({
      item,
      category: historyCategory(item),
      headline: historyHeadline(item),
      decision: historyDecision(item.originalDecision),
      answer: historyAnswer(item.answer),
      correction: historyCorrection(item),
      version: item.algorithmVersion?.trim() || 'Not recorded',
      openable: !!item.reviewItem && (this.items() ?? []).some((candidate) => candidate.id === item.reviewItem),
    })),
  );

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ cursor, live }) => {
          const started = Date.now();
          const show = !cursor && (this.items() == null || this.replacing());
          return this.api.managementReviewItems(reviewApiQuery(this.query(), cursor)).pipe(
            map((page): Result => ({ ok: true, page, cursor, live })),
            catchError((error: unknown) => of<Result>({ ok: false, error, cursor })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.historyRequests
      .pipe(
        tap(() => this.historyLoading.set(true)),
        switchMap(({ cursor }) => {
          const started = Date.now();
          const show = !cursor && (this.history() == null || this.historyReplacing());
          return this.api.managementReviewHistory(historyApiQuery(this.query(), cursor)).pipe(
            map((page): HistoryResult => ({ ok: true, page, cursor })),
            catchError((error: unknown) => of<HistoryResult>({ ok: false, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receiveHistory(result));
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => {
      if (this.saving()) {
        return;
      }
      this.requests.next({ cursor: null, live: true });
      if (this.query().tab === 'completed') {
        this.historyRequests.next({ cursor: null });
      }
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    this.requests.next({ cursor: null, live: false });
  }

  loadHistory(): void {
    this.historyRequests.next({ cursor: null });
  }

  loadMore(): void {
    const cursor = this.cursor();
    if (cursor && !this.loading()) {
      this.requests.next({ cursor, live: false });
    }
  }

  loadMoreHistory(): void {
    const cursor = this.historyCursor();
    if (cursor && !this.historyLoading()) {
      this.historyRequests.next({ cursor });
    }
  }

  selectTab(tab: ReviewTab): void {
    this.navigate({
      tab: tab === 'inbox' ? null : tab,
      category: tab === 'daily' || this.query().category === 'all' ? null : this.query().category,
    });
  }

  selectMetric(id: string): void {
    if (id === 'waiting') {
      this.navigate({ tab: null, category: null, priority: null, status: null, from: null, to: null, q: null, scope: null, corrections: null, item: null });
      return;
    }
    if (id === 'high') {
      this.navigate({ tab: null, category: null, priority: 'HIGH', status: null, from: null, to: null, q: null, scope: null, corrections: null, item: null });
      return;
    }
    if (id === 'reviewed') {
      this.navigate({ tab: 'completed', category: null, priority: null, scope: 'today', corrections: null, item: null });
      return;
    }
    this.navigate({ tab: 'completed', category: null, priority: null, scope: 'today', corrections: '1', item: null });
  }

  filterValue(kind: 'category' | 'priority' | 'status'): string {
    const value = this.query()[kind];
    return value === 'all' ? '' : value;
  }

  fieldValue(event: Event): string {
    return (event.target as HTMLSelectElement).value;
  }

  priorityTone(priority: string): 'bad' | 'info' | 'muted' {
    if (priority === 'HIGH') {
      return 'bad';
    }
    if (priority === 'MEDIUM') {
      return 'info';
    }
    return 'muted';
  }

  setCategory(value: string): void {
    this.navigate({ category: value || null, item: null });
  }

  setPriority(value: string): void {
    this.navigate({ priority: value || null, item: null });
  }

  setStatus(value: string): void {
    this.navigate({ status: value || null, item: null });
  }

  setDate(which: 'from' | 'to', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ [which]: value || null, item: null });
  }

  setSearch(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.navigate({ q: value || null, item: null });
  }

  clearFilters(): void {
    this.navigate({ category: null, priority: null, status: null, from: null, to: null, q: null, scope: null, corrections: null, item: null });
  }

  open(id: string): void {
    this.currentId.set(id);
    this.resetPanel();
    this.presentPanel();
    this.loadContext();
    this.focusTarget = 'panel';
    this.focus();
  }

  closePanel(): void {
    if (!this.panelOpen()) {
      return;
    }
    this.confirming.set(null);
    this.focusTarget = 'row';
    this.focus();
    if (!this.panelReady() || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      this.panelOpen.set(false);
      this.panelReady.set(false);
      return;
    }
    this.panelReady.set(false);
    window.clearTimeout(this.panelTimer);
    this.panelTimer = window.setTimeout(() => this.finishPanelClose(), 520);
  }

  onPanelTransition(event: TransitionEvent): void {
    if (event.target !== event.currentTarget || event.propertyName !== 'transform' || this.panelReady()) {
      return;
    }
    window.clearTimeout(this.panelTimer);
    this.finishPanelClose();
  }

  answer(answer: ManagementReviewAnswer, confirmed = false): void {
    const item = this.current();
    const choice = this.view()?.answers.find((entry) => entry.answer === answer);
    if (!item || !choice || choice.blocked || this.saving()) {
      return;
    }
    if (!confirmed && choice.destructive) {
      this.confirming.set(answer);
      this.panelOpen.set(true);
      return;
    }
    this.confirming.set(null);
    this.saving.set(true);
    this.notice.set(null);
    this.actionError.set(null);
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
        this.removeCurrent();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.actionError.set(error);
      },
    });
  }

  confirm(): void {
    const pending = this.confirming();
    if (!pending || this.saving()) {
      return;
    }
    if (pending === 'approve-source') {
      this.commitApprove();
      return;
    }
    if (pending === 'apply-rating') {
      this.commitRating();
      return;
    }
    if (pending === 'move') {
      this.commitMove();
      return;
    }
    this.answer(pending, true);
  }

  cancelConfirm(): void {
    this.confirming.set(null);
  }

  askApprove(): void {
    if (this.live.readOnly() || this.saving()) {
      return;
    }
    this.confirming.set('approve-source');
    this.presentPanel();
  }

  askRating(): void {
    if (this.live.readOnly() || this.saving() || !this.ratingChoice()) {
      return;
    }
    this.confirming.set('apply-rating');
    this.presentPanel();
  }

  askMove(): void {
    const item = this.current();
    const target = this.moveTarget().trim();
    if (!item?.left.articleId || !item.right?.storyRef || !target || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.actionError.set(null);
    this.api.managementPreviewChange({
      kind: 'MOVE_ARTICLE',
      storyRef: item.right.storyRef,
      articleId: item.left.articleId,
      targetStoryRef: target,
      articleIds: [],
      headline: null,
      reason: 'Needs review',
      origin: 'NEEDS_REVIEW',
    }).subscribe({
      next: (preview) => {
        this.saving.set(false);
        this.movePreview.set(preview);
        if (preview.allowed) {
          this.confirming.set('move');
        }
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.actionError.set(error);
      },
    });
  }

  reviewLater(): void {
    const item = this.current();
    const items = this.items();
    if (!item || !items || this.saving()) {
      return;
    }
    const moved = moveToEnd(items, item.id);
    this.items.set(moved.items);
    this.currentId.set(moved.nextId);
    this.notice.set('Skipped. Nothing was saved.');
    this.arrival.set(null);
    this.resetPanel();
    this.loadContext();
    this.focusTarget = this.panelOpen() ? 'panel' : 'row';
    this.focus();
  }

  move(step: -1 | 1): void {
    const items = this.items() ?? [];
    if (items.length === 0) {
      return;
    }
    const item = this.current();
    const index = item ? items.findIndex((entry) => entry.id === item.id) : -1;
    const next = items[(index + step + items.length) % items.length];
    this.currentId.set(next.id);
    this.resetPanel();
    if (this.panelOpen()) {
      this.loadContext();
    }
    this.focusTarget = this.panelOpen() ? 'panel' : 'row';
    this.focus();
  }

  reopen(row: { item: ManagementReviewHistoryItem; openable: boolean }): void {
    if (row.openable && row.item.reviewItem) {
      this.navigate({ tab: null, item: row.item.reviewItem });
      this.open(row.item.reviewItem);
      return;
    }
    this.currentId.set(null);
    this.presentPanel();
    this.notice.set(row.item.reversedAt ? 'This decision was reversed. The earlier row is unchanged.' : 'This decision is saved. A new decision is a new row.');
  }

  headline(item: ManagementReviewItem): string {
    return itemHeadline(item);
  }

  panelQuestion(category: ManagementReviewItem['category']): string {
    switch (category) {
      case 'POSSIBLE_DUPLICATES':
        return 'Do these stories cover the same event?';
      case 'MAY_BELONG_TOGETHER':
        return 'Do these belong in the same story?';
      case 'MAY_BE_WRONG':
        return 'Does this article belong in this story?';
      case 'WAITING_FOR_APPROVAL':
        return 'Should this news source be approved?';
      case 'NEEDS_RATING':
        return 'What label should this news source use?';
    }
  }

  sideLabel(leftKind: string, rightKind: string | null, which: 'left' | 'right'): string {
    if (rightKind && leftKind === 'Story' && rightKind === 'Story') {
      return which === 'left' ? 'Story A' : 'Story B';
    }
    return which === 'left' ? leftKind : rightKind ?? '';
  }

  onMoveTarget(event: Event): void {
    this.moveTarget.set((event.target as HTMLInputElement).value);
  }

  ratingChoice(): { domain: string; lean: ManagementLean; label: string } | null {
    const rating = this.source()?.ratings.find((entry) => entry.outletName && entry.proposedLean);
    if (!rating?.proposedLean) {
      return null;
    }
    return { domain: rating.domain, lean: rating.proposedLean, label: LEAN_LABELS[rating.proposedLean] };
  }

  previewText(): string | null {
    return previewSentence(this.movePreview());
  }

  @HostListener('document:keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    if (this.query().tab !== 'inbox' || this.saving()) {
      return;
    }
    const target = event.target;
    if (target instanceof Element && target.closest('input, textarea, select, [contenteditable="true"]')) {
      return;
    }
    const item = this.current() ?? this.items()?.[0] ?? null;
    if (!item) {
      return;
    }
    if (!this.current()) {
      this.currentId.set(item.id);
    }
    const shortcut = reviewShortcut(event.key, item.answers);
    if (!shortcut) {
      return;
    }
    event.preventDefault();
    this.applyShortcut(shortcut);
  }

  private applyShortcut(shortcut: ReviewShortcut): void {
    if (this.confirming()) {
      if (shortcut === 'close') {
        this.cancelConfirm();
        return;
      }
      if (shortcut === 'open' || shortcut === this.confirming()) {
        this.confirm();
      }
      return;
    }
    if (shortcut === 'close') {
      if (this.panelOpen()) {
        this.closePanel();
      }
      return;
    }
    if (shortcut === 'open') {
      const item = this.current();
      if (item) {
        this.open(item.id);
      }
      return;
    }
    if (shortcut === 'later') {
      this.reviewLater();
      return;
    }
    if (shortcut === 'next') {
      this.move(1);
      return;
    }
    if (shortcut === 'prev') {
      this.move(-1);
      return;
    }
    this.answer(shortcut);
  }

  private onParams(params: ParamMap): void {
    const query = readReviewQuery(params);
    const previous = this.query();
    const inboxChanged = !sameInboxFetch(previous, query);
    const historyChanged = !sameHistoryFetch(previous, query);
    this.query.set(query);
    if (query.tab === 'daily') {
      this.dailySeen.set(true);
    }
    if (query.item && query.item !== this.currentId()) {
      this.currentId.set(query.item);
      this.presentPanel();
      this.loadContext();
    }
    if (!this.started || inboxChanged) {
      if (this.started && inboxChanged) {
        this.replacing.set(true);
      }
      this.started = true;
      this.notice.set(null);
      this.load();
    }
    if (query.tab === 'completed' && (!this.history() || historyChanged)) {
      if (historyChanged && this.history()) {
        this.historyReplacing.set(true);
      }
      this.loadHistory();
    }
  }

  private receive(result: Result): void {
    const replacing = this.replacing();
    this.loading.set(false);
    if (!result.cursor) {
      this.replacing.set(false);
    }
    if (!result.ok) {
      if (this.items() && !replacing) {
        this.live.markFailed();
        return;
      }
      this.error.set(result.error);
      return;
    }
    this.error.set(null);
    const fresh = result.page.items ?? [];
    const shown = this.items();
    if (result.cursor) {
      this.items.update((current) => mergeReviewItems(current ?? [], fresh, new Set()));
      this.cursor.set(result.page.nextCursor);
    } else if (result.live && shown) {
      const before = new Set(shown.map((item) => item.id));
      const merged = mergeReviewItems(shown, fresh, this.replacedIds);
      this.items.set(merged);
      this.replacedIds = new Set(fresh.map((item) => item.id));
      this.cursor.set(result.page.nextCursor);
      if (this.loaded && fresh.some((item) => !before.has(item.id))) {
        this.arrival.set('New items are waiting.');
      }
    } else {
      this.items.set(fresh);
      this.replacedIds = new Set(fresh.map((item) => item.id));
      this.cursor.set(result.page.nextCursor);
    }
    this.counts.set(result.page.counts);
    const items = this.items() ?? [];
    this.loaded = true;
    if (this.currentId() == null || !items.some((item) => item.id === this.currentId())) {
      this.currentId.set(items[0]?.id ?? null);
      if (this.currentId() == null) {
        this.closePanel();
      } else if (this.panelOpen()) {
        this.loadContext();
      }
    }
    this.live.markUpdated();
    if (this.focusTarget) {
      this.focus();
    }
  }

  private receiveHistory(result: HistoryResult): void {
    this.historyLoading.set(false);
    if (!result.ok || !result.cursor) {
      this.historyReplacing.set(false);
    }
    if (!result.ok) {
      if (this.history()) {
        this.live.markFailed();
        return;
      }
      this.historyError.set(result.error);
      return;
    }
    const fresh = result.page.items ?? [];
    if (result.cursor) {
      this.history.update((current) => [...(current ?? []), ...fresh]);
    } else {
      this.history.set(fresh);
    }
    this.historyCursor.set(result.page.nextCursor);
    this.historyError.set(null);
  }

  private removeCurrent(): void {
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
    this.arrival.set(null);
    this.resetPanel();
    if (!next) {
      this.closePanel();
    } else if (this.panelOpen()) {
      this.loadContext();
    }
    this.focusTarget = this.panelOpen() ? 'panel' : 'row';
    this.focus();
  }

  private commitApprove(): void {
    const code = this.current()?.sourceCode;
    if (!code) {
      return;
    }
    this.saving.set(true);
    this.confirming.set(null);
    this.api.approveNewsSource(code).subscribe({
      next: () => {
        this.saving.set(false);
        this.notice.set('Saved. The news source is approved.');
        this.removeCurrent();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.actionError.set(error);
      },
    });
  }

  private commitRating(): void {
    const choice = this.ratingChoice();
    if (!choice) {
      return;
    }
    this.saving.set(true);
    this.confirming.set(null);
    this.api.managementApply({
      action: 'OUTLET_BIAS',
      reason: 'Needs review',
      domain: choice.domain,
      bias: choice.lean,
    }).subscribe({
      next: () => {
        this.saving.set(false);
        this.notice.set('Saved. The demo catalog label was updated.');
        this.removeCurrent();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.actionError.set(error);
      },
    });
  }

  private commitMove(): void {
    const item = this.current();
    const target = this.moveTarget().trim();
    const preview = this.movePreview();
    if (!item?.left.articleId || !item.right?.storyRef || !target || !preview?.allowed) {
      return;
    }
    this.saving.set(true);
    this.confirming.set(null);
    this.api.managementApplyChange({
      kind: 'MOVE_ARTICLE',
      storyRef: item.right.storyRef,
      articleId: item.left.articleId,
      targetStoryRef: target,
      articleIds: [],
      headline: null,
      reason: 'Needs review',
      origin: 'NEEDS_REVIEW',
    }).subscribe({
      next: () => {
        this.saving.set(false);
        this.notice.set('Saved. The article was moved.');
        this.removeCurrent();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.actionError.set(error);
      },
    });
  }

  storyDetail(ref: string | null): ManagementStoryDetail | null {
    if (!ref) {
      return null;
    }
    if (this.story()?.story.ref === ref) {
      return this.story();
    }
    if (this.otherStory()?.story.ref === ref) {
      return this.otherStory();
    }
    return null;
  }

  private loadContext(): void {
    const item = this.current();
    this.story.set(null);
    this.otherStory.set(null);
    this.source.set(null);
    if (!item || !this.panelOpen()) {
      return;
    }
    const right = item.right?.storyRef;
    const left = item.left.storyRef;
    if (right) {
      this.api.managementStory(right).subscribe({
        next: (detail) => {
          if (this.current()?.id === item.id) {
            this.story.set(detail);
          }
        },
        error: () => undefined,
      });
    }
    if (left && left !== right) {
      this.api.managementStory(left).subscribe({
        next: (detail) => {
          if (this.current()?.id === item.id) {
            this.otherStory.set(detail);
          }
        },
        error: () => undefined,
      });
    }
    if (item.sourceCode && (item.category === 'WAITING_FOR_APPROVAL' || item.category === 'NEEDS_RATING')) {
      this.api.managementNewsSource(item.sourceCode).subscribe({
        next: (detail) => {
          if (this.current()?.id === item.id) {
            this.source.set(detail);
          }
        },
        error: () => undefined,
      });
    }
  }

  private resetPanel(): void {
    this.confirming.set(null);
    this.movePreview.set(null);
    this.moveTarget.set('');
    this.actionError.set(null);
  }

  /** Slides the drawer in. A second open while it is already showing keeps it in place. */
  private presentPanel(): void {
    window.clearTimeout(this.panelTimer);
    const wasReady = this.panelReady();
    this.panelOpen.set(true);
    if (wasReady) {
      return;
    }
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      this.panelReady.set(true);
      return;
    }
    afterNextRender(
      () => {
        requestAnimationFrame(() => {
          requestAnimationFrame(() => {
            if (this.panelOpen() && !this.panelReady()) {
              this.panelReady.set(true);
            }
          });
        });
      },
      { injector: this.injector },
    );
  }

  private finishPanelClose(): void {
    if (this.panelReady()) {
      return;
    }
    this.panelOpen.set(false);
  }

  private focus(): void {
    const target = this.focusTarget;
    this.focusTarget = null;
    if (!target) {
      return;
    }
    afterNextRender(
      () => {
        const selector = target === 'panel' ? '#nr-panel-title' : '#nr-current';
        this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus();
      },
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
