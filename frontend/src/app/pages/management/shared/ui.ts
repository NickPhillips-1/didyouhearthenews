import { Component, Pipe, PipeTransform, computed, input, output } from '@angular/core';
import { Tone } from './copy';
import { errorSentence, exactTime, relativeTime } from './format';
import { pluralize } from './plural';

/** Page title and one-line description. Each page has its own; "Management" is never the heading. */
@Component({
  selector: 'app-mgmt-page-header',
  template: `
    <header class="mgmt-page-header">
      <div>
        <h1>{{ title() }}</h1>
        <p>{{ description() }}</p>
      </div>
      <div class="mgmt-page-actions"><ng-content /></div>
    </header>
  `,
})
export class PageHeaderComponent {
  readonly title = input.required<string>();
  readonly description = input.required<string>();
}

/** A status label colored by tone. */
@Component({
  selector: 'app-mgmt-status',
  template: `
    <span class="m-pill" [attr.data-tone]="tone()">{{ label() }}</span>
  `,
})
export class StatusPillComponent {
  readonly label = input.required<string>();
  readonly tone = input<Tone>('muted');
}

/** Raw detail kept out of the way until asked for. */
@Component({
  selector: 'app-mgmt-technical',
  template: `
    <details class="m-details">
      <summary>{{ summary() }}</summary>
      <div class="m-details-body"><ng-content /></div>
    </details>
  `,
})
export class TechnicalDetailsComponent {
  readonly summary = input('View technical details');
}

export type SkeletonLayout = 'lines' | 'overview' | 'metrics' | 'table' | 'list' | 'chart' | 'detail';

/** Placeholder while a first load or a user-driven refetch is in flight. Live refreshes keep the old data on screen. */
@Component({
  selector: 'app-mgmt-skeleton',
  template: `
    <div class="m-skeleton" [attr.data-layout]="layout()" role="status" aria-label="Loading">
      @switch (layout()) {
        @case ('overview') {
          <div class="m-skeleton-metrics">
            @for (tile of tiles(); track tile) {
              <span class="m-shimmer m-skeleton-tile"></span>
            }
          </div>
          <span class="m-shimmer m-skeleton-chart"></span>
          <div class="m-skeleton-pair">
            <span class="m-shimmer m-skeleton-card"></span>
            <span class="m-shimmer m-skeleton-card"></span>
          </div>
        }
        @case ('metrics') {
          <div class="m-skeleton-metrics">
            @for (tile of tiles(); track tile) {
              <span class="m-shimmer m-skeleton-tile"></span>
            }
          </div>
        }
        @case ('table') {
          <div class="m-skeleton-table">
            <span class="m-shimmer m-skeleton-table-head"></span>
            @for (row of lines(); track $index) {
              <span class="m-shimmer m-skeleton-table-row"></span>
            }
          </div>
        }
        @case ('list') {
          <div class="m-skeleton-list">
            @for (row of lines(); track $index) {
              <span class="m-shimmer m-skeleton-list-row"></span>
            }
          </div>
        }
        @case ('chart') {
          <span class="m-shimmer m-skeleton-chart"></span>
        }
        @case ('detail') {
          <span class="m-shimmer m-skeleton-line m-skeleton-line--title"></span>
          @for (line of lines(); track $index) {
            <span class="m-shimmer m-skeleton-line" [style.width.%]="line"></span>
          }
          <span class="m-shimmer m-skeleton-card"></span>
        }
        @default {
          @for (line of lines(); track $index) {
            <span class="m-shimmer m-skeleton-line" [style.width.%]="line"></span>
          }
        }
      }
    </div>
  `,
})
export class SkeletonComponent {
  readonly rows = input(4);
  readonly layout = input<SkeletonLayout>('lines');
  readonly lines = computed(() => Array.from({ length: this.rows() }, (_, index) => 92 - ((index * 17) % 40)));
  readonly tiles = computed(() => Array.from({ length: Math.max(this.rows(), 4) }, (_, index) => index));
}

/** A helpful empty state: what is missing, and what to do about it. */
@Component({
  selector: 'app-mgmt-empty',
  template: `
    <div class="m-empty" role="status">
      <p class="m-empty-title">{{ title() }}</p>
      @if (message()) {
        <p>{{ message() }}</p>
      }
      <ng-content />
    </div>
  `,
})
export class EmptyStateComponent {
  readonly title = input.required<string>();
  readonly message = input<string | null>(null);
}

/** An actionable error: a plain sentence for the status code and a retry button. Raw messages never show. */
@Component({
  selector: 'app-mgmt-error',
  template: `
    <div class="m-error" role="alert">
      <p class="m-error-title">{{ title() }}</p>
      <p>{{ sentence() }}</p>
      <button type="button" class="m-button" (click)="retry.emit()">Try again</button>
    </div>
  `,
})
export class ErrorStateComponent {
  readonly title = input("This page couldn't load.");
  readonly error = input<unknown>(null);
  readonly retry = output<void>();
  readonly sentence = computed(() => errorSentence(this.error()));
}

/** "1 article", "2 articles". */
@Pipe({ name: 'plural' })
export class PluralPipe implements PipeTransform {
  transform(count: number | null | undefined, one: string, many?: string): string {
    return pluralize(count, one, many);
  }
}

/** "5 minutes ago". Pass the live clock so it stays current. Empty for a missing time. */
@Pipe({ name: 'ago' })
export class AgoPipe implements PipeTransform {
  transform(iso: string | null | undefined, now?: number): string {
    return relativeTime(iso, now ?? Date.now()) ?? '';
  }
}

/** "Dec 17, 2026, 9:41 PM". Empty for a missing time. */
@Pipe({ name: 'exactTime' })
export class ExactTimePipe implements PipeTransform {
  transform(iso: string | null | undefined): string {
    return exactTime(iso) ?? '';
  }
}
