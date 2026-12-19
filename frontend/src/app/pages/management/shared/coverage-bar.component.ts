import { Component, computed, input } from '@angular/core';
import { BiasDistribution, ManagementCoverage, ManagementCoverageSlice, ManagementCoverageView, ManagementLean } from '../../../models';
import { LEAN_LABELS, NO_RATINGS_MESSAGE, ONE_RATED_SOURCE_MESSAGE, ONE_RATED_SOURCE_SITE_MESSAGE } from './copy';
import { formatPct, formatShare } from './format';
import { joinList, pluralize } from './plural';

export type CoverageMode = 'three' | 'five';

interface Segment {
  id: string;
  label: string;
  pct: number;
  pctText: string;
  countText: string;
  sources: string;
}

const SIDES: { id: string; label: string; leans: ManagementLean[]; pct: (d: BiasDistribution) => number; count: (d: BiasDistribution) => number }[] = [
  { id: 'left', label: 'Left', leans: ['LEFT', 'LEAN_LEFT'], pct: (d) => d.leftPct, count: (d) => d.left },
  { id: 'center', label: 'Center', leans: ['CENTER'], pct: (d) => d.centerPct, count: (d) => d.center },
  { id: 'right', label: 'Right', leans: ['LEAN_RIGHT', 'RIGHT'], pct: (d) => d.rightPct, count: (d) => d.right },
];

/**
 * Horizontal political coverage bar. It prints only the percents the API sent (the public
 * BiasDistributionService result and its nested five-way split), never computes one from counts,
 * keeps unrated items outside the bar, and shows the no-ratings and one-source messages.
 */
@Component({
  selector: 'app-mgmt-coverage-bar',
  templateUrl: './coverage-bar.component.html',
  styleUrl: './coverage-bar.component.css',
  host: {
    '[class.is-five]': "mode() === 'five'",
    '[class.is-pill]': 'pill()',
  },
})
export class CoverageBarComponent {
  readonly coverage = input.required<ManagementCoverage>();
  readonly mode = input<CoverageMode>('three');
  readonly view = input<ManagementCoverageView>('by_article');
  /** A story, or every published article on the website. Only changes the one-source wording. */
  readonly scope = input<'story' | 'site'>('story');
  /** Bar only, for list rows. */
  readonly compact = input(false);
  /** One rounded bar, with no gap between the sides. */
  readonly pill = input(false);
  readonly showSources = input(false);

  readonly noRatingsMessage = NO_RATINGS_MESSAGE;

  private readonly bySource = computed(() => this.view() === 'by_source');
  private readonly distribution = computed(() =>
    this.bySource() ? this.coverage().threeWayBySource : this.coverage().threeWay,
  );
  private readonly slices = computed<ManagementCoverageSlice[]>(() =>
    (this.bySource() ? this.coverage().fiveWayBySource : this.coverage().fiveWay) ?? [],
  );

  readonly hasRatings = computed(() => this.coverage().state !== 'NO_RATINGS' && this.distribution().trackedTotal > 0);
  readonly oneSource = computed(() => this.coverage().state === 'ONE_RATED_SOURCE');
  readonly oneSourceMessage = computed(() =>
    this.scope() === 'site' ? ONE_RATED_SOURCE_SITE_MESSAGE : ONE_RATED_SOURCE_MESSAGE,
  );

  readonly unratedCount = computed(() =>
    this.bySource() ? this.coverage().unratedSources : this.coverage().unratedArticles,
  );
  readonly unratedText = computed(() => {
    const count = this.unratedCount();
    return this.bySource() ? `${pluralize(count, 'unrated news source')}` : `${pluralize(count, 'unrated article')}`;
  });

  readonly segments = computed<Segment[]>(() => {
    const precise = this.preciseSegments();
    if (precise) {
      return precise;
    }
    const unit = this.bySource() ? 'news source' : 'article';
    if (this.mode() === 'five') {
      return this.slices().map((slice) => ({
        id: slice.lean.toLowerCase(),
        label: LEAN_LABELS[slice.lean],
        pct: slice.pct ?? 0,
        pctText: formatPct(slice.pct) ?? '0%',
        countText: pluralize(slice.count, unit),
        sources: joinList(slice.sources ?? []),
      }));
    }
    const distribution = this.distribution();
    return SIDES.map((side) => ({
      id: side.id,
      label: side.label,
      pct: side.pct(distribution),
      pctText: formatPct(side.pct(distribution)) ?? '0%',
      countText: pluralize(side.count(distribution), unit),
      sources: joinList(this.sourcesFor(side.leans)),
    }));
  });

  readonly ariaLabel = computed(() =>
    `Political coverage: ${this.segments()
      .map((segment) => `${segment.label} ${segment.pctText}`)
      .join(', ')}`,
  );

  private preciseSegments(): Segment[] | null {
    const block = this.bySource() ? this.coverage().preciseBySource : this.coverage().precise;
    const shares = this.mode() === 'five' ? block?.fiveRated : block?.threeRated;
    if (!shares?.some((item) => item.share != null)) {
      return null;
    }
    const unit = this.bySource() ? 'news source' : 'article';
    return shares
      .filter((item) => item.lean !== 'UNRATED')
      .map((item) => ({
        id: item.lean.toLowerCase(),
        label: item.lean in LEAN_LABELS ? LEAN_LABELS[item.lean as ManagementLean] : item.lean,
        pct: item.share ?? 0,
        pctText: formatShare(item.share) ?? '0%',
        countText: pluralize(item.count, unit),
        sources: '',
      }));
  }

  private sourcesFor(leans: ManagementLean[]): string[] {
    const names: string[] = [];
    for (const slice of this.slices()) {
      if (!leans.includes(slice.lean)) {
        continue;
      }
      for (const name of slice.sources ?? []) {
        if (!names.includes(name)) {
          names.push(name);
        }
      }
    }
    return names;
  }
}
