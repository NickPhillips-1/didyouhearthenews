import {
  AfterViewInit,
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  ElementRef,
  EventEmitter,
  Input,
  NgZone,
  OnDestroy,
  Output,
  ViewChild,
  computed,
  effect,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter } from 'rxjs';
import { AccountApiService } from '../account-api.service';
import { StoryApiService } from '../story-api.service';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { StorySummary } from '../models';
import { ThemePreference, ThemeService } from '../theme.service';
import { TopicMarkComponent } from '../topic-mark/topic-mark.component';
import {
  FOR_YOU_TOPIC_ID,
  TOPICS,
  Topic,
  toggleFollowedTopicIds,
  trendingDesks,
} from '../topics';

const COLLAPSED_KEY = 'news-rater.sidebar-collapsed';
const WIDTH_KEY = 'news-rater.sidebar-width';
const RAIL = 72;
const EXPANDED_MIN = 200;
const DEFAULT_WIDTH = 220;

/** Desktop rail starts collapsed when the reader left it that way, or the stored width is below the expanded minimum. */
export function readSidebarCollapsed(): boolean {
  if (typeof window === 'undefined') {
    return false;
  }
  if (window.innerWidth <= 860) {
    return true;
  }
  try {
    if (localStorage.getItem(COLLAPSED_KEY) === '1') {
      return true;
    }
    const raw = localStorage.getItem(WIDTH_KEY);
    if (raw == null) {
      return false;
    }
    const width = Number(raw);
    return Number.isFinite(width) && width < EXPANDED_MIN;
  } catch {
    return false;
  }
}

function readSidebarWidth(): number {
  if (typeof window === 'undefined' || window.innerWidth <= 860) {
    return DEFAULT_WIDTH;
  }
  try {
    const width = Number(localStorage.getItem(WIDTH_KEY));
    if (!Number.isFinite(width) || width < EXPANDED_MIN) {
      return DEFAULT_WIDTH;
    }
    return clampSidebarWidth(width);
  } catch {
    return DEFAULT_WIDTH;
  }
}

function clampSidebarWidth(width: number): number {
  return Math.min(sidebarMaxWidth(), Math.max(EXPANDED_MIN, Math.round(width)));
}

function sidebarMaxWidth(): number {
  if (typeof window === 'undefined') {
    return 480;
  }
  return Math.min(480, Math.max(EXPANDED_MIN, window.innerWidth - 640));
}

@Component({
  selector: 'app-sidebar',
  imports: [
    RouterLink,
    RouterLinkActive,
    BrandMarkComponent,
    TopicMarkComponent,
  ],
  templateUrl: './sidebar.component.html',
  styleUrl: './sidebar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    style: 'display: contents',
  },
})
export class SidebarComponent implements AfterViewInit, OnDestroy {
  private readonly storiesState = signal<StorySummary[]>([]);
  private readonly selectedTopicState = signal(FOR_YOU_TOPIC_ID);
  private readonly selectedSubtopicState = signal<string | null>(null);
  private readonly collapsedState = signal(false);
  private readonly searchOpenState = signal(false);

  @Input() set stories(value: StorySummary[] | null) {
    this.storiesState.set(value ?? []);
  }

  @Input() set selectedTopicId(value: string) {
    this.selectedTopicState.set(value);
  }

  @Input() set selectedSubtopicId(value: string | null) {
    this.selectedSubtopicState.set(value);
  }

  @Input() set collapsed(value: boolean) {
    this.collapsedState.set(value);
    this.publishedCollapsed = value;
  }

  @Input() set searchOpen(value: boolean) {
    this.searchOpenState.set(value);
  }

  @Output() collapsedChange = new EventEmitter<boolean>();
  @Output() resizingChange = new EventEmitter<boolean>();
  @Output() search = new EventEmitter<void>();
  @Output() sectionChange = new EventEmitter<'briefing' | 'foryou'>();

  @ViewChild('sidebar') sidebarEl?: ElementRef<HTMLElement>;
  @ViewChild('scroll') scrollEl?: ElementRef<HTMLElement>;
  @ViewChild('moreTopicsButton')
  moreTopicsButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('appearanceButton')
  appearanceButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('searchButton') searchButton?: ElementRef<HTMLButtonElement>;

