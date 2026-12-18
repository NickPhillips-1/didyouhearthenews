import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { Subscription, catchError, of, timer } from 'rxjs';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import {
  ManagementActionRequest,
  ManagementActivity,
  ManagementArticle,
  ManagementBias,
  ManagementBrief,
  ManagementCluster,
  ManagementClusterDetail,
  ManagementLeanSlice,
  ManagementOverview,
  ManagementPreview,
  ManagementQueue,
  ManagementSeries,
  ManagementSource,
} from '../../models';
import { StoryApiService } from '../../story-api.service';
import { ReviewComponent } from '../review/review.component';

const TABS = ['overview', 'clustering', 'bias', 'sources', 'review', 'logs'] as const;
type Tab = (typeof TABS)[number];

@Component({
  selector: 'app-management',
  imports: [DatePipe, DecimalPipe, PercentPipe, FormsModule, BiasBarComponent, ReviewComponent],
  templateUrl: './management.component.html',
  styleUrl: './management.component.css',
})
export class ManagementComponent implements OnInit, OnDestroy {
  tab: Tab = 'overview';
  navCollapsed = false;
  clusteringOpen = false;
  biasOpen = false;
  status: 'Live' | 'Reconnecting' | 'Polling' | 'Paused' = 'Reconnecting';
  stale = false;
  writesEnabled = false;
  error: string | null = null;
  overview: ManagementOverview | null = null;
  clusters: ManagementCluster[] = [];
  detail: ManagementClusterDetail | null = null;
  article: ManagementArticle | null = null;
  biasRows: ManagementBias[] = [];
  sources: ManagementSource[] = [];
  queue: ManagementQueue | null = null;
  queueKind = 'pending';
  activity: ManagementActivity[] = [];
  nextBefore: number | null = null;
  activityQuery = '';
  activityAction = '';
  series: ManagementSeries | null = null;
  range = 'day';
  customFrom = '';
  customTo = '';
  preview: ManagementPreview | null = null;
  pendingAction: ManagementActionRequest | null = null;
  reason = '';
  private readonly figures = new Intl.NumberFormat('en-US');
  private source: EventSource | null = null;
  private poll: Subscription | null = null;
  private paused = false;

  constructor(
    private api: StoryApiService,
    private route: ActivatedRoute,
    private router: Router
  ) {}

  ngOnInit(): void {
    this.route.queryParamMap.subscribe((params) => {
      const tab = params.get('tab');
      this.tab = (TABS as readonly string[]).includes(tab ?? '') ? (tab as Tab) : 'overview';
      if (this.tab === 'logs') {
        this.clusteringOpen = true;
      }
      if (this.tab === 'sources') {
        this.biasOpen = true;
      }
      this.loadTab();
    });
    this.connect();
  }

  ngOnDestroy(): void {
    this.source?.close();
    this.poll?.unsubscribe();
  }

  select(tab: Tab): void {
    void this.router.navigate([], { queryParams: { tab }, queryParamsHandling: 'merge' });
  }

  toggleNav(): void {
    this.navCollapsed = !this.navCollapsed;
  }

  toggleClustering(): void {
    this.clusteringOpen = !this.clusteringOpen;
  }

  toggleBias(): void {
    this.biasOpen = !this.biasOpen;
  }

  pause(): void {
    this.paused = true;
    this.status = 'Paused';
    this.source?.close();
    this.source = null;
    this.poll?.unsubscribe();
    this.poll = null;
  }

  resume(): void {
    this.paused = false;
    this.connect();
    this.loadTab();
  }

  lead(brief: ManagementBrief): string {
    const shown = brief.storiesShown;
    const articles = brief.articlesOnSite;
    const waiting = brief.clustering.waiting;
    const reading = shown === 0
      ? 'No briefings are on the site yet'
      : `Readers can open ${this.figures.format(shown)} ${shown === 1 ? 'briefing' : 'briefings'}, built from ${this.figures.format(articles)} ${articles === 1 ? 'article' : 'articles'}`;
    const pipeline = waiting === 0
      ? 'no headlines are still only in the pipeline'
      : `${this.figures.format(waiting)} ${waiting === 1 ? 'headline is' : 'headlines are'} still only in the pipeline`;
    return `${reading}, and ${pipeline}.`;
  }

  trackedLean(lean: ManagementLeanSlice[]): ManagementLeanSlice[] {
    return lean.filter((slice) => slice.id !== 'UNTRACKED');
  }

  untrackedCount(lean: ManagementLeanSlice[]): number {
    return lean.find((slice) => slice.id === 'UNTRACKED')?.count ?? 0;
  }

