import {
  BiasDistribution,
  ManagementCoverage,
  ManagementCoverageSlice,
  ManagementCoverageView,
  ManagementLean,
} from '../../../models';
import { LEAN_LABELS, NO_RATINGS_MESSAGE, ONE_RATED_SOURCE_MESSAGE } from '../shared/copy';
import type { CoverageMode } from '../shared/coverage-bar.component';
import { formatPct } from '../shared/format';
import { formatCount, isAre, nounFor, pluralize } from '../shared/plural';

/** The three categories readers see. Counts and percents come from the same API distribution. */
const SIDES: {
  label: string;
  leans: ManagementLean[];
  count: (distribution: BiasDistribution) => number;
  pct: (distribution: BiasDistribution) => number;
}[] = [
  { label: 'Left', leans: ['LEFT', 'LEAN_LEFT'], count: (d) => d.left, pct: (d) => d.leftPct },
  { label: 'Center', leans: ['CENTER'], count: (d) => d.center, pct: (d) => d.centerPct },
  { label: 'Right', leans: ['LEAN_RIGHT', 'RIGHT'], count: (d) => d.right, pct: (d) => d.rightPct },
];

export const THREE_WAY_FOLD = 'Left combines Left and Lean left. Right combines Lean right and Right.';
export const FIVE_WAY_FOLD = 'In three categories, Left and Lean left make up Left, and Lean right and Right make up Right.';
export const LEAN_BELONGS_TO_SOURCE = 'A political leaning belongs to the news source, not to the article.';
export const FIRST_ARTICLE_RULE = 'Each news source is counted once, using the rating of its first article in the story.';
export const ROUNDING_NOTE = 'Percentages are rounded to whole numbers so they add up to 100.';
export const NO_PUBLIC_ARTICLES = 'No article of this story is on the website, so there is nothing to count.';

function distributionFor(coverage: ManagementCoverage, view: ManagementCoverageView): BiasDistribution {
  return view === 'by_source' ? coverage.threeWayBySource : coverage.threeWay;
}

function slicesFor(coverage: ManagementCoverage, view: ManagementCoverageView): ManagementCoverageSlice[] {
  return (view === 'by_source' ? coverage.fiveWayBySource : coverage.fiveWay) ?? [];
}

/** True when the bar has percents to show: the same rule the coverage bar uses. */
export function hasRatings(coverage: ManagementCoverage, view: ManagementCoverageView): boolean {
  return coverage.state !== 'NO_RATINGS' && (distributionFor(coverage, view)?.trackedTotal ?? 0) > 0;
}

function namesFor(slices: ManagementCoverageSlice[], leans: ManagementLean[]): string[] {
  const names: string[] = [];
  for (const slice of slices) {
    if (!leans.includes(slice.lean)) {
      continue;
    }
    for (const name of slice.sources ?? []) {
      const clean = name?.trim();
      if (clean && !names.includes(clean)) {
        names.push(clean);
      }
    }
  }
  return names;
}

/** Unrated news source names, or null when there are none. */
export function unratedNames(coverage: ManagementCoverage): string | null {
  const names = (coverage.unratedSourceNames ?? []).map((name) => name?.trim()).filter((name): name is string => !!name);
  return names.length > 0 ? names.join(', ') : null;
}

/** Total articles, unique news sources, rated and unrated: separate facts, each pluralized. */
export function coverageFacts(coverage: ManagementCoverage, view: ManagementCoverageView, article = 'article'): string[] {
  const facts = [pluralize(coverage.articles, article), pluralize(coverage.sources, 'news source')];
  if (view === 'by_source') {
    facts.push(pluralize(coverage.ratedSources, 'rated news source'), pluralize(coverage.unratedSources, 'unrated news source'));
  } else {
    facts.push(pluralize(coverage.ratedArticles, 'rated article'), pluralize(coverage.unratedArticles, 'unrated article'));
  }
  return facts;
}

function ratedLine(count: number, view: ManagementCoverageView): string {
  if (view === 'by_source') {
    return count === 0 ? 'No news source is rated.' : `${pluralize(count, 'news source')} ${isAre(count)} rated.`;
  }
  if (count === 0) {
    return 'No article comes from a rated news source.';
  }
  return `${pluralize(count, 'article')} ${count === 1 ? 'comes' : 'come'} from a rated news source.`;
}

function unratedLine(count: number, unit: string): string {
  return `${pluralize(count, unit)} ${isAre(count)} unrated, so ${count === 1 ? 'it is' : 'they are'} left out of the percentages.`;
}

function categoryLine(label: string, pct: number | null | undefined, count: number, total: number, unit: string, names: string[]): string {
  const share = `${formatCount(count)} of ${formatCount(total)} rated ${nounFor(total, unit)}`;
  const who = names.length > 0 ? ` (${names.join(', ')})` : '';
  return `${label} ${formatPct(pct) ?? '0%'}: ${share}${who}.`;
}

/**
 * "How is this calculated?" for one story, from that story's own numbers. Every percent is the one
 * the API sent; the "2 of 4" beside it is that category's count over the rated total. Nothing here
 * divides counts.
 */
export function explainCoverage(coverage: ManagementCoverage, mode: CoverageMode, view: ManagementCoverageView): string[] {
  if (!(coverage.articles > 0)) {
    return [NO_PUBLIC_ARTICLES];
  }
  const bySource = view === 'by_source';
  const unit = bySource ? 'news source' : 'article';
  const lines = [`${pluralize(coverage.articles, 'article')} from ${pluralize(coverage.sources, 'news source')}.`];
  if (bySource) {
    lines.push(FIRST_ARTICLE_RULE, ratedLine(coverage.ratedSources, view));
    if (coverage.unratedSources > 0) {
      lines.push(unratedLine(coverage.unratedSources, unit));
    }
  } else {
    lines.push(ratedLine(coverage.ratedArticles, view));
    if (coverage.unratedArticles > 0) {
      lines.push(unratedLine(coverage.unratedArticles, unit));
    }
  }
  if (!hasRatings(coverage, view)) {
    lines.push(NO_RATINGS_MESSAGE);
    return lines;
  }
  const distribution = distributionFor(coverage, view);
  const total = distribution.trackedTotal;
  const slices = slicesFor(coverage, view);
  if (mode === 'five') {
    for (const slice of slices) {
      lines.push(categoryLine(LEAN_LABELS[slice.lean], slice.pct, slice.count, total, unit, namesFor([slice], [slice.lean])));
    }
    lines.push(FIVE_WAY_FOLD);
  } else {
    for (const side of SIDES) {
      lines.push(categoryLine(side.label, side.pct(distribution), side.count(distribution), total, unit, namesFor(slices, side.leans)));
    }
    lines.push('Left includes Lean left. Right includes Lean right.');
  }
  lines.push(ROUNDING_NOTE);
  if (coverage.state === 'ONE_RATED_SOURCE') {
    lines.push(ONE_RATED_SOURCE_MESSAGE);
  }
  return lines;
}
