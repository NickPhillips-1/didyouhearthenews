import { Component, Input } from '@angular/core';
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
  templateUrl: './bias-distribution.component.html',
  styleUrl: './bias-distribution.component.css'
})
export class BiasDistributionComponent {
  private readonly hiddenLogos = new Set<string>();

  @Input({ required: true }) articles: Article[] = [];
  @Input() distribution: BiasDistribution | null = null;

  get columns(): Column[] {
    return BIAS_AXIS.map((point) => {
      const matches = this.articles.filter((article) => article.displayBias === point.id);
      return {
        id: point.id,
        label: point.label,
        shown: matches.slice(0, VISIBLE),
        extra: Math.max(0, matches.length - VISIBLE)
      };
    });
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

  hideLogo(domain: string): void {
    this.hiddenLogos.add(domain);
  }
}
