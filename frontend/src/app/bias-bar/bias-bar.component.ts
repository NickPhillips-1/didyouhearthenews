import { Component, Input } from '@angular/core';

import { BiasDistribution, BiasSide } from '../models';

interface BarSide {
  id: BiasSide;
  label: string;
  pct: (distribution: BiasDistribution) => number;
}

/** Left / Center / Right coverage bar with an untracked note. */
@Component({
  selector: 'app-bias-bar',
  imports: [],
  templateUrl: './bias-bar.component.html',
  styleUrl: './bias-bar.component.css',
})
export class BiasBarComponent {
  @Input({ required: true }) distribution!: BiasDistribution;
  @Input() compact = false;
  /** `strip` labels percents under the bar. `pill` draws them inside a tall bar. */
  @Input() appearance: 'default' | 'strip' | 'pill' = 'default';
  /** Pill labels use L, C, and R instead of Left, Center, and Right. */
  @Input() shortLabels = false;
  /** Bar, then the leading side and how many articles are in it. */
  @Input() articleLine = false;

  readonly sides: readonly BarSide[] = [
    { id: 'LEFT', label: 'Left', pct: (d) => d.leftPct },
    { id: 'CENTER', label: 'Center', pct: (d) => d.centerPct },
    { id: 'RIGHT', label: 'Right', pct: (d) => d.rightPct },
  ];

  get isStrip(): boolean {
    return this.appearance === 'strip';
  }

  get isPill(): boolean {
    return this.appearance === 'pill';
  }

  /** Compact marks have no visible percents, so the API percents name the bar. */
  get hasAccessibleName(): boolean {
    return this.compact && !this.isStrip;
  }

  get accessibleName(): string {
    const dist = this.distribution;
    return `Left ${dist.leftPct}%, Center ${dist.centerPct}%, Right ${dist.rightPct}%`;
  }

  pct(side: BarSide): number {
    return side.pct(this.distribution);
  }

  mark(side: BarSide): string {
    return this.shortLabels ? side.id.charAt(0) : side.label;
  }

  /**
   * Leading side is the greatest API percent. A tie stays with the earlier
   * side: Left, then Center, then Right. Nothing tracked stays an empty
   * track and names the untracked count, with no invented percent.
   */
  get articleLineText(): string {
    const dist = this.distribution;
    if (dist.trackedTotal === 0) {
      const count = dist.untracked;
      const noun = count === 1 ? 'article' : 'articles';
      return `Untracked · ${count} ${noun}`;
    }
    const sides = [
      { label: 'Left', pct: dist.leftPct },
      { label: 'Center', pct: dist.centerPct },
      { label: 'Right', pct: dist.rightPct },
    ];
    let lead = sides[0];
    for (const side of sides) {
      if (side.pct > lead.pct) {
        lead = side;
      }
    }
    const count = dist.trackedTotal;
    const noun = count === 1 ? 'article' : 'articles';
    return `${lead.pct}% ${lead.label} · ${count} ${noun}`;
  }
}
