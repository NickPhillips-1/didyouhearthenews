import { Component, ElementRef, HostListener, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, of, switchMap } from 'rxjs';
import {
  ManagementEvaluationAnswer,
  ManagementEvaluationBatch,
  ManagementEvaluationLabelResult,
  ManagementEvaluationPair,
  ManagementEvaluationSettings,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import {
  BATCH_STATUS_LABELS,
  EVALUATION_ANSWER_LABELS,
  EVALUATION_QUESTION,
  SAMPLING_METHOD_LABELS,
} from '../shared/copy';
import { formatDecimal } from '../shared/format';
import { pluralize } from '../shared/plural';
import { EmptyStateComponent, ErrorStateComponent, SkeletonComponent, TechnicalDetailsComponent } from '../shared/ui';
import { sideView } from '../needs-review/review-view';

const ANSWERS: readonly ManagementEvaluationAnswer[] = ['SAME', 'DIFFERENT', 'NOT_SURE'];

/**
 * Today's article pairs: "Are these articles reporting on the same event?"
 * The algorithm's decision stays hidden until the pair is answered.
 */
@Component({
  selector: 'app-mgmt-pair-review',
  imports: [SkeletonComponent, EmptyStateComponent, ErrorStateComponent, TechnicalDetailsComponent],
  templateUrl: './pair-review.component.html',
  styleUrl: './pair-review.component.css',
})
export class PairReviewComponent {
  private readonly api = inject(StoryApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Shows the daily number of pairs, which an administrator can change. */
  readonly showSettings = input(false);
  readonly answered = output<ManagementEvaluationLabelResult>();

  readonly question = EVALUATION_QUESTION;
  readonly answerLabels = EVALUATION_ANSWER_LABELS;
  readonly answers = ANSWERS;

  readonly batch = signal<ManagementEvaluationBatch | null>(null);
  readonly settings = signal<ManagementEvaluationSettings | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly notice = signal<string | null>(null);
  readonly settingsNote = signal<string | null>(null);
  readonly dailyPairs = signal(15);
  /** The pair just answered, kept on screen so the algorithm's decision can be read. */
  readonly revealed = signal<ManagementEvaluationPair | null>(null);

  private readonly loads = new Subject<void>();

  constructor() {
    this.loads
      .pipe(
        switchMap(() => this.api.managementEvaluationToday().pipe(catchError((error: unknown) => of({ error })))),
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

  progress(): string | null {
    const batch = this.batch();
    if (!batch || batch.status !== 'READY') {
      return null;
    }
    return `${pluralize(batch.answered, 'pair')} answered today · ${pluralize(batch.remaining, 'pair')} left`;
  }

  sideOf(pair: ManagementEvaluationPair, which: 'left' | 'right') {
    return sideView(pair[which]);
  }

  revealText(): string | null {
    const pair = this.revealed();
    if (!pair) {
      return null;
    }
    if (pair.predictedSame === true) {
      return 'Saved. The grouping algorithm had decided these were the same event.';
    }
    if (pair.predictedSame === false) {
      return 'Saved. The grouping algorithm had decided these were different events.';
    }
    return "Saved. The algorithm's decision wasn't recorded.";
  }

  revealDetails(): string[] {
    const pair = this.revealed();
    if (!pair) {
      return [];
    }
    const lines = [SAMPLING_METHOD_LABELS[pair.samplingMethod]];
    lines.push(pair.representative ? 'This pair counts toward accuracy.' : 'This pair is a targeted check and is not counted in accuracy.');
    const score = formatDecimal(pair.similarity);
    if (score) {
      lines.push(`Word overlap score ${score}`);
    }
    if (pair.algorithmVersion?.trim()) {
      lines.push(`Algorithm version ${pair.algorithmVersion.trim()}`);
    }
    return lines;
  }

  choose(answer: ManagementEvaluationAnswer): void {
    const pair = this.current();
    if (!pair || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.notice.set(null);
    this.api.managementLabelPair(pair.pairId, { answer }).subscribe({
      next: (result) => {
        this.saving.set(false);
        this.revealed.set({
          ...pair,
          answer,
          predictedSame: result.predictedSame,
          similarity: result.similarity,
        });
        this.batch.update((batch) => {
          if (!batch) {
            return batch;
          }
          const pairs = batch.pairs.map((item) =>
            item.pairId === pair.pairId ? { ...item, answer, predictedSame: result.predictedSame, similarity: result.similarity } : item,
          );
          const answered = pairs.filter((item) => item.answer != null).length;
          return { ...batch, pairs, answered, remaining: result.remaining };
        });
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

  @HostListener('keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      return;
    }
    const target = event.target;
    if (target instanceof Element && target.closest('input, textarea, select')) {
      return;
    }
    const letter = event.key.length === 1 ? event.key.toUpperCase() : '';
    const answer: ManagementEvaluationAnswer | null = letter === 'Y' ? 'SAME' : letter === 'N' ? 'DIFFERENT' : letter === 'U' ? 'NOT_SURE' : null;
    if (!answer || !this.current()) {
      return;
    }
    event.preventDefault();
    this.choose(answer);
  }
}
