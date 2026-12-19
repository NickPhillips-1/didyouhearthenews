import { Component, effect, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, of, switchMap, tap } from 'rxjs';
import { ManagementLoadingHold } from '../shared/loading-hold';
import {
  ManagementPoint,
  ManagementStoryDevelopment,
  ManagementStoryDevelopmentMetric,
  ManagementStoryDevelopmentRange,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { TrendChartComponent } from '../shared/trend-chart.component';
import { ErrorStateComponent, SkeletonComponent } from '../shared/ui';

const METRICS: { id: ManagementStoryDevelopmentMetric; label: string }[] = [
  { id: 'articles', label: 'Articles added' },
  { id: 'sources', label: 'Unique news sources' },
  { id: 'coverage', label: 'Political coverage' },
  { id: 'confidence', label: 'Grouping confidence' },
];

const RANGES: { id: ManagementStoryDevelopmentRange; label: string }[] = [
  { id: '1h', label: '1H' },
  { id: '24h', label: '24H' },
  { id: '7d', label: '7D' },
  { id: 'all', label: 'ALL' },
];

const GAPS: Record<string, string> = {
  NO_HISTORY: 'No recorded history for this yet.',
  NO_CONFIDENCE: 'The grouping step does not store a confidence score.',
  NONE_IN_RANGE: 'Nothing was recorded in this range.',
};

const SIDES = [
  { id: 'left' as const, label: 'Left' },
  { id: 'center' as const, label: 'Center' },
  { id: 'right' as const, label: 'Right' },
];

/** How one story changed, from stored rows. Missing history stays blank. */
@Component({
  selector: 'app-mgmt-story-development',
  imports: [TrendChartComponent, SkeletonComponent, ErrorStateComponent],
  templateUrl: './story-development.component.html',
  styleUrl: './story-development.component.css',
})
export class StoryDevelopmentComponent {
  private readonly api = inject(StoryApiService);
  private readonly hold = inject(ManagementLoadingHold);

  readonly ref = input.required<string>();
  readonly metrics = METRICS;
  readonly ranges = RANGES;
  readonly sides = SIDES;

  readonly metric = signal<ManagementStoryDevelopmentMetric>('articles');
  readonly range = signal<ManagementStoryDevelopmentRange>('all');
  readonly side = signal<'left' | 'center' | 'right'>('left');
  readonly chart = signal<ManagementStoryDevelopment | null>(null);
  readonly loading = signal(true);
  readonly error = signal<unknown>(null);

  private readonly requests = new Subject<{ ref: string; metric: ManagementStoryDevelopmentMetric; range: ManagementStoryDevelopmentRange }>();

  constructor() {
    this.requests
      .pipe(
        tap(() => {
          this.loading.set(true);
          this.error.set(null);
        }),
        switchMap((request) => {
          const started = Date.now();
          return this.api.managementStoryDevelopment(request.ref, request.metric, request.range).pipe(
            catchError((error: unknown) => {
              this.error.set(error);
              this.loading.set(false);
              return of(null);
            }),
            switchMap((value) => this.hold.hold(value, started, true)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((value) => {
        if (!value) {
          return;
        }
        this.chart.set(value);
        this.error.set(null);
        this.loading.set(false);
      });
    effect(() => {
      this.requests.next({ ref: this.ref(), metric: this.metric(), range: this.range() });
    });
  }

  gap(value: ManagementStoryDevelopment): string {
    return GAPS[value.unavailable ?? ''] ?? "This history isn't available.";
  }

  points(): ManagementPoint[] {
    const chart = this.chart();
    if (!chart?.available) {
      return [];
    }
    if (chart.metric === 'coverage') {
      return chart[this.side()];
    }
    return chart.series;
  }

  label(): string {
    if (this.metric() === 'coverage') {
      const side = SIDES.find((item) => item.id === this.side());
      return `${side?.label ?? 'Left'} share of rated articles`;
    }
    return METRICS.find((item) => item.id === this.metric())?.label ?? 'Articles added';
  }

  reload(): void {
    this.error.set(null);
    this.loading.set(true);
    this.requests.next({ ref: this.ref(), metric: this.metric(), range: this.range() });
  }
}
