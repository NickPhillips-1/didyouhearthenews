import {
  Component,
  ElementRef,
  EventEmitter,
  Input,
  OnChanges,
  Output,
  SimpleChanges,
  ViewChild
} from '@angular/core';
import { logoForDomain } from '../article-card/outlet-skins';
import { biasSide } from '../bias-axis';
import { Article, BiasSide } from '../models';

type SourceGroup = 'ALL' | BiasSide;

interface SourceGroupOption {
  id: SourceGroup;
  label: string;
}

/**
 * Every outlet as a row. A group filter only hides rows.
 * The parent owns selection.
 */
@Component({
  selector: 'app-story-article-track',
  standalone: true,
  templateUrl: './story-article-track.component.html',
  styleUrl: './story-article-track.component.css'
})
export class StoryArticleTrackComponent implements OnChanges {
  @Input() articles: Article[] = [];
  @Input() selectedId: number | null = null;
  @Output() selectedChange = new EventEmitter<number>();

  readonly groups: SourceGroupOption[] = [
    { id: 'ALL', label: 'All' },
    { id: 'LEFT', label: 'Left' },
    { id: 'CENTER', label: 'Center' },
    { id: 'RIGHT', label: 'Right' }
  ];

  group: SourceGroup = 'ALL';
  searchOpen = false;
  query = '';

  @ViewChild('searchInput') private searchInput?: ElementRef<HTMLInputElement>;

  private hiddenLogos = new Set<string>();

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['articles']) {
      this.hiddenLogos = new Set();
      this.group = 'ALL';
      this.searchOpen = false;
      this.query = '';
    }
  }

  get visibleArticles(): Article[] {
    const grouped = this.group === 'ALL'
      ? this.articles
      : this.articles.filter((article) => biasSide(article.displayBias ?? article.bias) === this.group);
    const needle = this.query.trim().toLowerCase();
    if (!needle) {
      return grouped;
    }
    return grouped.filter((article) =>
      article.outletName.toLowerCase().includes(needle)
      || (article.title ?? '').toLowerCase().includes(needle)
    );
  }

  count(group: SourceGroup): number {
    if (group === 'ALL') {
      return this.articles.length;
    }
    return this.articles.filter((article) => biasSide(article.displayBias ?? article.bias) === group).length;
  }

  setGroup(group: SourceGroup): void {
    this.group = group;
  }

  toggleSearch(): void {
    this.searchOpen = !this.searchOpen;
    if (!this.searchOpen) {
      this.query = '';
      return;
    }
    queueMicrotask(() => this.searchInput?.nativeElement.focus());
  }

  setQuery(event: Event): void {
    this.query = (event.target as HTMLInputElement).value;
  }

  lean(article: Article): string {
    return article.biasLabel?.trim() || '';
  }

  initial(article: Article): string {
    return (article.outletName.trim()[0] || '?').toUpperCase();
  }

  headline(article: Article): string {
    const title = article.title?.trim();
    return title || article.outletName;
  }

  when(article: Article): string {
    return article.publishedAt ? relativeTime(article.publishedAt) : '';
  }

  logo(article: Article): string | null {
    if (this.hiddenLogos.has(article.domain)) {
      return null;
    }
    return logoForDomain(article.domain);
  }

  hideLogo(domain: string): void {
    if (this.hiddenLogos.has(domain)) {
      return;
    }
    const next = new Set(this.hiddenLogos);
    next.add(domain);
    this.hiddenLogos = next;
  }

  select(id: number): void {
    if (id === this.selectedId) {
      return;
    }
    this.selectedChange.emit(id);
  }

  onGroupKey(event: KeyboardEvent): void {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    const order = this.groups.map((group) => group.id);
    const index = order.indexOf(this.group);
    const next = event.key === 'ArrowRight'
      ? order[(index + 1) % order.length]
      : order[(index - 1 + order.length) % order.length];
    this.setGroup(next);
    queueMicrotask(() => document.getElementById(`source-group-${next}`)?.focus());
  }
}

function relativeTime(iso: string): string {
  const then = new Date(iso).getTime();
  if (!Number.isFinite(then)) {
    return '';
  }
  const minutes = Math.max(0, Math.round((Date.now() - then) / 60000));
  if (minutes < 1) {
    return 'Just now';
  }
  if (minutes < 60) {
    return minutes === 1 ? '1 minute ago' : `${minutes} minutes ago`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return hours === 1 ? '1 hour ago' : `${hours} hours ago`;
  }
  const days = Math.round(hours / 24);
  if (days < 7) {
    return days === 1 ? '1 day ago' : `${days} days ago`;
  }
  return new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' }).format(then);
}
