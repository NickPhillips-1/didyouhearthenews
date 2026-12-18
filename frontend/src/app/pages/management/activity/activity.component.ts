import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';
import { ManagementActivityCategory, ManagementActivityFeed, ManagementActivityItem } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { ACTIVITY_CATEGORY_LABELS } from '../shared/copy';
import { AgoPipe, EmptyStateComponent, ErrorStateComponent, ExactTimePipe, PageHeaderComponent, SkeletonComponent } from '../shared/ui';
import { ManagementLiveService } from '../shell/management-live.service';
import {
  ACTIVITY_CATEGORIES,
  ActivityQuery,
  ActivityWho,
  activityApiQuery,
  activityKey,
  activitySentence,
  displayChange,
  hasActivityFilters,
  prependActivity,
  readActivityQuery,
} from './activity-view';

type Result = { ok: true; feed: ManagementActivityFeed; before: string | null; key: string } | { ok: false; error: unknown; before: string | null; key: string };

interface ActivityRow {
  item: ManagementActivityItem;
  sentence: string;
  who: string;
  previous: string | null;
  updated: string | null;
}

/** Recent activity: a chronological feed the administrator can filter. */
@Component({
  selector: 'app-mgmt-activity',
  imports: [RouterLink, PageHeaderComponent, SkeletonComponent, EmptyStateComponent, ErrorStateComponent, AgoPipe, ExactTimePipe],
  templateUrl: './activity.component.html',
  styleUrl: './activity.component.css',
})
export class ActivityComponent {
  private readonly api = inject(StoryApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly live = inject(ManagementLiveService);

  readonly categories = ACTIVITY_CATEGORIES;
  readonly categoryLabels = ACTIVITY_CATEGORY_LABELS;
  readonly loadFailed = "Recent activity couldn't load.";

  readonly query = signal<ActivityQuery>({ category: 'all', who: 'all', q: '', story: '' });
  readonly searchText = signal('');
  readonly storyText = signal('');
  readonly items = signal<ManagementActivityItem[] | null>(null);
  readonly cursor = signal<string | null>(null);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);

  private started = false;
  private shownKey: string | null = null;
  private searchPending = false;
  private readonly requests = new Subject<{ before: string | null; key: string }>();
  private readonly searches = new Subject<void>();

  readonly whoOptions: { id: ActivityWho; label: string }[] = [
    { id: 'all', label: 'All activity' },
    { id: 'automatic', label: 'Automatic' },
    { id: 'manual', label: 'Manual' },
  ];

  readonly rows = computed<ActivityRow[]>(() =>
    (this.items() ?? []).map((item) => ({
      item,
      sentence: activitySentence(item),
      who: item.automatic ? 'Automatic' : 'Manual',
      previous: displayChange(item.previousValue),
      updated: displayChange(item.updatedValue),
    })),
  );

  readonly fresh = computed(() => (this.items()?.length ?? 0) === 0 && this.items() != null && !hasActivityFilters(this.query()));

  constructor() {
    this.requests
      .pipe(
        tap(() => this.loading.set(true)),
        switchMap(({ before, key }) =>
          this.api.managementRecentActivity(activityApiQuery(this.query(), before)).pipe(
            map((feed): Result => ({ ok: true, feed, before, key })),
            catchError((error: unknown) => of<Result>({ ok: false, error, before, key })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => this.receive(result));
    this.searches.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => {
      if (!this.searchPending) {
        return;
      }
      this.searchPending = false;
      const q = this.searchText().trim();
      const story = this.storyText().trim();
      this.navigate({ q: q || null, story: story || null });
    });
    this.live.updates.pipe(takeUntilDestroyed()).subscribe((update) => {
      if (update.kind === 'events' && !update.events.some((event) => !this.query().category || this.query().category === 'all' || event.category === this.query().category)) {
        return;
      }
      this.requests.next({ before: null, key: activityKey(this.query()) });
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => this.onParams(params));
  }

  load(): void {
    this.requests.next({ before: null, key: activityKey(this.query()) });
  }

  loadMore(): void {
    const cursor = this.cursor();
    if (cursor) {
      this.requests.next({ before: cursor, key: activityKey(this.query()) });
    }
  }

  setCategory(category: ManagementActivityCategory | 'all'): void {
    this.navigate({ category: category === 'all' ? null : category });
  }

  setWho(who: ActivityWho): void {
    this.navigate({ who: who === 'all' ? null : who });
  }

  onSearch(event: Event): void {
    this.searchText.set((event.target as HTMLInputElement).value);
    this.searchPending = true;
    this.searches.next();
  }

  onStory(event: Event): void {
    this.storyText.set((event.target as HTMLInputElement).value);
    this.searchPending = true;
    this.searches.next();
  }

  clearFilters(): void {
    this.searchPending = false;
    this.searchText.set('');
    this.storyText.set('');
    this.navigate({ category: null, who: null, q: null, story: null });
  }

  private onParams(params: ParamMap): void {
    const query = readActivityQuery(params);
    const changed = activityKey(query) !== activityKey(this.query());
    this.query.set(query);
    if (!this.searchPending) {
      this.searchText.set(query.q);
      this.storyText.set(query.story);
    }
    if (!this.started || changed) {
      this.started = true;
      this.items.set(null);
      this.cursor.set(null);
      this.load();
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
    const fresh = result.feed.items ?? [];
    if (result.before) {
      this.items.update((shown) => {
        const seen = new Set((shown ?? []).map((item) => item.id));
        return [...(shown ?? []), ...fresh.filter((item) => !seen.has(item.id))];
      });
    } else if (this.items() && this.shownKey === result.key) {
      this.items.set(prependActivity(this.items() ?? [], fresh));
    } else {
      this.items.set(fresh);
    }
    this.cursor.set(result.feed.nextCursor);
    this.shownKey = result.key;
    this.error.set(null);
    this.live.markUpdated();
  }

  private navigate(params: Params): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