  trackedCount(lean: ManagementLeanSlice[]): number {
    return this.trackedLean(lean).reduce((sum, slice) => sum + slice.count, 0);
  }

  donut(lean: ManagementLeanSlice[]): { id: string; length: number; gap: number; offset: number }[] {
    const circumference = 2 * Math.PI * 15.5;
    let cursor = 0;
    const arcs: { id: string; length: number; gap: number; offset: number }[] = [];
    for (const slice of this.trackedLean(lean)) {
      const length = ((slice.pct ?? 0) / 100) * circumference;
      if (length > 0) {
        arcs.push({ id: slice.id, length, gap: circumference - length, offset: -cursor });
      }
      cursor += length;
    }
    return arcs;
  }

  mixLabel(lean: ManagementLeanSlice[]): string {
    const parts = this.trackedLean(lean).map((slice) => `${slice.label} ${slice.pct ?? 0}%`);
    const outside = this.untrackedCount(lean);
    return `Catalog mix. ${parts.join(', ')}. ${outside} untracked.`;
  }

  jobSentence(name: string): string {
    switch (this.overview?.brief.clustering.runState) {
      case 'running':
        return `${name} is running.`;
      case 'starting':
        return `${name} is starting.`;
      case 'down':
        return `${name} is not running.`;
      default:
        return `${name} is off.`;
    }
  }

  jobDown(): boolean {
    return this.overview?.brief.clustering.runState === 'down';
  }

  clusterLead(): string {
    const count = this.clusters.length;
    if (count === 0) {
      return 'No clusters are open, so no articles have been joined into an event.';
    }
    const articles = this.clusters.reduce((sum, cluster) => sum + cluster.articleCount, 0);
    const pending = this.clusters.reduce((sum, cluster) => sum + cluster.pendingMismatches, 0);
    const open = `${this.figures.format(count)} ${count === 1 ? 'cluster is' : 'clusters are'} open, covering ${this.figures.format(articles)} ${articles === 1 ? 'article' : 'articles'}`;
    const hold = pending === 0
      ? 'none are still pending a person'
      : `${this.figures.format(pending)} ${pending === 1 ? 'is' : 'are'} still pending a person`;
    return `${open}, and ${hold}.`;
  }

  biasLead(): string {
    const count = this.biasRows.length;
    if (count === 0) {
      return 'No distribution snapshot yet.';
    }
    if (count === 1) {
      return 'One briefing shows how its outlets sit in the catalog, with untracked outlets kept off the percents.';
    }
    return `${this.figures.format(count)} briefings show how their outlets sit in the catalog, with untracked outlets kept off the percents.`;
  }

  sourceLead(): string {
    const count = this.sources.length;
    const listed = count === 0
      ? 'No publications are listed'
      : `${this.figures.format(count)} ${count === 1 ? 'publication is' : 'publications are'} listed`;
    return `${listed}, and approval is set in configuration.`;
  }

  reviewLead(): string {
    if (!this.queue) {
      return 'This queue is loading.';
    }
    const count = this.queue.items.length;
    const name = this.queueName();
    if (count === 0) {
      return `Nothing is waiting in ${name}.`;
    }
    return `${this.figures.format(count)} ${count === 1 ? 'item is' : 'items are'} waiting in ${name} for a person to decide.`;
  }

  activityLead(): string {
    const count = this.activity.length;
    if (count === 0) {
      return 'No activity has been recorded yet.';
    }
    return `The log shows ${this.figures.format(count)} recorded ${count === 1 ? 'action' : 'actions'} from clustering and review.`;
  }

  private queueName(): string {
    switch (this.queueKind) {
      case 'veto':
        return 'vetoed holds';
      case 'duplicate':
        return 'duplicate articles';
      case 'unapproved':
        return 'unapproved sources';
      case 'conflict':
        return 'catalog and proposal disagreements';
      case 'failed':
        return 'failed ingest runs';
      case 'incorrect':
        return 'incorrect distributions';
      default:
        return 'low-confidence holds';
    }
  }

  openCluster(eventId: number): void {
    this.api.managementCluster(eventId).subscribe({
      next: (detail) => {
        this.detail = detail;
        this.article = null;
      },
      error: () => (this.error = 'Could not open that cluster.'),
    });
  }

  openArticle(articleId: number): void {
    this.api.managementArticle(articleId).subscribe({
      next: (article) => (this.article = article),
      error: () => (this.error = 'Could not open that article.'),
    });
  }

