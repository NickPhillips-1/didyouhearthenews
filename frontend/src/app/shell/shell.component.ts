import { ChangeDetectorRef, Component, ElementRef, HostListener, OnDestroy, OnInit, ViewChild, effect } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../account-api.service';
import { StoryApiService } from '../story-api.service';
import { ThemePreference, ThemeService } from '../theme.service';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { TopicMarkComponent } from '../topic-mark/topic-mark.component';
import { OnboardingDialogComponent } from '../onboarding-dialog/onboarding-dialog.component';
import { SearchPanelComponent } from '../search-panel/search-panel.component';
import { Account, StorySummary } from '../models';
import { FOR_YOU_TOPIC_ID, findSubtopic, toggleFollowedTopicIds, TOPICS, Topic, trendingDesks } from '../topics';

@Component({
    selector: 'app-shell',
    imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive, SearchPanelComponent, BrandMarkComponent, TopicMarkComponent, OnboardingDialogComponent],
    templateUrl: './shell.component.html',
    styleUrl: './shell.component.css'
})
export class ShellComponent implements OnInit, OnDestroy {
  title = 'Did you hear the news';
  today = new Date();
  readonly topics = TOPICS;
  readonly footerColumns: { label: string; topics: Topic[] }[] = [
    { label: 'News', topics: TOPICS.slice(0, 5) },
    { label: 'Ideas', topics: TOPICS.slice(5, 10) },
    { label: 'Life', topics: TOPICS.slice(10) }
  ];
  selectedTopicId = FOR_YOU_TOPIC_ID;
  selectedSubtopicId: string | null = null;
  searchOpen = false;
  mobileSection: 'briefing' | 'foryou' = 'briefing';
  private sidebarIsCollapsed = typeof window !== 'undefined' && window.innerWidth <= 860;
  railTipLabel: string | null = null;
  railTipTop = 0;
  railTipLeft = 0;
  private railTipEl: HTMLElement | null = null;
  private readonly railTipSelector = '.sidebar-brand, .sidebar-link, .sidebar-search, .sidebar-auth, .account-button, .appearance-button, .sidebar-toggle';
  readonly sidebarRail = 72;
  readonly sidebarExpandedMin = 200;
  sidebarWidth = 220;
  sidebarResizing = false;
  moreTopicsOpen = false;
  moreMenuPlaced = false;
  moreMenuTop = 0;
  moreMenuLeft = 0;
  moreMenuWidth: number | null = null;
  appearanceOpen = false;
  stories: StorySummary[] = [];
  followingId: string | null = null;
  @ViewChild('sidebar') sidebarEl?: ElementRef<HTMLElement>;
  @ViewChild('moreTopicsButton') moreTopicsButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('appearanceButton') appearanceButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('searchButton') searchButton?: ElementRef<HTMLButtonElement>;
  @ViewChild(SearchPanelComponent) searchPanel?: SearchPanelComponent;
  private resizePointerId: number | null = null;
  private readonly sidebarWidthKey = 'news-rater.sidebar-width';
  private readonly sidebarCollapsedKey = 'news-rater.sidebar-collapsed';
  private querySub?: Subscription;
  private storiesSub?: Subscription;

  constructor(
    private router: Router,
    private route: ActivatedRoute,
    private changeDetector: ChangeDetectorRef,
    private theme: ThemeService,
    private accounts: AccountApiService,
    private storiesApi: StoryApiService
  ) {
    effect(() => {
      if (!this.onboardingOpen) {
        return;
      }
      if (!this.searchOpen && !this.moreTopicsOpen && !this.appearanceOpen) {
        return;
      }
      this.searchOpen = false;
      this.appearanceOpen = false;
      this.closeMoreTopics();
      this.changeDetector.markForCheck();
    });
  }

  ngOnInit(): void {
    this.restoreSidebarWidth();
    this.storiesSub = this.storiesApi.list().subscribe({
      next: (stories) => {
        this.stories = stories;
      },
      error: () => {
        this.stories = [];
      }
    });
    this.querySub = this.route.queryParamMap.subscribe((params) => {
      const id = params.get('topic');
      this.selectedTopicId = TOPICS.some((topic) => topic.id === id) ? id! : FOR_YOU_TOPIC_ID;
      this.selectedSubtopicId = findSubtopic(this.selectedTopicId, params.get('subtopic'))?.id ?? null;
      if (id && id !== FOR_YOU_TOPIC_ID && this.selectedTopicId === id) {
        this.mobileSection = 'briefing';
      }
    });
  }

