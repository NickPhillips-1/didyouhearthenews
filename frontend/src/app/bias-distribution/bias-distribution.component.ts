import { NgTemplateOutlet } from '@angular/common';
import { AfterViewChecked, Component, ElementRef, Input, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { logoForDomain } from '../article-card/outlet-skins';
import { BIAS_AXIS } from '../bias-axis';
import { Article, BiasDistribution } from '../models';

/** Leading share for a coverage card. A tie names every side at that percent. */
export function biasShare(dist: BiasDistribution): string {
  if (dist.trackedTotal === 0) {
    return 'No tracked sources';
  }
  return joinShares(leadingSides(dist));
}

function leadingSides(dist: BiasDistribution): { label: string; pct: number }[] {
  const sides = [
    { label: 'Left', pct: dist.leftPct },
    { label: 'Center', pct: dist.centerPct },
    { label: 'Right', pct: dist.rightPct },
  ].filter((side) => side.pct > 0);
  const top = Math.max(...sides.map((side) => side.pct));
  return sides.filter((side) => side.pct === top);
}

function joinShares(sides: { label: string; pct: number }[]): string {
  const parts = sides.map((side) => `${side.pct}% ${side.label}`);
  if (parts.length <= 1) {
    return parts[0] ?? '';
  }
  if (parts.length === 2) {
    return `${parts[0]} and ${parts[1]}`;
  }
  return `${parts.slice(0, -1).join(', ')}, and ${parts[parts.length - 1]}`;
}

/** Open-distribution line. Percents come from the API. "69% of rated articles are Center". */
function biasShareSentence(dist: BiasDistribution): string {
  if (dist.trackedTotal === 0) {
    return '';
  }
  const sides = leadingSides(dist);
  if (sides.length === 0) {
    return '';
  }
  const parts = sides.map((side, index) =>
    index === 0
      ? `${side.pct}% of rated articles are ${side.label}`
      : `${side.pct}% are ${side.label}`
  );
  if (parts.length === 1) {
    return parts[0];
  }
  if (parts.length === 2) {
    return `${parts[0]} and ${parts[1]}`;
  }
  return `${parts.slice(0, -1).join(', ')}, and ${parts[parts.length - 1]}`;
}

interface Column {
  id: string;
  label: string;
  shown: Article[];
  extra: number;
}

interface BarSide {
  id: string;
  label: string;
  pct: number;
  showLabel: boolean;
}

const VISIBLE = 4;
const UNTRACKED_VISIBLE = 8;
/** A slice thinner than this cannot hold "L 12%" without crowding the neighbors. */
const LABEL_MIN_PCT = 16;
const AXIS_IDS = new Set<string>(BIAS_AXIS.map((point) => point.id));

/** Spectrum of outlets for one story: L/C/R bar plus a column of logos per lean. */
@Component({
  selector: 'app-bias-distribution',
  standalone: true,
  imports: [NgTemplateOutlet],
  templateUrl: './bias-distribution.component.html',
  styleUrl: './bias-distribution.component.css'
})
export class BiasDistributionComponent implements OnInit, OnDestroy, AfterViewChecked {
  private readonly hiddenLogos = new Set<string>();
  private returnFocus: HTMLElement | null = null;
  private focused = false;
  private locked = false;
  private previousOverflow = '';
  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (!this.expanded) {
      return;
    }
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.close();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const controls = this.focusable();
    if (controls.length === 0) {
      return;
    }
    const first = controls[0];
    const last = controls[controls.length - 1];
    const active = document.activeElement;
    const inside = !!this.dialog?.nativeElement.contains(active);
    if (event.shiftKey && (active === first || !inside)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && (active === last || !inside)) {
      event.preventDefault();
      first.focus();
    }
  };

  @Input({ required: true }) articles: Article[] = [];
  @Input() distribution: BiasDistribution | null = null;
  @ViewChild('layer') layer?: ElementRef<HTMLElement>;
  @ViewChild('dialog') dialog?: ElementRef<HTMLElement>;
  @ViewChild('closeButton') closeButton?: ElementRef<HTMLButtonElement>;

  expanded = false;

  ngOnInit(): void {
    document.addEventListener('keydown', this.onKeydown, true);
  }

  ngAfterViewChecked(): void {
    const layer = this.layer?.nativeElement;
    if (this.expanded && layer && layer.parentElement !== document.body) {
      document.body.appendChild(layer);
    }
    if (this.expanded && !this.focused) {
      this.focused = true;
      this.closeButton?.nativeElement.focus();
    }
    if (!this.expanded) {
      this.focused = false;
    }
  }

  ngOnDestroy(): void {
    document.removeEventListener('keydown', this.onKeydown, true);
    this.layer?.nativeElement.remove();
    this.unlock();
  }

  /** Four marks per column. The rest are a +N until the reader opens the list. */
  get previewColumns(): Column[] {
    return this.buildColumns(VISIBLE);
  }

  /** Every outlet, one column per lean. */
  get fullColumns(): Column[] {
    return this.buildColumns(null);
  }

  /** "69% of rated articles are Center". Empty when nothing is tracked. */
  get shareSentence(): string {
    return this.distribution ? biasShareSentence(this.distribution) : '';
  }

  /** Full Left / Center / Right line for the bar. Percents come from the API. */
  get barLabel(): string {
    const dist = this.distribution;
    if (!dist || dist.trackedTotal === 0) {
      return 'No tracked sources';
    }
    return `Left ${dist.leftPct}%, Center ${dist.centerPct}%, Right ${dist.rightPct}%`;
  }

  get barSides(): BarSide[] {
    const dist = this.distribution;
    if (!dist) {
      return [];
    }
    return [
      { id: 'left', label: 'L', pct: dist.leftPct },
      { id: 'center', label: 'C', pct: dist.centerPct },
      { id: 'right', label: 'R', pct: dist.rightPct }
    ]
      .filter((side) => side.pct > 0)
      .map((side) => ({ ...side, showLabel: side.pct >= LABEL_MIN_PCT }));
  }

  get untracked(): Article[] {
    return this.articles.filter((article) => !article.displayBias || !AXIS_IDS.has(article.displayBias));
  }

  get untrackedShown(): Article[] {
    return this.untracked.slice(0, UNTRACKED_VISIBLE);
  }

  get untrackedExtra(): number {
    return Math.max(0, this.untracked.length - UNTRACKED_VISIBLE);
  }

  logo(article: Article): string | null {
    if (this.hiddenLogos.has(article.domain)) {
      return null;
    }
    return logoForDomain(article.domain);
  }

  /** One letter when the outlet has no mark. "The …" uses the name after it. */
  initial(article: Article): string {
    const name = (article.outletName || article.title || article.domain || '').trim().replace(/^the\s+/i, '');
    return name.charAt(0).toLocaleUpperCase();
  }

  hideLogo(domain: string): void {
    this.hiddenLogos.add(domain);
  }

  open(event: Event): void {
    if (this.expanded) {
      return;
    }
    this.returnFocus = event.currentTarget instanceof HTMLElement ? event.currentTarget : null;
    this.expanded = true;
    if (!this.locked) {
      this.previousOverflow = document.body.style.overflow;
      document.body.style.overflow = 'hidden';
      this.locked = true;
    }
  }

  close(): void {
    if (!this.expanded) {
      return;
    }
    this.expanded = false;
    this.unlock();
    const back = this.returnFocus;
    this.returnFocus = null;
    setTimeout(() => back?.focus());
  }

  private buildColumns(limit: number | null): Column[] {
    return BIAS_AXIS.map((point) => {
      const matches = this.articles.filter((article) => article.displayBias === point.id);
      return {
        id: point.id,
        label: point.label,
        shown: limit == null ? matches : matches.slice(0, limit),
        extra: limit == null ? 0 : Math.max(0, matches.length - limit)
      };
    });
  }

  private unlock(): void {
    if (!this.locked) {
      return;
    }
    document.body.style.overflow = this.previousOverflow;
    this.locked = false;
  }

  private focusable(): HTMLElement[] {
    const root = this.dialog?.nativeElement;
    if (!root) {
      return [];
    }
    return Array.from(root.querySelectorAll<HTMLElement>('button, a[href]'));
  }
}
