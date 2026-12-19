import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap } from 'rxjs';
import { defaultArticle, spectrumOrder } from '../../../bias-axis';
import { BiasBarComponent } from '../../../bias-bar/bias-bar.component';
import { BiasDistributionComponent } from '../../../bias-distribution/bias-distribution.component';
import {
  ManagementArticleState,
  ManagementChange,
  ManagementChangeKind,
  ManagementChangeRequest,
  ManagementChangeResult,
  ManagementStoryArticle,
  ManagementStoryDetail,
  ManagementStoryRow,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { StoryArticleTrackComponent } from '../../../story-article-track/story-article-track.component';
import {
  ARTICLE_STATE_LABELS,
  ARTICLE_STATE_TONE,
  BLOCKED_REASON_LABELS,
  CHANGE_HISTORY_LABELS,
  DECISION_LABELS,
  GROUPING_REASON_LABELS,
  LEAN_SOURCE_LABELS,
  REVIEW_REASON_LABELS,
  STORY_ORIGIN_LABELS,
  STORY_STATUS_LABELS,
  STORY_STATUS_TONE,
  SUGGESTION_LABELS,
  Tone,
  leanLabel,
  valueLabel,
} from '../shared/copy';
import { CoverageBarComponent, CoverageMode } from '../shared/coverage-bar.component';
import { errorStatus, exactTime, shortDate } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';
import { AgoPipe, ErrorStateComponent, ExactTimePipe, SkeletonComponent, StatusPillComponent } from '../shared/ui';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import { ChangeDialogComponent } from './change-dialog.component';
import { APPLIED_MESSAGE, UNDONE_MESSAGE, changeErrorSentence, changeRequest } from './story-change';
import { StoryDevelopmentComponent } from './story-development.component';
import { StoryEvidenceComponent } from './story-evidence.component';
import { StoryLinkDirective, narrowStoriesLayout } from './story-link.directive';
import { StoryPickerComponent } from './story-picker.component';
import { reviewOf } from './stories-query';

type Loaded = { ok: true; ref: string; value: ManagementStoryDetail } | { ok: false; ref: string; error: unknown };

/** Membership states that recorded corrections carry as previous and updated values. */
const MEMBERSHIP_VALUES: Record<string, string> = {
  PENDING: ARTICLE_STATE_LABELS.WAITING,
  APPROVED: ARTICLE_STATE_LABELS.GROUPED,
  REJECTED: ARTICLE_STATE_LABELS.REJECTED,
  UNPUBLISHABLE: ARTICLE_STATE_LABELS.NOT_PROCESSED,
};

const STATE_ORDER: ManagementArticleState[] = ['GROUPED', 'PASTED', 'WAITING', 'REJECTED', 'NOT_PROCESSED'];

type DetailTab = 'articles' | 'grouping' | 'preview' | 'history';

interface HeaderView {
  headline: string;
  status: string;
  tone: Tone;
  review: string;
  reviewTone: Tone;
  storyId: string;
  origin: string;
  facts: string[];
}

interface ArticleView {
  key: string;
  article: ManagementStoryArticle;
  headline: string;
  source: string;
  lean: string;
  leanTitle: string | null;
  suggested: boolean;
  published: string | null;
  publishedTitle: string | null;
  state: string;
  tone: Tone;
  website: string;
  duplicate: boolean;
  reason: string;
  shared: string | null;
  decision: string | null;
  score: string | null;
  actionId: number | null;
}

interface SuggestionView {
  key: string;
  kind: string;
  reason: string;
  headline: string;
  source: string;
  published: string | null;
  publishedAt: string | null;
  otherRef: string | null;
  action: { kind: 'ADD_ARTICLE' | 'REMOVE_ARTICLE'; label: string; articleId: number } | null;
  enabled: boolean;
}

interface HistoryView {
  change: ManagementChange;
  label: string;
  who: string;
  values: string | null;
  reason: string | null;
  canUndo: boolean;
}

interface Toast {
  message: string;
  undoId: number | null;
}

function historyValue(value: string | null | undefined): string | null {
  const text = value?.trim();
  return text && text in MEMBERSHIP_VALUES ? MEMBERSHIP_VALUES[text] : valueLabel(value);
}

function historyValues(change: ManagementChange): string | null {
  const before = historyValue(change.previousValue);
  const after = historyValue(change.updatedValue);
  if (before && after) {
    return `${before} → ${after}`;
  }
  if (before) {
    return `Before: ${before}`;
  }
  return after ? `After: ${after}` : null;
}

/** One story in full: what readers see, its articles, why they are together, suggestions, changes, and history. */
@Component({
  selector: 'app-mgmt-story-detail',
  imports: [
    BiasBarComponent,
    BiasDistributionComponent,
    StoryArticleTrackComponent,
    CoverageBarComponent,
    StatusPillComponent,
    SkeletonComponent,
    ErrorStateComponent,
    StoryEvidenceComponent,
    StoryPickerComponent,
    StoryDevelopmentComponent,
    ChangeDialogComponent,
    StoryLinkDirective,
    RouterLink,
    AgoPipe,
    ExactTimePipe,
  ],
  templateUrl: './story-detail.component.html',
  styleUrl: './story-detail.component.css',
})
export class StoryDetailComponent {
  private readonly api = inject(StoryApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  readonly live = inject(ManagementLiveService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly loadFailed = "This story couldn't load.";

  private readonly heading = viewChild<ElementRef<HTMLElement>>('heading');

  readonly ref = signal('');
  readonly tab = signal<DetailTab>('articles');
  readonly detail = signal<ManagementStoryDetail | null>(null);
  readonly error = signal<unknown>(null);
  readonly notice = signal<string | null>(null);
  readonly toast = signal<Toast | null>(null);
  readonly announcement = signal('');
  readonly coverageMode = signal<CoverageMode>('three');
  readonly selectedPublic = signal<number | null>(null);
  readonly moving = signal<number | null>(null);
  readonly change = signal<ManagementChangeRequest | null>(null);
  readonly confirmUndo = signal<number | null>(null);
  readonly undoing = signal(false);

  private opener: HTMLElement | null = null;
  private moveOpener: HTMLElement | null = null;
  private focusOnLoad = false;
  private keepToast = false;
  private readonly reload = new Subject<string>();

  readonly notFound = computed(() => errorStatus(this.error()) === 404);
  readonly readOnly = computed(() => (this.detail()?.actions.readOnly ?? true) || this.live.readOnly() !== false);
  readonly writable = computed(() => !this.readOnly());

  readonly controls = computed(() => {
    const actions = this.detail()?.actions;
    const writable = this.writable();
    return {
      add: writable && !!actions?.canAddArticle,
      remove: writable && !!actions?.canRemoveArticle,
      move: writable && !!actions?.canMoveArticle,
      combine: writable && !!actions?.canCombine,
      separate: writable && !!actions?.canSeparate,
      headline: writable && !!actions?.canEditHeadline,
      publish: writable && !!actions?.canPublish,
      hide: writable && !!actions?.canHide,
    };
  });

  /** Row actions appear where the story allows them; read-only mode still disables them. */
  readonly rowActions = computed(() => {
    const actions = this.detail()?.actions;
    return {
      remove: !!actions?.canRemoveArticle,
      move: !!actions?.canMoveArticle,
    };
  });

  readonly header = computed<HeaderView | null>(() => {
    const story = this.detail()?.story;
    if (!story) {
      return null;
    }
    const facts = [pluralize(story.articleCount, 'article'), pluralize(story.sourceCount, 'news source')];
    if (story.waitingCount > 0) {
      facts.push(`${formatCount(story.waitingCount)} waiting for review`);
    }
    const review = reviewOf(story);
    return {
      headline: story.headline?.trim() || 'Untitled story',
      status: STORY_STATUS_LABELS[story.status] ?? 'Status not recorded',
      tone: STORY_STATUS_TONE[story.status] ?? 'muted',
      review: review.label,
      reviewTone: review.tone,
      storyId: story.storyId != null ? `Story ID ${story.storyId}` : 'Not published yet',
      origin: STORY_ORIGIN_LABELS[story.origin] ?? 'Origin not recorded',
      facts,
    };
  });

  readonly hiddenReason = computed(() => {
    switch (this.detail()?.story.status) {
      case 'HIDDEN':
        return "Readers can't open this story because it is hidden.";
      case 'NOT_PUBLISHED':
        return "This story isn't on the website yet. None of its grouped articles comes from an approved news source.";
      default:
        return "Readers can't open this story right now.";
    }
  });

  readonly publicArticles = computed(() => {
    const story = this.detail()?.publicStory;
    return story ? spectrumOrder(story.articles ?? []) : [];
  });

  readonly articleSummary = computed(() => {
    const articles = this.detail()?.articles ?? [];
    return STATE_ORDER.map((state) => ({ state, count: articles.filter((article) => article.state === state).length }))
      .filter((entry) => entry.count > 0)
      .map((entry) => `${formatCount(entry.count)} ${ARTICLE_STATE_LABELS[entry.state].toLowerCase()}`)
      .join(' · ');
  });

  readonly articleViews = computed<ArticleView[]>(() => {
    const evidence = this.detail()?.evidence ?? null;
    return (this.detail()?.articles ?? []).map((article, index) => {
      const reason = GROUPING_REASON_LABELS[article.reasonCode] ?? 'Not recorded';
      const shared = (article.sharedTerms ?? []).map((term) => term.trim()).filter((term) => term.length > 0);
      return {
        key:
          article.membershipId != null
            ? `m${article.membershipId}`
            : article.articleId != null
              ? `a${article.articleId}`
              : article.publicArticleId != null
                ? `p${article.publicArticleId}`
                : `i${index}`,
        article,
        headline: article.headline?.trim() || 'Untitled article',
        source: article.sourceName?.trim() || article.domain?.trim() || 'Unknown news source',
        lean: leanLabel(article.lean),
        leanTitle: article.leanSource ? LEAN_SOURCE_LABELS[article.leanSource] ?? null : null,
        suggested: article.leanSource === 'PROPOSAL' && article.lean !== null,
        published: shortDate(article.publishedAt),
        publishedTitle: exactTime(article.publishedAt),
        state: ARTICLE_STATE_LABELS[article.state] ?? 'Not recorded',
        tone: ARTICLE_STATE_TONE[article.state] ?? 'muted',
        website: article.onWebsite ? 'On the website' : 'Not on the website',
        duplicate: article.duplicateCopy && article.reasonCode !== 'DUPLICATE_COPY',
        reason,
        shared: shared.length > 0 ? `Shared words: ${shared.join(', ')}` : null,
        decision: article.decision
          ? `${DECISION_LABELS[article.decision] ?? 'Not recorded'} · ${article.decidedAutomatically ? 'Automatic' : 'By an administrator'}`
          : null,
        score: scoreLine(evidence, article.articleId),
        actionId: article.state === 'GROUPED' && article.articleId != null ? article.articleId : null,
      };
    });
  });

  readonly suggestionViews = computed<SuggestionView[]>(() => {
    const detail = this.detail();
    if (!detail) {
      return [];
    }
    const controls = this.controls();
    return (detail.suggestions ?? []).map((suggestion, index) => {
      const adding = suggestion.kind === 'MAY_BELONG';
      const action =
        suggestion.articleId != null
          ? {
              kind: adding ? ('ADD_ARTICLE' as const) : ('REMOVE_ARTICLE' as const),
              label: adding ? 'Preview adding it' : 'Preview removing it',
              articleId: suggestion.articleId,
            }
          : null;
      return {
        key: `${index}-${suggestion.membershipId ?? suggestion.articleId ?? 'none'}`,
        kind: SUGGESTION_LABELS[suggestion.kind] ?? 'Suggested change',
        reason: REVIEW_REASON_LABELS[suggestion.reasonCode] ?? 'Not recorded',
        headline: suggestion.headline?.trim() || 'Untitled article',
        source: suggestion.sourceName?.trim() || 'Unknown news source',
        published: shortDate(suggestion.publishedAt),
        publishedAt: suggestion.publishedAt,
        otherRef: suggestion.otherStoryRef && suggestion.otherStoryRef !== detail.story.ref ? suggestion.otherStoryRef : null,
        action,
        enabled: !!action && (adding ? controls.add : controls.remove),
      };
    });
  });

  readonly historyViews = computed<HistoryView[]>(() =>
    [...(this.detail()?.history ?? [])]
      .sort((a, b) => (b.at ?? '').localeCompare(a.at ?? '') || b.id - a.id)
      .map((change) => ({
        change,
        label: CHANGE_HISTORY_LABELS[change.kind] ?? 'Changed the story',
        who: change.automatic || !change.actor?.trim() ? 'Automatic' : change.actor.trim(),
        values: historyValues(change),
        reason: change.reason?.trim() || null,
        canUndo: change.reversible && !change.reversed,
      })),
  );

  constructor() {
    this.reload
      .pipe(
        switchMap((ref) => {
          const started = Date.now();
          const show = this.detail() == null;
          return this.api.managementStory(ref).pipe(
            map((value): Loaded => ({ ok: true, ref, value })),
            catchError((error: unknown) => of<Loaded>({ ok: false, ref, error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.route.paramMap.pipe(takeUntilDestroyed()).subscribe((params) => this.open(params.get('ref') ?? ''));
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const detail = params.get('detail');
      this.tab.set(detail === 'grouping' || detail === 'preview' || detail === 'history' ? detail : 'articles');
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe((update) => {
      if (update.kind === 'refresh' || update.events.some((event) => this.concerns(event.storyRef))) {
        this.load();
      }
    });
  }

  setTab(tab: DetailTab): void {
    this.tab.set(tab);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { detail: tab === 'articles' ? null : tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  load(): void {
    if (this.ref()) {
      this.reload.next(this.ref());
    }
  }

  toggleMove(articleId: number, event: Event): void {
    this.moveOpener = event.currentTarget instanceof HTMLElement ? event.currentTarget : null;
    this.moving.update((current) => (current === articleId ? null : articleId));
  }

  previewArticle(kind: 'ADD_ARTICLE' | 'REMOVE_ARTICLE', articleId: number, event: Event): void {
    this.openChange(kind, { articleId }, event);
  }

  previewMove(articleId: number, target: ManagementStoryRow): void {
    const opener = this.moveOpener;
    this.moving.set(null);
    this.openChange('MOVE_ARTICLE', { articleId, targetStoryRef: target.ref });
    this.opener = opener;
  }

  previewStatus(kind: 'PUBLISH_STORY' | 'HIDE_STORY', event: Event): void {
    this.openChange(kind, {}, event);
  }

  closeChange(): void {
    this.change.set(null);
    const opener = this.opener;
    this.opener = null;
    afterNextRender(
      () => {
        const target = opener?.isConnected ? opener : this.heading()?.nativeElement;
        target?.focus();
      },
      { injector: this.injector },
    );
  }

  onApplied(result: ManagementChangeResult): void {
    this.closeChange();
    this.resetForms();
    this.say(APPLIED_MESSAGE, result.reversible ? result.changeId : null);
    this.afterChange(result);
  }

  onConflict(): void {
    this.closeChange();
    this.notice.set(BLOCKED_REASON_LABELS.STORY_CHANGED);
    this.announcement.set(BLOCKED_REASON_LABELS.STORY_CHANGED);
    this.load();
  }

  askUndo(changeId: number): void {
    this.confirmUndo.set(changeId);
    afterNextRender(() => document.getElementById(`sd-confirm-${changeId}`)?.focus(), { injector: this.injector });
  }

  undo(changeId: number): void {
    if (this.undoing()) {
      return;
    }
    this.undoing.set(true);
    this.api
      .managementUndoChange(changeId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.undoing.set(false);
          this.confirmUndo.set(null);
          this.say(UNDONE_MESSAGE, null);
          this.afterChange(result);
        },
        error: (error: unknown) => {
          this.undoing.set(false);
          this.confirmUndo.set(null);
          this.say(changeErrorSentence(error), null);
        },
      });
  }

  dismissToast(): void {
    this.toast.set(null);
  }

  private openChange(kind: ManagementChangeKind, parts: Parameters<typeof changeRequest>[2], event?: Event): void {
    const story = this.detail()?.story;
    const controls = this.controls();
    const allowed: Partial<Record<ManagementChangeKind, boolean>> = {
      ADD_ARTICLE: controls.add,
      REMOVE_ARTICLE: controls.remove,
      MOVE_ARTICLE: controls.move,
      COMBINE_STORIES: controls.combine,
      SEPARATE_ARTICLES: controls.separate,
      EDIT_HEADLINE: controls.headline,
      PUBLISH_STORY: controls.publish,
      HIDE_STORY: controls.hide,
    };
    if (!story || !allowed[kind]) {
      return;
    }
    const target = event?.currentTarget;
    this.opener = target instanceof HTMLElement ? target : document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.notice.set(null);
    this.change.set(changeRequest(kind, story.ref, parts));
  }

  private open(ref: string): void {
    if (ref === this.ref()) {
      return;
    }
    const keepToast = this.keepToast;
    this.keepToast = false;
    const shown = this.detail();
    this.ref.set(ref);
    if (shown && shown.story.ref === ref) {
      return;
    }
    if (!keepToast) {
      this.toast.set(null);
    }
    this.detail.set(null);
    this.error.set(null);
    this.notice.set(null);
    this.change.set(null);
    this.resetForms();
    this.selectedPublic.set(null);
    this.focusOnLoad = true;
    this.load();
  }

  private receive(result: Loaded): void {
    if (result.ref !== this.ref()) {
      return;
    }
    if (result.ok) {
      this.show(result.value);
      this.error.set(null);
      this.live.markUpdated();
      const canonical = result.value.story.ref;
      if (canonical && canonical !== result.ref && result.ref.startsWith('e') && canonical.startsWith('s')) {
        void this.router.navigate(['/management/stories', canonical], {
          queryParamsHandling: 'preserve',
          replaceUrl: true,
          scroll: 'manual',
        });
      }
      if (this.focusOnLoad) {
        this.focusOnLoad = false;
        if (narrowStoriesLayout()) {
          afterNextRender(() => this.heading()?.nativeElement.focus({ preventScroll: true }), { injector: this.injector });
        }
      }
      return;
    }
    if (this.detail() && errorStatus(result.error) !== 404) {
      this.live.markFailed();
      return;
    }
    this.detail.set(null);
    this.change.set(null);
    this.error.set(result.error);
  }

  private show(value: ManagementStoryDetail): void {
    this.detail.set(value);
    const ordered = value.publicStory ? spectrumOrder(value.publicStory.articles ?? []) : [];
    const selected = this.selectedPublic();
    if (selected === null || !ordered.some((article) => article.id === selected)) {
      this.selectedPublic.set(defaultArticle(ordered)?.id ?? null);
    }
    const movable = new Set(
      (value.articles ?? [])
        .filter((article) => article.state === 'GROUPED' && article.articleId != null)
        .map((article) => article.articleId as number),
    );
    const moving = this.moving();
    if (moving !== null && !movable.has(moving)) {
      this.moving.set(null);
    }
  }

  private concerns(ref: string | null): boolean {
    return !!ref && (ref === this.ref() || ref === this.detail()?.story.ref);
  }

  private afterChange(result: ManagementChangeResult): void {
    const next = result.storyRef;
    const shown = this.detail()?.story.ref ?? this.ref();
    if (next && next !== shown && next !== this.ref()) {
      this.keepToast = true;
      const refresh = () => {
        this.keepToast = false;
        this.live.refresh(false);
      };
      void this.router
        .navigate(['/management/stories', next], { queryParamsHandling: 'preserve', replaceUrl: true, scroll: 'manual' })
        .then(refresh, refresh);
      return;
    }
    this.live.refresh(false);
  }

  private say(message: string, undoId: number | null): void {
    this.toast.set({ message, undoId });
    this.announcement.set(message);
  }

  private resetForms(): void {
    this.moving.set(null);
    this.confirmUndo.set(null);
  }
}

function scoreLine(
  evidence: { technical: { decisions: { articleId: number | null; similarity: number | null; objectScore: number | null }[] } } | null,
  articleId: number | null,
): string | null {
  if (articleId == null || !evidence) {
    return null;
  }
  const decision = evidence.technical.decisions.find((item) => item.articleId === articleId);
  if (!decision) {
    return null;
  }
  const parts: string[] = [];
  if (decision.similarity != null) {
    parts.push(`Similarity ${decision.similarity.toFixed(2)}`);
  }
  if (decision.objectScore != null) {
    parts.push(`Subject score ${decision.objectScore.toFixed(2)}`);
  }
  return parts.length > 0 ? parts.join(' · ') : null;
}