  ngOnDestroy(): void {
    this.querySub?.unsubscribe();
    this.storiesSub?.unsubscribe();
  }

  get sidebarCollapsed(): boolean {
    return this.sidebarIsCollapsed;
  }

  set sidebarCollapsed(collapsed: boolean) {
    this.sidebarIsCollapsed = collapsed;
    if (!collapsed) {
      this.clearRailTip();
    }
  }

  get reader(): Account | null {
    return this.accounts.account();
  }

  get onboardingOpen(): boolean {
    const account = this.reader;
    return this.accounts.settled() && !!account && account.onboarding !== 'done';
  }

  get onboardingStep(): 'choose' | 'ready' {
    return this.reader?.onboarding === 'ready' ? 'ready' : 'choose';
  }

  get onboardingTopicIds(): string[] {
    return this.reader?.topicIds ?? [];
  }

  get forYouTopic(): Topic {
    return this.topics[0];
  }

  get deskSectionLabel(): string {
    return this.reader ? 'Following' : 'Topics';
  }

  get railTopics(): Topic[] {
    return this.deskTopics().slice(0, 5);
  }

  get overflowTopics(): Topic[] {
    return this.deskTopics().slice(5);
  }

  get hasMoreTopics(): boolean {
    return this.overflowTopics.length > 0;
  }

  get trendingTopics(): Topic[] {
    const followed = new Set(this.reader?.topicIds ?? []);
    return trendingDesks(this.stories).filter((topic) => !followed.has(topic.id));
  }

  followTrendingName(topic: Topic): string {
    return `Follow ${topic.label} in Trending`;
  }

  unfollowName(topic: Topic): string {
    return `Unfollow ${topic.label}`;
  }

  followFromTrending(topic: Topic, event: Event): void {
    event.stopPropagation();
    if (!this.reader) {
      void this.router.navigate(['/signup']);
      return;
    }
    this.saveFollowedDesks(toggleFollowedTopicIds(this.reader.topicIds, topic.id), topic.id);
  }

  unfollowDesk(topic: Topic, event: Event): void {
    event.stopPropagation();
    if (!this.reader) {
      return;
    }
    this.saveFollowedDesks(toggleFollowedTopicIds(this.reader.topicIds, topic.id), topic.id);
  }

  get moreTopicCurrent(): boolean {
    return this.overflowTopics.some((topic) => topic.id === this.selectedTopicId);
  }

  get appearance(): ThemePreference {
    return this.theme.preference();
  }

  toggleAppearance(): void {
    this.closeMoreTopics();
    this.appearanceOpen = !this.appearanceOpen;
    if (this.appearanceOpen) {
      this.clearRailTip();
    }
    if (!this.appearanceOpen) {
      return;
    }
    const id = `appearance-${this.appearance}`;
    requestAnimationFrame(() => document.getElementById(id)?.focus());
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
    const root = event.currentTarget as HTMLElement;
    if (!(next instanceof Node) || root.contains(next)) {
      return;
    }
    this.appearanceOpen = false;
  }

  onAppearanceKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
      return;
    }
    const buttons = Array.from(document.querySelectorAll<HTMLButtonElement>('.appearance-option'));
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (index < 0) {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowDown' ? 1 : -1;
    buttons[(index + delta + buttons.length) % buttons.length]?.focus();
  }

  get briefingCurrent(): boolean {
    return this.mobileSection === 'briefing' && !this.tabBlocked();
  }

  get forYouCurrent(): boolean {
    return this.mobileSection === 'foryou' && !this.tabBlocked();
  }

  get loginCurrent(): boolean {
    return this.routePath() === '/login' && !this.searchOpen && !this.overlayOpen();
  }

  get accountCurrent(): boolean {
    return this.routePath() === '/account' && !this.searchOpen && !this.overlayOpen();
  }

  get moreCurrent(): boolean {
    return this.overlayOpen();
  }

  get sidebarHidden(): boolean {
    return this.sidebarCollapsed && window.innerWidth <= 860;
  }

  showBriefing(): void {
    this.mobileSection = 'briefing';
    this.dismissMobileLayers();
  }

  showForYou(): void {
    this.dismissMobileLayers();
    this.selectTopic(this.forYouTopic);
  }

  showLogin(): void {
    this.dismissMobileLayers();
  }

  goToAccount(): void {
    this.appearanceOpen = false;
    this.closeMoreTopics();
    this.dismissMobileLayers();
  }

  toggleMoreTopics(event: Event): void {
    event.stopPropagation();
    if (this.moreTopicsOpen) {
      this.closeMoreTopics();
      return;
    }
    this.appearanceOpen = false;
    this.clearRailTip();
    this.moreMenuPlaced = false;
    this.moreTopicsOpen = true;
    requestAnimationFrame(() => this.placeMoreMenu(true));
  }

  closeMoreTopics(returnFocus = false): void {
    if (!this.moreTopicsOpen) {
      return;
    }
    this.moreTopicsOpen = false;
    this.moreMenuPlaced = false;
    this.moreMenuWidth = null;
    if (returnFocus) {
      this.moreTopicsButton?.nativeElement.focus();
    }
  }

  selectOverflowTopic(topic: Topic): void {
    this.closeMoreTopics();
    this.selectTopic(topic);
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
    const buttons = Array.from(document.querySelectorAll<HTMLButtonElement>('#more-topics-menu .more-topics-option'));
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (index < 0) {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowDown' ? 1 : -1;
    buttons[(index + delta + buttons.length) % buttons.length]?.focus();
  }

  onSidebarScroll(): void {
    this.moveRailTip();
    if (!this.moreTopicsOpen) {
      return;
    }
    const anchor = this.moreTopicsButton?.nativeElement;
    const scroller = anchor?.closest('.sidebar-scroll');
    if (!anchor || !scroller) {
      this.closeMoreTopics();
      return;
    }
    const button = anchor.getBoundingClientRect();
    const frame = scroller.getBoundingClientRect();
    const visible = button.bottom > frame.top + 4 && button.top < frame.bottom - 4;
    if (!visible) {
      this.closeMoreTopics();
      return;
    }
    this.placeMoreMenu(false);
  }

  toggleMore(): void {
    if (this.searchOpen) {
      this.closeSearch();
    }
    this.appearanceOpen = false;
    this.closeMoreTopics();
    if (window.innerWidth > 860) {
      return;
    }
    this.sidebarCollapsed = !this.sidebarCollapsed;
  }

  openSearch(): void {
    if (this.onboardingOpen) {
      return;
    }
    this.appearanceOpen = false;
    this.closeMoreTopics();
    if (this.overlayOpen()) {
      this.sidebarCollapsed = true;
    }
    this.searchOpen = true;
    document.body.style.overflow = 'hidden';
  }

  closeSearch(): void {
    if (!this.searchOpen) {
      return;
    }
    this.searchOpen = false;
    document.body.style.overflow = '';
    if (window.innerWidth > 860) {
      this.searchButton?.nativeElement.focus();
    }
  }

  get sidebarMax(): number {
    if (typeof window === 'undefined') {
      return 480;
    }
    return Math.min(480, Math.max(this.sidebarExpandedMin, window.innerWidth - 640));
  }

  get sidebarInset(): number {
    return this.sidebarCollapsed ? this.sidebarRail : this.sidebarWidth;
  }

  toggleSidebar(): void {
    this.appearanceOpen = false;
    this.closeMoreTopics();
    this.sidebarCollapsed = !this.sidebarCollapsed;
    this.persistSidebarState();
  }

  @HostListener('window:resize')
  onWindowResize(): void {
    if (this.moreTopicsOpen) {
      this.placeMoreMenu(false);
    }
    if (window.innerWidth <= 860) {
      return;
    }
    if (!this.sidebarCollapsed) {
      this.sidebarWidth = this.clampSidebarWidth(this.sidebarWidth);
    }
  }

  startSidebarResize(event: PointerEvent): void {
    if (event.button !== 0 || window.innerWidth <= 860) {
      return;
    }
    event.preventDefault();
    const handle = event.currentTarget as HTMLElement;
    handle.setPointerCapture(event.pointerId);
    this.resizePointerId = event.pointerId;
    this.sidebarResizing = true;
    this.applySidebarPointer(event.clientX);
  }

  moveSidebarResize(event: PointerEvent): void {
    if (!this.sidebarResizing || event.pointerId !== this.resizePointerId) {
      return;
    }
    this.applySidebarPointer(event.clientX);
    if (this.moreTopicsOpen) {
      this.placeMoreMenu(false);
    }
  }

  endSidebarResize(event: PointerEvent): void {
    if (!this.sidebarResizing || event.pointerId !== this.resizePointerId) {
      return;
    }
    this.sidebarResizing = false;
    this.resizePointerId = null;
    this.persistSidebarState();
  }

  onSidebarResizeKey(event: KeyboardEvent): void {
    if (window.innerWidth <= 860) {
      return;
    }
    if (this.sidebarCollapsed) {
      if (event.key !== 'ArrowRight') {
        return;
      }
      event.preventDefault();
      this.sidebarCollapsed = false;
      this.sidebarWidth = this.clampSidebarWidth(Math.max(this.sidebarWidth, this.sidebarExpandedMin));
      this.persistSidebarState();
      return;
    }
    const step = event.shiftKey ? 48 : 16;
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
      return;
    }
    event.preventDefault();
    const delta = event.key === 'ArrowLeft' ? -step : step;
    const next = this.sidebarWidth + delta;
    if (next < this.sidebarExpandedMin) {
      this.sidebarCollapsed = true;
      this.persistSidebarState();
      return;
    }
    this.sidebarWidth = this.clampSidebarWidth(next);
    this.persistSidebarState();
  }

  selectTopic(topic: Topic): void {
    this.mobileSection = topic.id === FOR_YOU_TOPIC_ID ? 'foryou' : 'briefing';
    this.closeIfOverlay();
    if (topic.id !== FOR_YOU_TOPIC_ID && topic.id === this.selectedTopicId && this.selectedSubtopicId) {
      this.router.navigate(['/'], { queryParams: { topic: topic.id } });
      return;
    }
    const clear = topic.id === FOR_YOU_TOPIC_ID || topic.id === this.selectedTopicId;
    this.router.navigate(['/'], {
      queryParams: clear ? {} : { topic: topic.id }
    });
  }

  topicQuery(topic: Topic): { topic: string } | null {
    return topic.id === FOR_YOU_TOPIC_ID ? null : { topic: topic.id };
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    if (this.appearanceOpen) {
      this.appearanceOpen = false;
    }
    if (!this.moreTopicsOpen) {
      return;
    }
    const target = event.target as Node | null;
    const menu = document.getElementById('more-topics-menu');
    const button = this.moreTopicsButton?.nativeElement;
    if (target && (menu?.contains(target) || button?.contains(target))) {
      return;
    }
    this.closeMoreTopics();
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    if (this.onboardingOpen) {
      return;
    }
    if (this.searchOpen) {
      if (this.searchPanel) {
        this.searchPanel.close();
      } else {
        this.closeSearch();
      }
      return;
    }
    if (this.moreTopicsOpen) {
      this.closeMoreTopics(true);
      return;
    }
    if (this.appearanceOpen) {
      this.appearanceOpen = false;
      this.appearanceButton?.nativeElement.focus();
      return;
    }
    if (this.overlayOpen()) {
      this.sidebarCollapsed = true;
    }
  }

  closeIfOverlay(): void {
    if (this.overlayOpen()) {
      this.sidebarCollapsed = true;
    }
  }

  showRailTip(event: Event): void {
    if (!this.sidebarCollapsed || window.innerWidth <= 860 || !this.sidebarEl) {
      return;
    }
    const el = (event.target as Element | null)?.closest<HTMLElement>(this.railTipSelector);
    if (!el || el.closest('.appearance-menu')) {
      return;
    }
    if (event.type === 'focusin' && !el.matches(':focus-visible')) {
      return;
    }
    if (el.classList.contains('appearance-button') && this.appearanceOpen) {
      this.clearRailTip();
      return;
    }
    if (el.classList.contains('sidebar-more') && this.moreTopicsOpen) {
      this.clearRailTip();
      return;
    }
    if (el === this.railTipEl) {
      return;
    }
    const label = this.railTipText(el);
    if (!label) {
      return;
    }
    this.railTipEl = el;
    this.railTipLabel = label;
    this.positionRailTip(el);
  }

  hideRailTip(event: Event): void {
    const el = this.railTipEl;
    if (!el) {
      return;
    }
    const related = (event as FocusEvent).relatedTarget as Node | null;
    if (related && el.contains(related)) {
      return;
    }
    if (event.type === 'pointerout' && el.matches(':focus-visible')) {
      return;
    }
    if (event.type === 'focusout' && el.matches(':hover')) {
      return;
    }
    const from = (event.target as Element | null)?.closest<HTMLElement>(this.railTipSelector);
    if (from && from !== el) {
      return;
    }
    this.clearRailTip();
  }

  moveRailTip(): void {
    if (this.railTipEl) {
      this.positionRailTip(this.railTipEl);
    }
  }

  private overlayOpen(): boolean {
    return !this.sidebarCollapsed && window.innerWidth <= 860;
  }

  private routePath(): string {
    return this.router.url.split(/[?#]/)[0];
  }

  private tabBlocked(): boolean {
    const path = this.routePath();
    return this.searchOpen || this.overlayOpen() || path === '/login' || path === '/signup' || path === '/rating-system' || path === '/account';
  }

  private dismissMobileLayers(): void {
    if (this.searchOpen) {
      this.closeSearch();
    }
    this.closeIfOverlay();
  }

  private positionRailTip(el: HTMLElement): void {
    const sidebar = this.sidebarEl?.nativeElement.getBoundingClientRect();
    if (!sidebar) {
      return;
    }
    const rect = el.getBoundingClientRect();
    this.railTipTop = rect.top - sidebar.top + rect.height / 2;
    this.railTipLeft = rect.right - sidebar.left + 12;
  }

  private railTipText(el: HTMLElement): string | null {
    if (el.classList.contains('appearance-button')) {
      return 'Appearance';
    }
    if (el.classList.contains('sidebar-toggle')) {
      return 'Expand sidebar';
    }
    if (el.classList.contains('sidebar-brand')) {
      return 'Did you hear the news';
    }
    const label = el.querySelector('.sidebar-label, .sidebar-search-label, .sidebar-auth-label, .account-label');
    const text = label?.textContent?.trim();
    return text ? text : null;
  }

  private clearRailTip(): void {
    this.railTipEl = null;
    this.railTipLabel = null;
  }

  private saveFollowedDesks(topicIds: string[], topicId: string): void {
    if (this.followingId) {
      return;
    }
    this.followingId = topicId;
    this.accounts.onboarding(topicIds).subscribe({
      next: () => {
        this.followingId = null;
        if (this.moreTopicsOpen && !this.hasMoreTopics) {
          this.closeMoreTopics();
        }
      },
      error: () => {
        this.followingId = null;
      }
    });
  }

  private deskTopics(): Topic[] {
    if (this.reader) {
      const ids = this.reader.topicIds;
      if (ids.length === 0) {
        return [];
      }
      const wanted = new Set(ids);
      return this.topics.filter((topic) => wanted.has(topic.id));
    }
    return this.topics.filter((topic) => topic.id !== FOR_YOU_TOPIC_ID && topic.id !== 'us');
  }

  private placeMoreMenu(focusEntry: boolean): void {
    if (!this.moreTopicsOpen) {
      return;
    }
    this.changeDetector.detectChanges();
    const menu = document.getElementById('more-topics-menu');
    const anchor = this.moreTopicsButton?.nativeElement;
    if (!menu || !anchor) {
      return;
    }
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
    this.moreMenuTop = top;
    this.moreMenuLeft = left;
    this.moreMenuWidth = menuWidth;
    this.moreMenuPlaced = true;
    this.changeDetector.detectChanges();
    if (!focusEntry) {
      return;
    }
    const current = menu.querySelector<HTMLButtonElement>('[aria-current="true"]');
    const first = menu.querySelector<HTMLButtonElement>('.more-topics-option');
    (current ?? first)?.focus();
  }

  private applySidebarPointer(clientX: number): void {
    const left = this.sidebarEl?.nativeElement.getBoundingClientRect().left ?? 0;
    const width = Math.round(clientX - left);
    if (width < this.sidebarExpandedMin) {
      this.sidebarCollapsed = true;
      return;
    }
    this.sidebarCollapsed = false;
    this.sidebarWidth = this.clampSidebarWidth(width);
  }

  private clampSidebarWidth(width: number): number {
    return Math.min(this.sidebarMax, Math.max(this.sidebarExpandedMin, Math.round(width)));
  }

  private restoreSidebarWidth(): void {
    if (typeof window === 'undefined' || window.innerWidth <= 860) {
      return;
    }
    try {
      if (localStorage.getItem(this.sidebarCollapsedKey) === '1') {
        this.sidebarCollapsed = true;
      }
      const raw = localStorage.getItem(this.sidebarWidthKey);
      if (raw == null) {
        return;
      }
      const width = Number(raw);
      if (!Number.isFinite(width)) {
        return;
      }
      if (width < this.sidebarExpandedMin) {
        this.sidebarCollapsed = true;
        return;
      }
      this.sidebarWidth = this.clampSidebarWidth(width);
    } catch {
      // Storage can be blocked.
    }
  }

  private persistSidebarState(): void {
    if (typeof window === 'undefined' || window.innerWidth <= 860) {
      return;
    }
    try {
      if (this.sidebarCollapsed) {
        localStorage.setItem(this.sidebarCollapsedKey, '1');
        return;
      }
      localStorage.removeItem(this.sidebarCollapsedKey);
      localStorage.setItem(this.sidebarWidthKey, String(this.sidebarWidth));
    } catch {
      // Storage can be blocked.
    }
  }

}