  readonly forYou = TOPICS[0];
  readonly officeBranches = [
    { id: 'judicial', label: 'Judicial', path: '/office/judicial' },
    { id: 'executive', label: 'Executive', path: '/office/executive' },
    { id: 'legislative', label: 'Legislative', path: '/office/legislative' },
  ] as const;
  readonly sidebarRail = RAIL;
  readonly followingId = signal<string | null>(null);
  sidebarWidth = readSidebarWidth();
  resizing = false;
  moreTopicsOpen = false;
  appearanceOpen = false;
  whoServesOpen = false;

  private resizePointerId: number | null = null;
  private dragHandle?: HTMLElement;
  private dragCollapsed = false;
  private dragWidth: number | null = null;
  private publishedCollapsed = readSidebarCollapsed();
  private removeDocumentClick?: () => void;

  readonly reader = computed(() => this.accounts.account());
  private readonly administratorState = signal(false);
  readonly administrator = this.administratorState.asReadonly();
  readonly appearance = computed(() => this.theme.preference());
  readonly deskSectionLabel = computed(() =>
    this.reader() ? 'Following' : 'Topics',
  );
  readonly deskTopics = computed(() => {
    const reader = this.reader();
    if (!reader) {
      return TOPICS.filter(
        (topic) => topic.id !== FOR_YOU_TOPIC_ID && topic.id !== 'us',
      );
    }
    if (reader.topicIds.length === 0) {
      return [];
    }
    const wanted = new Set(reader.topicIds);
    return TOPICS.filter((topic) => wanted.has(topic.id));
  });
  readonly railTopics = computed(() => this.deskTopics());
  readonly overflowTopics = computed((): Topic[] => []);
  readonly hasMoreTopics = computed(() => this.overflowTopics().length > 0);
  readonly moreTopicCurrent = computed(() =>
    this.overflowTopics().some(
      (topic) => topic.id === this.selectedTopicState(),
    ),
  );
  readonly trendingTopics = computed(() => {
    const followed = new Set(this.reader()?.topicIds ?? []);
    return trendingDesks(this.storiesState()).filter(
      (topic) => !followed.has(topic.id),
    );
  });

  private readonly onScroll = (): void => {
    if (!this.moreTopicsOpen) {
      return;
    }
    const anchor = this.moreTopicsButton?.nativeElement;
    const scroller = this.scrollEl?.nativeElement;
    if (!anchor || !scroller) {
      this.zone.run(() => this.closeMoreTopics());
      return;
    }
    const button = anchor.getBoundingClientRect();
    const frame = scroller.getBoundingClientRect();
    const visible =
      button.bottom > frame.top + 4 && button.top < frame.bottom - 4;
    if (!visible) {
      this.zone.run(() => this.closeMoreTopics());
      return;
    }
    this.placeMoreMenu(false);
  };

  private readonly onWindowResize = (): void => {
    if (this.moreTopicsOpen) {
      this.placeMoreMenu(false);
    }
    if (this.appearanceOpen) {
      this.placeAppearanceMenu(false);
    }
    if (window.innerWidth <= 860 || this.collapsedState()) {
      return;
    }
    const next = clampSidebarWidth(this.sidebarWidth);
    if (next === this.sidebarWidth) {
      return;
    }
    this.zone.run(() => {
      this.sidebarWidth = next;
      this.changeDetector.markForCheck();
    });
  };

  private readonly onResizeMove = (event: PointerEvent): void => {
    if (!this.resizing || event.pointerId !== this.resizePointerId) {
      return;
    }
    this.applySidebarPointer(event.clientX);
    this.noteCollapsed();
    if (this.moreTopicsOpen) {
      this.placeMoreMenu(false);
    }
    if (this.appearanceOpen) {
      this.placeAppearanceMenu(false);
    }
  };

  private readonly onResizeEnd = (event: PointerEvent): void => {
    if (!this.resizing || event.pointerId !== this.resizePointerId) {
      return;
    }
    this.detachDragListeners();
    this.zone.run(() => this.finishResize());
  };

