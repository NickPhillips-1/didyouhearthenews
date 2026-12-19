import {
  Component,
  OnDestroy,
  OnInit,
  ViewEncapsulation,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import {
  IsActiveMatchOptions,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';
import { Subscription, filter } from 'rxjs';
import { BrandMarkComponent } from '../../../brand-mark/brand-mark.component';
import {
  LIVE_STATE_TONE,
  PAUSE_NOTE,
  PAUSED_NOTE,
  READ_ONLY_NOTE,
  READ_ONLY_TITLE,
} from '../shared/copy';
import { relativeTime } from '../shared/format';
import { formatCount, nounFor } from '../shared/plural';
import { ManagementLiveService } from './management-live.service';

interface NavItem {
  path: string;
  label: string;
  icon: string;
  badge?: boolean;
}

interface NavSection {
  id: string;
  label: string;
  items: NavItem[];
}

const RAIL_KEY = 'news-rater.management.rail';
const NARROW_QUERY = '(max-width: 760px)';

/** Every Management page renders inside this rail. It owns the one live connection. */
@Component({
  selector: 'app-mgmt-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, BrandMarkComponent],
  templateUrl: './management-shell.component.html',
  styleUrls: [
    './management-shell.component.css',
    '../shared/management-base.css',
    '../shared/management-data.css',
  ],
  encapsulation: ViewEncapsulation.None,
  providers: [ManagementLiveService],
})
export class ManagementShellComponent implements OnInit, OnDestroy {
  readonly live = inject(ManagementLiveService);
  private readonly router = inject(Router);
  private readonly title = inject(Title);
  private readonly publicTitle = this.title.getTitle();
  private readonly subscriptions = new Subscription();
  private media: MediaQueryList | null = null;
  private readonly onMedia = (event: MediaQueryListEvent): void =>
    this.narrow.set(event.matches);

  readonly sections: NavSection[] = [
    {
      id: 'management',
      label: 'Management',
      items: [
        {
          path: '/management/overview',
          label: 'Overview',
          icon: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
        },
        {
          path: '/management/stories',
          label: 'Stories',
          icon: 'M5 4.5h14v15H5zM8 8.5h8M8 12h8M8 15.5h5',
        },
        {
          path: '/management/needs-review',
          label: 'Needs review',
          badge: true,
          icon: 'M4.5 13.2 6.6 6.5h10.8l2.1 6.7v4.1a1.4 1.4 0 0 1-1.4 1.4H5.9a1.4 1.4 0 0 1-1.4-1.4v-4.1ZM4.5 13.2h4a2.1 2.1 0 0 0 2 1.5h3a2.1 2.1 0 0 0 2-1.5h4',
        },
        {
          path: '/management/political-coverage',
          label: 'Political coverage',
          icon: 'M3.5 9h17v6h-17zM9.5 9v6M14.5 9v6',
        },
        {
          path: '/management/news-sources',
          label: 'News sources',
          icon: 'M12 3.5a8.5 8.5 0 1 0 0 17 8.5 8.5 0 1 0 0-17ZM3.5 12h17M12 3.5c2.4 2.3 3.6 5.1 3.6 8.5s-1.2 6.2-3.6 8.5M12 3.5C9.6 5.8 8.4 8.6 8.4 12s1.2 6.2 3.6 8.5',
        },
      ],
    },
    {
      id: 'monitoring',
      label: 'Monitoring',
      items: [
        {
          path: '/management/algorithm-performance',
          label: 'Algorithm performance',
          icon: 'M4 19.5h16M5.5 15.5l4-4.5 3.5 3 5.5-6.5',
        },
        {
          path: '/management/system-health',
          label: 'System health',
          icon: 'M3.5 12h4l2-5 4 10 2-5h5',
        },
        {
          path: '/management/recent-activity',
          label: 'Recent activity',
          icon: 'M12 3.5a8.5 8.5 0 1 0 0 17 8.5 8.5 0 1 0 0-17ZM12 7.5V12l3 2',
        },
      ],
    },
  ];

  /** One item per page. Detail routes (stories/s12) keep their item active; query strings never matter. */
  readonly activeOptions: IsActiveMatchOptions = {
    paths: 'subset',
    queryParams: 'ignored',
    matrixParams: 'ignored',
    fragment: 'ignored',
  };

  readonly pauseNote = PAUSE_NOTE;
  readonly pausedNote = PAUSED_NOTE;
  readonly readOnlyTitle = READ_ONLY_TITLE;
  readonly readOnlyNote = READ_ONLY_NOTE;

  readonly narrow = signal(false);
  private readonly collapsedPreference = signal(readCollapsed());
  /** The rail only collapses to icons on a wide screen; a narrow screen uses the menu instead. */
  readonly collapsed = computed(
    () => this.collapsedPreference() && !this.narrow(),
  );
  readonly menuOpen = signal(false);
  /** Both groups start open. The icon rail always shows every page. */
  private readonly sectionOpenState = signal<Record<string, boolean>>({
    management: true,
    monitoring: true,
  });

  readonly waiting = computed(() => this.live.counts()?.waitingForReview ?? 0);
  readonly waitingBadge = computed(() =>
    this.waiting() > 999 ? '999+' : formatCount(this.waiting()),
  );
  readonly waitingText = computed(
    () =>
      `${formatCount(this.waiting())} ${nounFor(this.waiting(), 'item')} waiting`,
  );
  readonly liveTone = computed(() => LIVE_STATE_TONE[this.live.state()]);
  readonly updatedText = computed(() => {
    const last = this.live.lastUpdated();
    if (last == null) {
      return null;
    }
    const when = relativeTime(new Date(last).toISOString(), this.live.now());
    return when === 'Just now' ? 'Updated just now' : `Updated ${when}`;
  });

  ngOnInit(): void {
    if (typeof window.matchMedia === 'function') {
      this.media = window.matchMedia(NARROW_QUERY);
      this.narrow.set(this.media.matches);
      this.media.addEventListener('change', this.onMedia);
    }
    this.live.start();
    let lastSection = sectionOf(this.router.url);
    this.subscriptions.add(
      this.router.events
        .pipe(
          filter(
            (event): event is NavigationEnd => event instanceof NavigationEnd,
          ),
        )
        .subscribe((event) => {
          const section = sectionOf(event.urlAfterRedirects);
          if (section !== lastSection) {
            lastSection = section;
            this.menuOpen.set(false);
            this.openSectionForPage(section);
            queueMicrotask(() =>
              document
                .getElementById('mgmt-main')
                ?.focus({ preventScroll: true }),
            );
          }
        }),
    );
  }

  ngOnDestroy(): void {
    this.subscriptions.unsubscribe();
    this.media?.removeEventListener('change', this.onMedia);
    this.live.stop();
    this.title.setTitle(this.publicTitle);
  }

  toggleCollapsed(): void {
    const next = !this.collapsedPreference();
    this.collapsedPreference.set(next);
    try {
      localStorage.setItem(RAIL_KEY, next ? 'collapsed' : 'open');
    } catch {
      // Storage can be blocked. The rail still toggles for this visit.
    }
  }

  toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  sectionOpen(id: string): boolean {
    return this.collapsed() || this.sectionOpenState()[id] !== false;
  }

  toggleSection(id: string): void {
    if (this.collapsed()) {
      return;
    }
    this.sectionOpenState.update((open) => ({
      ...open,
      [id]: !this.sectionOpen(id),
    }));
  }

  sectionHasWaiting(section: NavSection): boolean {
    return section.items.some((item) => item.badge);
  }

  private openSectionForPage(page: string): void {
    const group = this.sections.find((section) =>
      section.items.some((item) => item.path === `/management/${page}`),
    );
    if (!group) {
      return;
    }
    this.sectionOpenState.update((open) => ({ ...open, [group.id]: true }));
  }

  closeMenu(): void {
    this.menuOpen.set(false);
  }

  skipToMain(event: Event): void {
    event.preventDefault();
    document.getElementById('mgmt-main')?.focus();
  }
}

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(RAIL_KEY) === 'collapsed';
  } catch {
    return false;
  }
}

/** "/management/stories/s12?filter=hidden" → "stories". */
function sectionOf(url: string): string {
  const path = url.split(/[?#]/)[0];
  return path.split('/').filter((part) => part.length > 0)[1] ?? '';
}
