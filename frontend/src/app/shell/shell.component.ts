import { ChangeDetectorRef, Component, HostListener, OnDestroy, OnInit, effect, viewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../account-api.service';
import { StoryApiService } from '../story-api.service';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { OnboardingDialogComponent } from '../onboarding-dialog/onboarding-dialog.component';
import { SearchPanelComponent } from '../search-panel/search-panel.component';
import { Account, StorySummary } from '../models';
import { FOR_YOU_TOPIC_ID, findSubtopic, footerColumns, TOPICS, Topic } from '../topics';
import { SidebarComponent, readSidebarCollapsed } from './sidebar.component';

@Component({
  selector: 'app-shell',
  imports: [
    CommonModule,
    RouterOutlet,
    RouterLink,
    SearchPanelComponent,
    BrandMarkComponent,
    OnboardingDialogComponent,
    SidebarComponent
  ],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.css'
})
export class ShellComponent implements OnInit, OnDestroy {
  today = new Date();
  readonly footerColumns: { label: string; topics: Topic[] }[] = footerColumns();
  selectedTopicId = FOR_YOU_TOPIC_ID;
  selectedSubtopicId: string | null = null;
  searchOpen = false;
  profileMenuOpen = false;
  mobileSection: 'briefing' | 'foryou' = 'briefing';
  sidebarCollapsed = readSidebarCollapsed();
  sidebarResizing = false;
  stories: StorySummary[] = [];
  private readonly sidebar = viewChild(SidebarComponent);
  private readonly searchPanel = viewChild(SearchPanelComponent);
  private querySub?: Subscription;
  private storiesSub?: Subscription;

  constructor(
    private router: Router,
    private route: ActivatedRoute,
    private changeDetector: ChangeDetectorRef,
    private accounts: AccountApiService,
    private storiesApi: StoryApiService
  ) {
    effect(() => {
      if (!this.onboardingOpen) {
        return;
      }
      if (this.searchOpen) {
        this.searchOpen = false;
        document.body.style.overflow = '';
      }
      this.sidebar()?.closeMenus();
      this.changeDetector.markForCheck();
    });
  }

  ngOnInit(): void {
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

  get reader(): Account | null {
    return this.accounts.account();
  }

  accountName(email: string): string {
    const local = email.split('@')[0]?.trim();
    return local || email;
  }

  accountInitials(email: string): string {
    const name = this.accountName(email).replace(/[^a-zA-Z0-9]/g, '');
    return (name.slice(0, 2) || 'A').toUpperCase();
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

  showBriefing(): void {
    this.mobileSection = 'briefing';
    this.dismissMobileLayers();
  }

  showForYou(): void {
    this.dismissMobileLayers();
    this.sidebar()?.selectForYou();
  }

  showLogin(): void {
    this.dismissMobileLayers();
  }

  goToAccount(): void {
    this.closeProfileMenu();
    this.sidebar()?.closeMenus();
    this.dismissMobileLayers();
  }

  toggleProfileMenu(): void {
    this.sidebar()?.closeMenus();
    this.profileMenuOpen = !this.profileMenuOpen;
  }

  closeProfileMenu(): void {
    this.profileMenuOpen = false;
  }

  toggleMore(): void {
    if (this.searchOpen) {
      this.closeSearch();
    }
    this.sidebar()?.closeMenus();
    if (window.innerWidth > 860) {
      return;
    }
    this.sidebarCollapsed = !this.sidebarCollapsed;
  }

  openSearch(): void {
    if (this.onboardingOpen) {
      return;
    }
    this.closeProfileMenu();
    this.sidebar()?.closeMenus();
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
      this.sidebar()?.focusSearch();
    }
  }

  topicQuery(topic: Topic): { topic: string } | null {
    return topic.id === FOR_YOU_TOPIC_ID ? null : { topic: topic.id };
  }

  @HostListener('document:click')
  onDocumentClick(): void {
    this.closeProfileMenu();
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    if (this.onboardingOpen) {
      return;
    }
    if (this.profileMenuOpen) {
      this.closeProfileMenu();
      return;
    }
    if (this.searchOpen) {
      const panel = this.searchPanel();
      if (panel) {
        panel.close();
      } else {
        this.closeSearch();
      }
      return;
    }
    this.sidebar()?.dismissEscape();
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
    if (this.overlayOpen()) {
      this.sidebarCollapsed = true;
    }
  }
}
