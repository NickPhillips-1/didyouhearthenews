import { AfterViewInit, Component, DestroyRef, ElementRef, OnInit, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { switchMap } from 'rxjs';
import { BiasBarComponent } from '../../../bias-bar/bias-bar.component';
import { ManagementChangePreview, ManagementChangeRequest, ManagementChangeResult } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { BLOCKED_REASON_LABELS, CHANGE_ACTION_LABELS, READ_ONLY_NOTE, READ_ONLY_TITLE } from '../shared/copy';
import { errorCode, errorSentence, errorStatus } from '../shared/format';
import { ManagementLoadingHold } from '../shared/loading-hold';
import { SkeletonComponent } from '../shared/ui';
import { changeErrorSentence, previewImpacts } from './story-change';

const PREVIEW_MISSING = "We couldn't work out what this change would do. Try again.";
const FOCUSABLE = 'button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), a[href]';

let nextDialogId = 0;

/**
 * Preview first, then apply. Shows what readers would see change, asks why, and applies only when
 * the server allows it and writes are on. Esc or Cancel closes it; the opener gets focus back.
 */
@Component({
  selector: 'app-mgmt-change-dialog',
  imports: [BiasBarComponent, SkeletonComponent],
  templateUrl: './change-dialog.component.html',
  styleUrl: './change-dialog.component.css',
})
export class ChangeDialogComponent implements OnInit, AfterViewInit {
  private readonly api = inject(StoryApiService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly hold = inject(ManagementLoadingHold);

  readonly request = input.required<ManagementChangeRequest>();
  readonly writable = input(false);
  readonly closed = output<void>();
  readonly applied = output<ManagementChangeResult>();
  readonly conflict = output<void>();

  readonly id = `cd-${nextDialogId++}`;
  readonly readOnlyTitle = READ_ONLY_TITLE;
  readonly readOnlyNote = READ_ONLY_NOTE;
  private readonly dialog = viewChild.required<ElementRef<HTMLElement>>('dialog');

  readonly preview = signal<ManagementChangePreview | null>(null);
  readonly previewError = signal<string | null>(null);
  readonly reason = signal('');
  readonly applying = signal(false);
  readonly applyError = signal<string | null>(null);

  readonly title = computed(() => CHANGE_ACTION_LABELS[this.request().kind] ?? 'Make a change');
  readonly blocked = computed(() => {
    const preview = this.preview();
    if (!preview || preview.allowed) {
      return null;
    }
    return preview.blockedReason ? BLOCKED_REASON_LABELS[preview.blockedReason] : "This change isn't possible right now.";
  });
  readonly visibility = computed(() =>
    this.preview()?.visibleToReaders ? 'Readers will see this change.' : "Readers won't see a difference.",
  );
  readonly impacts = computed(() => {
    const preview = this.preview();
    return preview && preview.allowed ? previewImpacts(preview, this.request()) : [];
  });
  readonly canApply = computed(
    () => this.writable() && !!this.preview()?.allowed && this.reason().trim().length > 0 && !this.applying(),
  );

  ngOnInit(): void {
    this.loadPreview();
  }

  ngAfterViewInit(): void {
    this.dialog().nativeElement.focus();
  }

  loadPreview(): void {
    this.preview.set(null);
    this.previewError.set(null);
    const started = Date.now();
    this.api
      .managementPreviewChange(this.request())
      .pipe(
        switchMap((preview) => this.hold.hold(preview, started, true)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (preview) => {
          if (preview) {
            this.preview.set(preview);
          } else {
            this.previewError.set(PREVIEW_MISSING);
          }
        },
        error: (error: unknown) => this.previewError.set(errorSentence(error)),
      });
  }

  onReason(event: Event): void {
    this.reason.set((event.target as HTMLTextAreaElement).value);
  }

  apply(event?: Event): void {
    event?.preventDefault();
    if (!this.canApply()) {
      return;
    }
    this.applying.set(true);
    this.applyError.set(null);
    this.api
      .managementApplyChange({ ...this.request(), reason: this.reason().trim() })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.applying.set(false);
          this.applied.emit(result);
        },
        error: (error: unknown) => {
          this.applying.set(false);
          if (errorStatus(error) === 409 && errorCode(error) === 'STORY_CHANGED') {
            this.conflict.emit();
            return;
          }
          this.applyError.set(changeErrorSentence(error));
        },
      });
  }

  close(): void {
    this.closed.emit();
  }

  /** A click on the backdrop keeps focus in the dialog, so Tab cannot reach the page behind it. */
  refocus(event: MouseEvent): void {
    if (event.target === event.currentTarget) {
      this.dialog().nativeElement.focus();
    }
  }

  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.close();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const root = this.dialog().nativeElement;
    const items = Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE));
    if (items.length === 0) {
      event.preventDefault();
      return;
    }
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement;
    if (event.shiftKey && (active === first || active === root)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }
}