  constructor(
    private router: Router,
    private zone: NgZone,
    private changeDetector: ChangeDetectorRef,
    private theme: ThemeService,
    private accounts: AccountApiService,
    private storiesApi: StoryApiService,
  ) {
    effect((onCleanup) => {
      const reader = this.accounts.account();
      if (!reader) {
        this.administratorState.set(false);
        return;
      }
      const email = reader.email;
      const sub = this.storiesApi.managementAccess().subscribe({
        next: (access) => {
          if (this.accounts.account()?.email === email) {
            this.administratorState.set(access.signedIn && access.admin);
          }
        },
        error: () => {
          if (this.accounts.account()?.email === email) {
            this.administratorState.set(false);
          }
        },
      });
      onCleanup(() => sub.unsubscribe());
    });
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.changeDetector.markForCheck());
  }

  ngAfterViewInit(): void {
    const scroller = this.scrollEl?.nativeElement;
    this.zone.runOutsideAngular(() => {
      scroller?.addEventListener('scroll', this.onScroll, { passive: true });
      window.addEventListener('resize', this.onWindowResize);
    });
  }

  ngOnDestroy(): void {
    this.scrollEl?.nativeElement.removeEventListener('scroll', this.onScroll);
    window.removeEventListener('resize', this.onWindowResize);
    this.removeDocumentClick?.();
    this.detachDragListeners();
  }

  get collapsedNow(): boolean {
    return this.collapsedState();
  }

  get searchOpenNow(): boolean {
    return this.searchOpenState();
  }

  get selectedTopicNow(): string {
    return this.selectedTopicState();
  }

  get sidebarMax(): number {
    return sidebarMaxWidth();
  }

  get sidebarInset(): number {
    return this.collapsedState() ? RAIL : this.sidebarWidth;
  }

  get sidebarHidden(): boolean {
    return this.collapsedState() && window.innerWidth <= 860;
  }

  get officeCurrent(): boolean {
    const path = this.router.url.split('?')[0];
    return path === '/office' || path.startsWith('/office/');
  }

  get whoServesExpanded(): boolean {
    return !this.collapsedNow && (this.whoServesOpen || this.officeCurrent);
  }

  focusSearch(): void {
    this.searchButton?.nativeElement.focus();
  }

  closeMenus(): void {
    const open = this.appearanceOpen || this.moreTopicsOpen;
    this.appearanceOpen = false;
    this.moreTopicsOpen = false;
    this.releaseDocumentClick();
    if (open) {
      this.changeDetector.markForCheck();
    }
  }

  /** Escape closes More, then Appearance, then the mobile drawer. */
  dismissEscape(): boolean {
    if (this.moreTopicsOpen) {
      this.closeMoreTopics(true);
      return true;
    }
    if (this.appearanceOpen) {
      this.appearanceOpen = false;
      this.releaseDocumentClick();
      this.appearanceButton?.nativeElement.focus();
      this.changeDetector.markForCheck();
      return true;
    }
    if (!this.collapsedState() && window.innerWidth <= 860) {
      this.collapsedChange.emit(true);
      return true;
    }
    return false;
  }

  selectForYou(): void {
    this.selectTopic(this.forYou);
  }

  openSearch(): void {
    this.search.emit();
  }

  toggleSidebar(): void {
    this.appearanceOpen = false;
    this.closeMoreTopics();
    const collapsed = !this.collapsedState();
    this.collapsedChange.emit(collapsed);
    this.persist(collapsed);
  }

  closeOverlay(): void {
    this.collapsedChange.emit(true);
    this.closeMoreTopics();
  }

  closeIfOverlay(): void {
    if (!this.collapsedState() && window.innerWidth <= 860) {
      this.collapsedChange.emit(true);
    }
  }

  selectTopic(topic: Topic): void {
    this.sectionChange.emit(
      topic.id === FOR_YOU_TOPIC_ID ? 'foryou' : 'briefing',
    );
    this.closeIfOverlay();
    if (
      topic.id !== FOR_YOU_TOPIC_ID &&
      topic.id === this.selectedTopicState() &&
      this.selectedSubtopicState()
    ) {
      void this.router.navigate(['/'], { queryParams: { topic: topic.id } });
      return;
    }
    const clear =
      topic.id === FOR_YOU_TOPIC_ID || topic.id === this.selectedTopicState();
    void this.router.navigate(['/'], {
      queryParams: clear ? {} : { topic: topic.id },
    });
  }

  selectOverflowTopic(topic: Topic): void {
    this.closeMoreTopics();
    this.selectTopic(topic);
  }

  followFromTrending(topic: Topic, event: Event): void {
    event.stopPropagation();
    const reader = this.reader();
    if (!reader) {
      void this.router.navigate(['/signup']);
      return;
    }
    this.saveFollowedDesks(
      toggleFollowedTopicIds(reader.topicIds, topic.id),
      topic.id,
    );
  }

  unfollowDesk(topic: Topic, event: Event): void {
    event.stopPropagation();
    const reader = this.reader();
    if (!reader) {
      return;
    }
    this.saveFollowedDesks(
      toggleFollowedTopicIds(reader.topicIds, topic.id),
      topic.id,
    );
  }

  goToAccount(): void {
    this.appearanceOpen = false;
    this.closeMoreTopics();
    this.closeIfOverlay();
  }

  toggleWhoServes(event: Event): void {
    event.stopPropagation();
    if (this.collapsedState()) {
      void this.router.navigateByUrl('/office');
      this.closeIfOverlay();
      return;
    }
    this.whoServesOpen = !(this.whoServesOpen || this.officeCurrent);
    this.changeDetector.markForCheck();
  }

  toggleMoreTopics(event: Event): void {
    event.stopPropagation();
    if (this.moreTopicsOpen) {
      this.closeMoreTopics();
      return;
    }
    this.appearanceOpen = false;
    this.moreTopicsOpen = true;
    this.armDocumentClick();
    this.changeDetector.detectChanges();
    this.zone.runOutsideAngular(() => {
      requestAnimationFrame(() => this.placeMoreMenu(true));
    });
  }

  onMoreTopicsFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (!(next instanceof Node)) {
      return;
    }
    if (this.moreTopicsButton?.nativeElement.contains(next)) {
      return;
    }
    if (document.getElementById('more-topics-menu')?.contains(next)) {
      return;
    }
    this.closeMoreTopics();
  }

  onMoreTopicsKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
      return;
    }
    const buttons = Array.from(
      document.querySelectorAll<HTMLButtonElement>(
        '#more-topics-menu .more-topics-option',
      ),
    );
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (index < 0) {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowDown' ? 1 : -1;
    buttons[(index + delta + buttons.length) % buttons.length]?.focus();
  }

  toggleAppearance(): void {
    this.closeMoreTopics();
    this.appearanceOpen = !this.appearanceOpen;
    if (!this.appearanceOpen) {
      this.releaseDocumentClick();
      return;
    }
    this.armDocumentClick();
    this.changeDetector.detectChanges();
    this.zone.runOutsideAngular(() => {
      requestAnimationFrame(() => this.placeAppearanceMenu(true));
    });
  }

  chooseAppearance(preference: ThemePreference): void {
    this.theme.setPreference(preference);
  }

  armAppearance(event: Event, preference: ThemePreference): void {
    // Safari blurs the open menu on press and drops the click that follows.
    // Apply the choice on press and leave the menu open.
    event.stopPropagation();
    this.theme.setPreference(preference);
  }

  onAppearanceFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (!(next instanceof Node)) {
      return;
    }
    if (this.appearanceButton?.nativeElement.contains(next)) {
      return;
    }
    if (document.getElementById('appearance-menu')?.contains(next)) {
      return;
    }
    this.appearanceOpen = false;
    this.releaseDocumentClick();
  }

  onAppearanceKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
      return;
    }
    const buttons = Array.from(
      document.querySelectorAll<HTMLButtonElement>('.appearance-option'),
    );
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (index < 0) {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowDown' ? 1 : -1;
    buttons[(index + delta + buttons.length) % buttons.length]?.focus();
  }

  startSidebarResize(event: PointerEvent): void {
    if (event.button !== 0 || window.innerWidth <= 860) {
      return;
    }
    event.preventDefault();
    const handle = event.currentTarget as HTMLElement;
    handle.setPointerCapture(event.pointerId);
    this.resizePointerId = event.pointerId;
    this.resizing = true;
    this.sidebarEl?.nativeElement.classList.add('is-resizing');
    this.resizingChange.emit(true);
    this.dragHandle = handle;
    this.zone.runOutsideAngular(() => {
      handle.addEventListener('pointermove', this.onResizeMove);
      handle.addEventListener('pointerup', this.onResizeEnd);
      handle.addEventListener('pointercancel', this.onResizeEnd);
    });
    this.applySidebarPointer(event.clientX);
    this.noteCollapsed();
  }

  onSidebarResizeKey(event: KeyboardEvent): void {
    if (window.innerWidth <= 860) {
      return;
    }
    if (this.collapsedState()) {
      if (event.key !== 'ArrowRight') {
        return;
      }
      event.preventDefault();
      this.sidebarWidth = clampSidebarWidth(
        Math.max(this.sidebarWidth, EXPANDED_MIN),
      );
      this.collapsedChange.emit(false);
      this.persist(false);
      return;
    }
    const step = event.shiftKey ? 48 : 16;
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowLeft' ? -step : step;
    const next = this.sidebarWidth + delta;
    if (next < EXPANDED_MIN) {
      this.collapsedChange.emit(true);
      this.persist(true);
      return;
    }
    this.sidebarWidth = clampSidebarWidth(next);
    this.persist(false);
  }

  private saveFollowedDesks(topicIds: string[], topicId: string): void {
    if (this.followingId()) {
      return;
    }
    this.followingId.set(topicId);
    this.accounts.onboarding(topicIds).subscribe({
      next: () => {
        this.followingId.set(null);
        if (this.moreTopicsOpen && !this.hasMoreTopics()) {
          this.closeMoreTopics();
        }
        this.changeDetector.markForCheck();
      },
      error: () => {
        this.followingId.set(null);
        this.changeDetector.markForCheck();
      },
    });
  }

  private closeMoreTopics(returnFocus = false): void {
    if (!this.moreTopicsOpen) {
      this.releaseDocumentClick();
      return;
    }
    this.moreTopicsOpen = false;
    this.releaseDocumentClick();
    if (returnFocus) {
      this.moreTopicsButton?.nativeElement.focus();
    }
    this.changeDetector.markForCheck();
  }

  private placeMoreMenu(focusEntry: boolean): void {
    if (!this.moreTopicsOpen) {
      return;
    }
    const menu = document.getElementById('more-topics-menu');
    const anchor = this.moreTopicsButton?.nativeElement;
    if (!menu || !anchor) {
      return;
    }
    this.placeFlyout(menu, anchor);
    if (!focusEntry) {
      return;
    }
    const current = menu.querySelector<HTMLButtonElement>(
      '[aria-current="true"]',
    );
    const first = menu.querySelector<HTMLButtonElement>('.more-topics-option');
    (current ?? first)?.focus();
  }

  private placeAppearanceMenu(focusEntry: boolean): void {
    if (!this.appearanceOpen) {
      return;
    }
    const menu = document.getElementById('appearance-menu');
    const anchor = this.appearanceButton?.nativeElement;
    if (!menu || !anchor) {
      return;
    }
    this.placeFlyout(menu, anchor);
    if (!focusEntry) {
      return;
    }
    document.getElementById(`appearance-${this.appearance()}`)?.focus();
  }

  /** Side flyout, bottom-aligned with the button. Drops above the button when the rail has no room. */
  private placeFlyout(menu: HTMLElement, anchor: HTMLElement): void {
    const rect = anchor.getBoundingClientRect();
    const sidebar = this.sidebarEl?.nativeElement.getBoundingClientRect();
    const margin = 8;
    const tabBar = window.innerWidth <= 860 ? 64 : 0;
    const width = menu.offsetWidth;
    const height = menu.offsetHeight;
    const sidebarRight = sidebar?.right ?? rect.right;
    const roomRight = window.innerWidth - sidebarRight - margin;
    const bottomLimit = window.innerHeight - tabBar - margin;
    let left = sidebarRight + margin;
    let top = rect.bottom - height;
    let menuWidth: number | null = null;
    if (roomRight < width) {
      const sidebarLeft = sidebar?.left ?? margin;
      menuWidth = Math.max(width, Math.round((sidebar?.width ?? width) - 24));
      left = Math.max(margin, sidebarLeft + 12);
      if (left + menuWidth > window.innerWidth - margin) {
        left = Math.max(margin, window.innerWidth - margin - menuWidth);
      }
      top = rect.top - margin - height;
    }
    if (top < margin) {
      top = margin;
    }
    if (top + height > bottomLimit) {
      top = Math.max(margin, bottomLimit - height);
    }
    menu.style.top = `${top}px`;
    menu.style.left = `${left}px`;
    if (menuWidth == null) {
      menu.style.removeProperty('width');
    } else {
      menu.style.width = `${menuWidth}px`;
    }
    menu.classList.add('is-placed');
  }

  private applySidebarPointer(clientX: number): void {
    const el = this.sidebarEl?.nativeElement;
    if (!el) {
      return;
    }
    const left = el.getBoundingClientRect().left;
    const width = Math.round(clientX - left);
    if (width < EXPANDED_MIN) {
      el.classList.add('is-collapsed');
      this.dragCollapsed = true;
      this.dragWidth = null;
      return;
    }
    const next = clampSidebarWidth(width);
    el.classList.remove('is-collapsed');
    el.style.setProperty('--sidebar-width', `${next}px`);
    this.dragCollapsed = false;
    this.dragWidth = next;
    this.sidebarWidth = next;
  }

  /** Collapse is a class change, so it is published once when the drag crosses the rail. */
  private noteCollapsed(): void {
    if (this.dragCollapsed === this.publishedCollapsed) {
      return;
    }
    this.publishedCollapsed = this.dragCollapsed;
    const emit = (): void => this.collapsedChange.emit(this.dragCollapsed);
    if (NgZone.isInAngularZone()) {
      emit();
      return;
    }
    this.zone.run(emit);
  }

  private finishResize(): void {
    this.resizing = false;
    this.resizePointerId = null;
    this.sidebarEl?.nativeElement.classList.remove('is-resizing');
    this.resizingChange.emit(false);
    if (this.dragCollapsed) {
      if (!this.publishedCollapsed) {
        this.publishedCollapsed = true;
        this.collapsedChange.emit(true);
      }
      this.persist(true);
    } else if (this.dragWidth != null) {
      this.sidebarWidth = this.dragWidth;
      if (this.publishedCollapsed) {
        this.publishedCollapsed = false;
        this.collapsedChange.emit(false);
      }
      this.persist(false);
    }
    this.dragWidth = null;
    this.changeDetector.markForCheck();
  }

  private detachDragListeners(): void {
    const handle = this.dragHandle;
    if (!handle) {
      return;
    }
    handle.removeEventListener('pointermove', this.onResizeMove);
    handle.removeEventListener('pointerup', this.onResizeEnd);
    handle.removeEventListener('pointercancel', this.onResizeEnd);
    this.dragHandle = undefined;
  }

  private armDocumentClick(): void {
    if (this.removeDocumentClick) {
      return;
    }
    setTimeout(() => {
      if (
        (!this.moreTopicsOpen && !this.appearanceOpen) ||
        this.removeDocumentClick
      ) {
        return;
      }
      this.zone.runOutsideAngular(() => {
        const handler = (event: MouseEvent): void => {
          this.zone.run(() => this.onDocumentClick(event));
        };
        document.addEventListener('click', handler);
        this.removeDocumentClick = () =>
          document.removeEventListener('click', handler);
      });
    });
  }

  private releaseDocumentClick(): void {
    if (
      this.moreTopicsOpen ||
      this.appearanceOpen ||
      !this.removeDocumentClick
    ) {
      return;
    }
    this.removeDocumentClick();
    this.removeDocumentClick = undefined;
  }

  private onDocumentClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (this.appearanceOpen) {
      this.appearanceOpen = false;
    }
    if (this.moreTopicsOpen) {
      const menu = document.getElementById('more-topics-menu');
      const button = this.moreTopicsButton?.nativeElement;
      if (!(target && (menu?.contains(target) || button?.contains(target)))) {
        this.moreTopicsOpen = false;
      }
    }
    this.releaseDocumentClick();
    this.changeDetector.markForCheck();
  }

  private persist(collapsed: boolean): void {
    if (typeof window === 'undefined' || window.innerWidth <= 860) {
      return;
    }
    try {
      if (collapsed) {
        localStorage.setItem(COLLAPSED_KEY, '1');
        return;
      }
      localStorage.removeItem(COLLAPSED_KEY);
      localStorage.setItem(WIDTH_KEY, String(this.sidebarWidth));
    } catch {
      // Storage can be blocked.
    }
  }
}
