import { Component, ElementRef, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, debounceTime, distinctUntilChanged, map, of, switchMap, tap } from 'rxjs';
import { ManagementStoryRow } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { STORY_STATUS_LABELS } from '../shared/copy';
import { errorSentence } from '../shared/format';
import { pluralize } from '../shared/plural';

type Found = { ok: true; items: ManagementStoryRow[] | null } | { ok: false; error: unknown };

let nextPickerId = 0;

/** Finds another story by its headline. Used to combine stories and to move an article. */
@Component({
  selector: 'app-mgmt-story-picker',
  templateUrl: './story-picker.component.html',
  styleUrl: './story-picker.component.css',
})
export class StoryPickerComponent {
  private readonly api = inject(StoryApiService);

  readonly label = input('Find a story');
  readonly excludeRef = input<string | null>(null);
  readonly disabled = input(false);
  readonly picked = output<ManagementStoryRow>();

  readonly id = `sp-${nextPickerId++}`;
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');
  readonly text = signal('');
  readonly searching = signal(false);
  readonly found = signal<Found>({ ok: true, items: null });
  private readonly searches = new Subject<string>();

  readonly results = computed(() => {
    const found = this.found();
    if (!found.ok || found.items === null) {
      return null;
    }
    const exclude = this.excludeRef();
    return found.items
      .filter((row) => row.ref !== exclude)
      .map((row) => ({
        row,
        headline: row.headline?.trim() || 'Untitled story',
        facts: `${STORY_STATUS_LABELS[row.status] ?? 'Status not recorded'} · ${pluralize(row.articleCount, 'article')} · ${pluralize(row.sourceCount, 'news source')}`,
      }));
  });

  readonly problem = computed(() => {
    const found = this.found();
    return found.ok ? null : errorSentence(found.error);
  });

  readonly status = computed(() => {
    if (this.searching()) {
      return 'Searching…';
    }
    const results = this.results();
    if (results === null) {
      return '';
    }
    return results.length === 0 ? 'No other story matches.' : `${pluralize(results.length, 'story', 'stories')} found.`;
  });

  constructor() {
    this.searches
      .pipe(
        debounceTime(300),
        map((text) => text.trim()),
        distinctUntilChanged(),
        tap((q) => this.searching.set(q.length > 0)),
        switchMap((q) =>
          q
            ? this.api.managementStories({ q, size: 5 }).pipe(
                map((page): Found => ({ ok: true, items: page.items })),
                catchError((error: unknown) => of<Found>({ ok: false, error })),
              )
            : of<Found>({ ok: true, items: null }),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((found) => {
        this.searching.set(false);
        this.found.set(found);
      });
    effect(() => {
      if (this.disabled()) {
        untracked(() => this.clear());
      }
    });
  }

  onInput(event: Event): void {
    const text = (event.target as HTMLInputElement).value;
    this.text.set(text);
    this.searches.next(text);
  }

  pick(row: ManagementStoryRow): void {
    this.field().nativeElement.focus();
    this.clear();
    this.picked.emit(row);
  }

  clearSearch(): void {
    this.clear();
    this.field().nativeElement.focus();
  }

  clear(): void {
    const typed = this.text() !== '';
    this.text.set('');
    this.searching.set(false);
    this.found.set({ ok: true, items: null });
    if (typed) {
      this.searches.next('');
    }
  }
}