  loadQueue(): void {
    this.api.managementQueue(this.queueKind).subscribe({
      next: (queue) => (this.queue = queue),
      error: () => (this.error = 'Could not load the queue.'),
    });
  }

  searchActivity(): void {
    this.api.managementActivity(null, this.activityAction, this.activityQuery).subscribe({
      next: (page) => {
        this.activity = page.items;
        this.nextBefore = page.nextBefore;
      },
      error: () => (this.error = 'Could not load the log.'),
    });
  }

  moreActivity(): void {
    if (this.nextBefore == null) {
      return;
    }
    this.api.managementActivity(this.nextBefore, this.activityAction, this.activityQuery).subscribe({
      next: (page) => {
        this.activity = this.activity.concat(page.items);
        this.nextBefore = page.nextBefore;
      },
    });
  }

  loadSeries(): void {
    const from = this.range === 'custom' && this.customFrom ? new Date(this.customFrom).toISOString() : undefined;
    const to = this.range === 'custom' && this.customTo ? new Date(this.customTo).toISOString() : undefined;
    this.api.managementSeries(this.range === 'custom' ? 'day' : this.range, from, to).subscribe({
      next: (series) => (this.series = series),
      error: () => (this.error = 'Could not load the range.'),
    });
  }

  ask(action: ManagementActionRequest): void {
    if (!this.writesEnabled) {
      return;
    }
    this.reason = '';
    this.pendingAction = action;
    this.api.managementPreview(action).subscribe({
      next: (preview) => (this.preview = preview),
      error: () => (this.error = 'Could not preview that change.'),
    });
  }

  confirm(): void {
    if (!this.pendingAction || !this.reason.trim()) {
      return;
    }
    const request = { ...this.pendingAction, reason: this.reason.trim() };
    this.api.managementApply(request).subscribe({
      next: () => {
        this.preview = null;
        this.pendingAction = null;
        this.loadTab();
      },
      error: () => (this.error = 'Could not apply that change.'),
    });
  }

  cancelPreview(): void {
    this.preview = null;
    this.pendingAction = null;
  }

  barWidth(point: { value: number }, points: { value: number }[]): number {
    const max = Math.max(...points.map((item) => item.value), 1);
    return Math.round((point.value / max) * 100);
  }

  private connect(): void {
    if (this.paused) {
      return;
    }
    this.source?.close();
    this.source = new EventSource('/api/management/events');
    this.source.onopen = () => {
      this.status = 'Live';
      this.poll?.unsubscribe();
      this.poll = null;
    };
    this.source.onmessage = () => {
      if (!this.paused) {
        this.loadTab();
      }
    };
    this.source.onerror = () => {
      if (this.paused) {
        return;
      }
      this.status = 'Reconnecting';
      this.startPoll();
    };
  }

  private startPoll(): void {
    if (this.poll || this.paused) {
      return;
    }
    this.status = 'Polling';
    this.poll = timer(0, 2000)
      .pipe(catchError(() => of(null)))
      .subscribe(() => this.loadTab());
  }

  private loadTab(): void {
    this.error = null;
    this.api.managementAccess().subscribe((access) => (this.writesEnabled = access.writesEnabled));
    if (this.tab === 'overview' || this.tab === 'clustering' || this.tab === 'bias') {
      this.api.managementOverview().subscribe({
        next: (overview) => {
          this.overview = overview;
          this.writesEnabled = overview.writesEnabled;
          this.markStale(overview.kpis.asOf);
        },
        error: () => {
          this.error = 'Could not refresh management.';
          this.stale = true;
        },
      });
    }
    if (this.tab === 'clustering') {
      this.api.managementClusters().subscribe({
        next: (clusters) => (this.clusters = clusters),
        error: () => (this.error = 'Could not load clusters.'),
      });
    }
    if (this.tab === 'bias') {
      this.api.managementBias().subscribe({
        next: (rows) => (this.biasRows = rows),
        error: () => (this.error = 'Could not load distributions.'),
      });
    }
    if (this.tab === 'sources') {
      this.api.managementSources().subscribe({
        next: (sources) => (this.sources = sources),
        error: () => (this.error = 'Could not load sources.'),
      });
    }
    if (this.tab === 'review') {
      this.loadQueue();
    }
    if (this.tab === 'logs') {
      this.searchActivity();
      this.loadSeries();
    }
  }

  private markStale(asOf: string): void {
    const time = Date.parse(asOf);
    this.stale = this.status !== 'Paused' && Number.isFinite(time) && Date.now() - time > 15000;
  }
}
