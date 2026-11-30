import { ChangeDetectorRef, Component, ElementRef, HostListener, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Subscription } from 'rxjs';
import { ThemePreference, ThemeService } from '../theme.service';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { TopicMarkComponent } from '../topic-mark/topic-mark.component';
import { SearchPanelComponent } from '../search-panel/search-panel.component';
import { FOR_YOU_TOPIC_ID, findSubtopic, TOPICS, Subtopic, Topic } from '../topics';

@Component({
    selector: 'app-shell',
    imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive, SearchPanelComponent, BrandMarkComponent, TopicMarkComponent],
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
  openTopicId: string | null = null;
  panelTop = 0;
  panelLeft = 0;
  searchOpen = false;
  mobileSection: 'briefing' | 'foryou' = 'briefing';
  private sidebarIsCollapsed = typeof window !== 'undefined' && window.innerWidth <= 860;
  railTipLabel: string | null = null;
  railTipTop = 0;
  railTipLeft = 0;
  private railTipEl: HTMLElement | null = null;
  private readonly railTipSelector = '.sidebar-brand, .sidebar-link, .sidebar-search, .sidebar-auth, .appearance-button, .sidebar-toggle';
  readonly sidebarRail = 72;
  readonly sidebarExpandedMin = 200;
  sidebarWidth = 260;
  sidebarResizing = false;
  moreTopicsOpen = false;
  moreMenuPlaced = false;
  moreMenuTop = 0;
  moreMenuLeft = 0;
  moreMenuWidth: number | null = null;
  appearanceOpen = false;
  @ViewChild('sidebar') sidebarEl?: ElementRef<HTMLElement>;
  @ViewChild('moreTopicsButton') moreTopicsButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('appearanceButton') appearanceButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('searchButton') searchButton?: ElementRef<HTMLButtonElement>;
  @ViewChild(SearchPanelComponent) searchPanel?: SearchPanelComponent;
  private resizePointerId: number | null = null;
  private readonly sidebarWidthKey = 'news-rater.sidebar-width';
  private readonly sidebarCollapsedKey = 'news-rater.sidebar-collapsed';
  private querySub?: Subscription;
  private closeTimer?: number;
  private ignoreNextFocus = false;

  constructor(
    private router: Router,
    private route: ActivatedRoute,
    private changeDetector: ChangeDetectorRef,
    private theme: ThemeService
  ) {}

  ngOnInit(): void {
    this.restoreSidebarWidth();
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
    this.cancelClose();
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

  get forYouTopic(): Topic {
    return this.topics[0];
  }

  get placeTopic(): Topic {
    return this.topics.find((topic) => topic.id === 'us') ?? this.topics[0];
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

  toggleMoreTopics(event: Event): void {
    event.stopPropagation();
    if (this.moreTopicsOpen) {
      this.closeMoreTopics();
      return;
    }
    this.appearanceOpen = false;
    this.closeMenu();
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
    this.closeMenu();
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

  get openTopic(): Topic | undefined {
    return this.topics.find((topic) => topic.id === this.openTopicId);
  }

  openMenu(topic: Topic, event: Event): void {
    if (this.ignoreNextFocus) {
      this.ignoreNextFocus = false;
      return;
    }
    if (topic.groups.length === 0) {
      this.closeMenu();
      return;
    }
    this.cancelClose();
    const anchor = event.currentTarget as HTMLElement;
    const rect = anchor.getBoundingClientRect();
    const estimatedWidth = topic.groups.length * 200;
    const maxLeft = window.innerWidth - estimatedWidth - 8;
    this.panelTop = rect.bottom + 8;
    this.panelLeft = Math.max(this.minPanelLeft(), Math.min(rect.left, maxLeft));
    this.openTopicId = topic.id;
    requestAnimationFrame(() => this.clampPanel());
  }

  scheduleClose(): void {
    this.cancelClose();
    this.closeTimer = window.setTimeout(() => this.closeMenu(), 150);
  }

  cancelClose(): void {
    if (this.closeTimer !== undefined) {
      window.clearTimeout(this.closeTimer);
      this.closeTimer = undefined;
    }
  }

  closeMenu(): void {
    this.cancelClose();
    this.openTopicId = null;
  }

  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    const nav = event.currentTarget as HTMLElement;
    if (next && nav.contains(next)) {
      return;
    }
    this.scheduleClose();
  }

  onChipKeydown(event: KeyboardEvent, topic: Topic): void {
    if (event.key !== 'Tab' || event.shiftKey || this.openTopicId !== topic.id) {
      return;
    }
    const first = document.querySelector<HTMLElement>('#topic-panel .topic-panel-link');
    if (!first) {
      return;
    }
    event.preventDefault();
    first.focus();
  }

  onPanelKeydown(event: KeyboardEvent, topic: Topic): void {
    if (event.key !== 'Tab') {
      return;
    }
    const links = Array.from(document.querySelectorAll<HTMLElement>('#topic-panel .topic-panel-link'));
    const index = links.indexOf(document.activeElement as HTMLElement);
    if (event.shiftKey && index === 0) {
      event.preventDefault();
      this.chipButton(topic.id)?.focus();
      return;
    }
    if (!event.shiftKey && index === links.length - 1) {
      event.preventDefault();
      this.focusChipAfter(topic.id);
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

  selectSubtopic(topic: Topic, subtopic: Subtopic): void {
    this.closeIfOverlay();
    this.closeMenu();
    this.router.navigate(['/'], {
      queryParams: { topic: topic.id, subtopic: subtopic.id }
    });
  }

  isCurrentSubtopic(topic: Topic, subtopic: Subtopic): boolean {
    return topic.id === this.selectedTopicId && subtopic.id === this.selectedSubtopicId;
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
      return;
    }
    if (!this.openTopicId) {
      return;
    }
    const chip = this.chipButton(this.openTopicId);
    const returnFocus = document.activeElement !== chip;
    this.closeMenu();
    if (returnFocus && chip) {
      this.ignoreNextFocus = true;
      chip.focus();
    }
  }

  private clampPanel(): void {
    const panel = document.getElementById('topic-panel');
    if (!panel || !this.openTopicId) {
      return;
    }
    const maxLeft = window.innerWidth - panel.offsetWidth - 8;
    const next = Math.max(this.minPanelLeft(), Math.min(this.panelLeft, maxLeft));
    if (next !== this.panelLeft) {
      this.panelLeft = next;
      this.changeDetector.detectChanges();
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
    return this.searchOpen || this.overlayOpen() || path === '/login' || path === '/signup' || path === '/rating-system';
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
    const label = el.querySelector('.sidebar-label, .sidebar-search-label, .sidebar-auth-label');
    const text = label?.textContent?.trim();
    return text ? text : null;
  }

  private clearRailTip(): void {
    this.railTipEl = null;
    this.railTipLabel = null;
  }

  private deskTopics(): Topic[] {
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

  private minPanelLeft(): number {
    if (window.innerWidth <= 860) {
      return 8;
    }
    const sidebar = document.querySelector('.sidebar');
    const right = sidebar?.getBoundingClientRect().right ?? 0;
    return right > 0 ? right + 8 : 8;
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

  private chipButton(topicId: string): HTMLElement | null {
    return document.querySelector(`[data-topic-id="${topicId}"]`);
  }

  private focusChipAfter(topicId: string): void {
    const index = this.topics.findIndex((topic) => topic.id === topicId);
    const next = this.topics[index + 1];
    if (!next) {
      this.closeMenu();
      return;
    }
    this.chipButton(next.id)?.focus();
  }
}
