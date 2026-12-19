import { Component, ElementRef, HostListener, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, of, switchMap } from 'rxjs';
import { ManagementLoadingHold } from '../shared/loading-hold';
import {
  ManagementEvaluationAnswer,
  ManagementEvaluationBatch,
  ManagementEvaluationLabelResult,
  ManagementEvaluationPair,
  ManagementEvaluationSettings,
  ManagementReviewSide,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { BATCH_STATUS_LABELS, EVALUATION_QUESTION } from '../shared/copy';
import { longDate } from '../shared/format';
import { EmptyStateComponent, ErrorStateComponent, SkeletonComponent } from '../shared/ui';

export interface PairCard {
  source: string | null;
  headline: string;
  date: string | null;
  url: string | null;
}

/**
 * Today's article pairs. The question is whether two articles cover the same event.
 * The algorithm's decision stays hidden until the pair is answered, and a disagreement
 * is not treated as a wrong answer.
 */
@Component({
  selector: 'app-mgmt-pair-review',
  imports: [RouterLink, SkeletonComponent, EmptyStateComponent, ErrorStateComponent],
  templateUrl: './pair-review.component.html',
  styleUrl: './pair-review.component.css',
})
export class PairReviewComponent {
  private readonly api = inject(StoryApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly hold = inject(ManagementLoadingHold);

  /** Shows the daily number of pairs, which an administrator can change. */
  readonly showSettings = input(false);
  /** False while this check is on screen but another tab is selected. */
  readonly active = input(true);
  readonly answered = output<ManagementEvaluationLabelResult>();

  readonly question = EVALUATION_QUESTION;

  readonly batch = signal<ManagementEvaluationBatch | null>(null);
  readonly settings = signal<ManagementEvaluationSettings | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
  readonly settingsNote = signal<string | null>(null);
  readonly settingsOpen = signal(false);
  readonly dailyPairs = signal(20);
  /** The pair just answered, kept so the algorithm's decision can be read after the response. */
  readonly revealed = signal<ManagementEvaluationPair | null>(null);

  private readonly loads = new Subject<void>();

  constructor() {
    this.loads
      .pipe(
        switchMap(() => {
          const started = Date.now();
          const show = this.batch() == null;
          return this.api.managementEvaluationToday().pipe(
            catchError((error: unknown) => of({ error })),
            switchMap((result) => this.hold.hold(result, started, show)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result && typeof result === 'object' && 'error' in result) {
          this.error.set(result.error);
          return;
        }
        const batch = result as ManagementEvaluationBatch;
        this.batch.set(batch);
        this.error.set(null);
      });
    this.loads.next();
    this.api
      .managementEvaluationSettings()
      .pipe(catchError(() => of(null)), takeUntilDestroyed())
      .subscribe((settings) => {
        if (!settings) {
          return;
        }
        this.settings.set(settings);
        this.dailyPairs.set(settings.dailyPairs);
      });
  }

  readonly current = () => this.batch()?.pairs.find((pair) => pair.answer == null) ?? null;

  statusText(): string | null {
    const batch = this.batch();
    if (!batch || batch.status === 'READY') {
      return null;
    }
    return BATCH_STATUS_LABELS[batch.status];
  }

  /** Pairs drawn for today. This is not the configured daily target. */
  availableCount(): number {
    const batch = this.batch();
    return batch ? Math.max(0, batch.answered + batch.remaining) : 0;
  }

  progressPct(): number {
    const available = this.availableCount();
    const batch = this.batch();
    if (!batch || available <= 0) {
      return 0;
    }
    return Math.min(100, Math.round((batch.answered / available) * 100));
  }

  /** Set when today's sample is smaller than the configured daily target. */
  shortfall(): string | null {
    const batch = this.batch();
    if (!batch || batch.status !== 'READY' || this.availableCount() >= batch.target) {
      return null;
    }
    const available = this.availableCount();
    if (available === 0) {
      return `The daily target is ${batch.target}. No pairs are available today.`;
    }
    return `The daily target is ${batch.target}. Only ${available} pairs are available today.`;
  }

  articleCard(side: ManagementReviewSide): PairCard {
    return {
      source: side.sourceName?.trim() || null,
      headline: side.headline?.trim() || 'Untitled article',
      date: longDate(side.publishedAt),
      url: side.url?.trim() || null,
    };
  }

  /** The stored grouping decision, shown only after this pair has been answered. */
  decisionText(): string | null {
    const pair = this.revealed();
    if (!pair) {
      return null;
    }
    if (pair.predictedSame === true) {
      return 'The algorithm had grouped these as the same event.';
    }
    if (pair.predictedSame === false) {
      return 'The algorithm had kept these as different events.';
    }
    return "The algorithm's decision wasn't recorded.";
  }

  choose(answer: ManagementEvaluationAnswer): void {
    const pair = this.current();
    if (!pair || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.notice.set(null);
    this.error.set(null);
    this.api.managementLabelPair(pair.pairId, { answer }).subscribe({
      next: (result) => {
        this.saving.set(false);
        const recorded = { ...pair, answer, predictedSame: result.predictedSame, similarity: result.similarity };
        this.revealed.set(recorded);
        this.batch.update((batch) => this.withAnswer(batch, recorded, result.remaining));
        this.answered.emit(result);
        queueMicrotask(() => this.host.nativeElement.querySelector<HTMLElement>('#pair-question')?.focus());
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.notice.set(null);
        this.error.set(error);
      },
    });
  }

  toggleSettings(event: Event): void {
    event.stopPropagation();
    const open = !this.settingsOpen();
    this.settingsOpen.set(open);
    if (open) {
      queueMicrotask(() => this.host.nativeElement.querySelector<HTMLInputElement>('#pair-daily')?.focus());
    }
  }

  onDailyInput(event: Event): void {
    const value = Number((event.target as HTMLInputElement).value);
    if (Number.isFinite(value)) {
      this.dailyPairs.set(value);
    }
  }

  saveSettings(): void {
    const settings = this.settings();
    const value = this.dailyPairs();
    const min = settings?.minimumDailyPairs ?? 10;
    const max = settings?.maximumDailyPairs ?? 20;
    if (!Number.isInteger(value) || value < min || value > max) {
      this.settingsNote.set(`Choose a number from ${min} to ${max}.`);
      return;
    }
    this.settingsNote.set(null);
    this.api.managementUpdateEvaluationSettings({ dailyPairs: value }).subscribe({
      next: (saved) => {
        this.settings.set(saved);
        this.dailyPairs.set(saved.dailyPairs);
        this.settingsNote.set('Saved. This applies to the next set of pairs.');
      },
      error: () => this.settingsNote.set(`Choose a number from ${min} to ${max}.`),
    });
  }

  retry(): void {
    this.loading.set(true);
    this.error.set(null);
    this.loads.next();
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    if (!this.settingsOpen()) {
      return;
    }
    const target = event.target;
    const wrap = this.host.nativeElement.querySelector('.pair-settings-wrap');
    if (target instanceof Node && wrap?.contains(target)) {
      return;
    }
    this.settingsOpen.set(false);
  }

  @HostListener('document:keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    if (!this.active() || this.saving()) {
      return;
    }
    if (event.key === 'Escape' && this.settingsOpen()) {
      this.settingsOpen.set(false);
      return;
    }
    const target = event.target;
    if (target instanceof Element && target.closest('input, textarea, select, [contenteditable="true"]')) {
      return;
    }
    const letter = event.key.length === 1 ? event.key.toUpperCase() : '';
    const answer: ManagementEvaluationAnswer | null =
      letter === 'Y' ? 'SAME' : letter === 'N' ? 'DIFFERENT' : letter === 'U' ? 'NOT_SURE' : letter === 'S' ? 'SKIP' : null;
    if (!answer || !this.current()) {
      return;
    }
    event.preventDefault();
    this.choose(answer);
  }

  private withAnswer(
    batch: ManagementEvaluationBatch | null,
    pair: ManagementEvaluationPair,
    remaining: number,
  ): ManagementEvaluationBatch | null {
    if (!batch) {
      return batch;
    }
    const pairs = batch.pairs.map((item) => (item.pairId === pair.pairId ? pair : item));
    const answered = pairs.filter((item) => item.answer != null).length;
    const bump = tallyBump(pair.answer, pair.predictedSame);
    return {
      ...batch,
      pairs,
      answered,
      remaining,
      matched: batch.matched + bump.matched,
      differed: batch.differed + bump.differed,
      unsure: batch.unsure + bump.unsure,
      skipped: batch.skipped + bump.skipped,
    };
  }
}

/** Same comparison the server stores. Unsure and skip stay out of both counts. */
function tallyBump(
  answer: ManagementEvaluationAnswer | null,
  predictedSame: boolean | null,
): { matched: number; differed: number; unsure: number; skipped: number } {
  const none = { matched: 0, differed: 0, unsure: 0, skipped: 0 };
  if (answer === 'NOT_SURE') {
    return { ...none, unsure: 1 };
  }
  if (answer === 'SKIP') {
    return { ...none, skipped: 1 };
  }
  if (answer !== 'SAME' && answer !== 'DIFFERENT') {
    return none;
  }
  if (predictedSame == null) {
    return none;
  }
  const agreed = (answer === 'SAME' && predictedSame) || (answer === 'DIFFERENT' && !predictedSame);
  return agreed ? { ...none, matched: 1 } : { ...none, differed: 1 };
}
