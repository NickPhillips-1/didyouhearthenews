import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import { ManagementHealth } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { AgoPipe, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent, StatusPillComponent, TechnicalDetailsComponent } from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import { processViews } from './health-view';

type Result = { ok: true; health: ManagementHealth } | { ok: false; error: unknown };

/** System health: one status for each part of collecting, grouping, and publishing. */
@Component({
  selector: 'app-mgmt-health',
  imports: [PageHeaderComponent, StatusPillComponent, SkeletonComponent, ErrorStateComponent, TechnicalDetailsComponent, AgoPipe, ExactTimePipe],
  templateUrl: './health.component.html',
  styleUrl: './health.component.css',
})
export class HealthComponent {
  private readonly api = inject(StoryApiService);
  readonly live = inject(ManagementLiveService);

  readonly health = signal<ManagementHealth | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(true);
  readonly loadFailed = "System health couldn't load.";

  private readonly requests = new Subject<void>();

  readonly rows = computed(() => processViews(this.health()?.processes ?? []));

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(() =>
          this.api.managementHealth().pipe(
            map((health): Result => ({ ok: true, health })),
            catchError((error: unknown) => of<Result>({ ok: false, error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result.ok) {
          this.health.set(result.health);
          this.error.set(null);
          this.live.markUpdated();
          return;
        }
        if (this.health()) {
          this.live.markFailed();
          return;
        }
        this.error.set(result.error);
      });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    this.load();
  }

  load(): void {
    this.requests.next();
  }
}
