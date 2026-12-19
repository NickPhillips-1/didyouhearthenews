import {
  ManagementCoverage,
  ManagementCoverageBase,
  ManagementCoveragePrecise,
  ManagementCoverageShare,
  ManagementCoverageView,
  ManagementLean,
} from '../../../models';
import { LEAN_LABELS } from '../shared/copy';
import type { CoverageMode } from '../shared/coverage-bar.component';

export interface CoverageSegment {
  id: string;
  label: string;
  count: number;
  share: number | null;
}

const SHARE_LABELS: Record<string, string> = {
  LEFT: 'Left',
  LEAN_LEFT: 'Lean left',
  CENTER: 'Center',
  LEAN_RIGHT: 'Lean right',
  RIGHT: 'Right',
  UNRATED: 'Unrated',
  LEFT_GROUP: 'Left',
  RIGHT_GROUP: 'Right',
  COMPLETENESS: 'Rating completeness',
};

export function shareLabel(lean: string): string {
  if (lean in LEAN_LABELS) {
    return LEAN_LABELS[lean as ManagementLean];
  }
  return SHARE_LABELS[lean] ?? lean;
}

export function shareId(lean: string): string {
  if (lean === 'LEFT_GROUP') {
    return 'left';
  }
  if (lean === 'RIGHT_GROUP') {
    return 'right';
  }
  return lean.toLowerCase();
}

/** The precise lists for this measurement. By story is chosen by the caller. */
export function measurementShares(
  precise: ManagementCoveragePrecise | null | undefined,
  base: ManagementCoverageBase,
  mode: CoverageMode,
): ManagementCoverageShare[] {
  if (!precise) {
    return [];
  }
  if (mode === 'five') {
    return base === 'all' ? precise.fiveAll : precise.fiveRated;
  }
  return base === 'all' ? precise.threeAll : precise.threeRated;
}

export function storyPrecise(coverage: ManagementCoverage, view: ManagementCoverageView): ManagementCoveragePrecise {
  return view === 'by_source' ? coverage.preciseBySource : coverage.precise;
}

export function hasShare(shares: ManagementCoverageShare[]): boolean {
  return shares.some((share) => share.share != null);
}

export function countUnit(view: ManagementCoverageView): string {
  if (view === 'by_source') {
    return 'news source';
  }
  if (view === 'by_story') {
    return 'story';
  }
  return 'article';
}

export function denominatorText(view: ManagementCoverageView, base: ManagementCoverageBase): string {
  if (view === 'by_story' && base === 'rated') {
    return 'Each story with rated articles counts equally. Unrated articles are left out of that story’s mix.';
  }
  if (view === 'by_story') {
    return 'Each story counts equally. Unrated articles are part of that story’s mix.';
  }
  if (view === 'by_source' && base === 'rated') {
    return 'Percent of rated news sources. Each source counts once.';
  }
  if (view === 'by_source') {
    return 'Percent of all news sources, including unrated sources. Each source counts once.';
  }
  if (base === 'rated') {
    return 'Percent of articles from rated sources. Unrated articles are left out.';
  }
  return 'Percent of all articles, including unrated sources.';
}

export const METHODOLOGY = [
  'By article, each article counts once, using the political rating of its news source. The wording of the article is not rated.',
  'By unique news source, each news source counts once in the selected stories, however many articles it published.',
  'By story, each story counts equally. Its own article mix is calculated first, then those mixes are averaged.',
  'Left, Lean left, Center, Lean right, and Right are publication ratings. In three categories, Lean left is included in Left and Lean right is included in Right.',
  'Unrated sources are not treated as Center. On “Rated sources” they are left out of the percentages. On “All articles” they are their own category.',
  'An even mix is not evidence of neutrality, factual accuracy, or unbiased reporting. A story does not need equal representation.',
];
