import { Component, EventEmitter, Input, Output } from '@angular/core';
import { logoForDomain, skinForDomain } from '../article-card/outlet-skins';
import { BIAS_AXIS } from '../bias-axis';
import { Article, BiasDistribution } from '../models';

interface Column {
  id: string;
  shown: Article[];
  extra: number;
}

const VISIBLE = 4;

/** Spectrum of outlets for one story: L/C/R bar plus a column of marks per lean. */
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
  @Input() selectedId: number | null = null;
  /** Story page selects a source. The landing page link wraps the chart, so marks stay non-buttons. */
  @Input() interactive = true;
  @Output() selectArticle = new EventEmitter<number>();

  get columns(): Column[] {
    return BIAS_AXIS.map((point) => {
      const matches = this.articles.filter((article) => article.bias === point.id);
      return {
        id: point.id,
        shown: matches.slice(0, VISIBLE),
        extra: Math.max(0, matches.length - VISIBLE)
      };
    });
  }

  get summary(): string {
    const dist = this.distribution;
    if (!dist || dist.trackedTotal === 0) {
      return 'No tracked sources';
    }
    let lead = { label: 'Center', pct: dist.centerPct };
    if (dist.leftPct > lead.pct) {
      lead = { label: 'Left', pct: dist.leftPct };
    }
    if (dist.rightPct > lead.pct) {
      lead = { label: 'Right', pct: dist.rightPct };
    }
    return `${lead.pct}% of the sources are ${lead.label}`;
  }

  get barSides(): { id: string; label: string; pct: number }[] {
    const dist = this.distribution;
    if (!dist) {
      return [];
    }
    return [
      { id: 'left', label: 'L', pct: dist.leftPct },
      { id: 'center', label: 'C', pct: dist.centerPct },
      { id: 'right', label: 'R', pct: dist.rightPct }
    ].filter((side) => side.pct > 0);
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

  mark(article: Article): string {
    const wordmark = skinForDomain(article.domain).wordmark || article.outletName;
    const words = wordmark.split(/\s+/).filter((word) => !/^(the|news)$/i.test(word));
    const first = words[0] ?? wordmark;
    if (first.length <= 4) {
      return first.toUpperCase();
    }
    const second = words[1];
    if (second) {
      return (first[0] + second[0]).toUpperCase();
    }
    return first.slice(0, 3).toUpperCase();
  }

  choose(id: number): void {
    this.selectArticle.emit(id);
  }
}
