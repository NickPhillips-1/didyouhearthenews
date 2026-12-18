import { LocationStrategy } from '@angular/common';
import { Directive, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, UrlTree } from '@angular/router';
import { filter } from 'rxjs';

/** Below this width the Stories page shows the list or the open story, not both. */
export const NARROW_STORIES = '(max-width: 1080px)';

export function narrowStoriesLayout(): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia(NARROW_STORIES).matches;
}

/**
 * A link to one story (or back to the list when the ref is null) that keeps the list's query.
 * While the list and the story sit side by side, opening a story does not scroll the page, so the
 * row the administrator clicked stays where it was. A modified click still opens a new tab.
 */
@Directive({
  selector: 'a[appMgmtStoryLink]',
  host: {
    '[attr.href]': 'href()',
    '(click)': 'open($event)',
  },
})
export class StoryLinkDirective {
  private readonly router = inject(Router);
  private readonly strategy = inject(LocationStrategy);
  private readonly navigations = signal(0);

  readonly ref = input<string | null>(null, { alias: 'appMgmtStoryLink' });

  readonly href = computed(() => {
    this.navigations();
    return this.strategy.prepareExternalUrl(this.router.serializeUrl(this.tree()));
  });

  constructor() {
    this.router.events
      .pipe(
        filter((event) => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.navigations.update((count) => count + 1));
  }

  open(event: MouseEvent): boolean {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return true;
    }
    event.preventDefault();
    const keepScroll = this.ref() === null || !narrowStoriesLayout();
    void this.router.navigateByUrl(this.tree(), keepScroll ? { scroll: 'manual' } : {});
    return false;
  }

  private tree(): UrlTree {
    const ref = this.ref();
    return this.router.createUrlTree(ref ? ['/management/stories', ref] : ['/management/stories'], {
      queryParamsHandling: 'preserve',
    });
  }
}
