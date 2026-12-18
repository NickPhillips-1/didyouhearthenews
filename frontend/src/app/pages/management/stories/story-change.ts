import {
  BiasDistribution,
  ManagementBlockedReason,
  ManagementChangeKind,
  ManagementChangePreview,
  ManagementChangeRequest,
  ManagementStoryImpact,
} from '../../../models';
import { BLOCKED_REASON_LABELS, IMPACT_STATUS_LABELS } from '../shared/copy';
import { errorCode, errorSentence } from '../shared/format';
import { formatCount, joinList, pluralize } from '../shared/plural';

export const APPLIED_MESSAGE = 'Done. The website is updated.';
export const UNDONE_MESSAGE = 'Undone.';

type ChangeParts = Partial<Pick<ManagementChangeRequest, 'articleId' | 'targetStoryRef' | 'articleIds' | 'headline'>>;

/** Every change starts on the story page and is previewed before it is applied. */
export function changeRequest(kind: ManagementChangeKind, storyRef: string, parts: ChangeParts = {}): ManagementChangeRequest {
  return {
    kind,
    storyRef,
    articleId: parts.articleId ?? null,
    targetStoryRef: parts.targetStoryRef ?? null,
    articleIds: parts.articleIds ?? [],
    headline: parts.headline ?? null,
    reason: null,
    origin: 'STORY_PAGE',
  };
}

/** A plain sentence for a refused change: the server's reason when it sent one, else the status. */
export function changeErrorSentence(error: unknown): string {
  const code = errorCode(error);
  if (code && code in BLOCKED_REASON_LABELS) {
    return BLOCKED_REASON_LABELS[code as ManagementBlockedReason];
  }
  return errorSentence(error);
}

export interface CoverageView {
  distribution: BiasDistribution;
  rated: boolean;
  counts: string;
}

export interface ImpactView {
  key: string;
  title: string;
  headline: string | null;
  status: string;
  articles: string;
  sources: string;
  added: string | null;
  removed: string | null;
  now: CoverageView;
  after: CoverageView;
}

/** "2 Left · 1 Center · 0 Right · 1 unrated". Counts only: the bar shows the API percents. */
export function coverageCounts(distribution: BiasDistribution): string {
  return [
    `${formatCount(distribution.left)} Left`,
    `${formatCount(distribution.center)} Center`,
    `${formatCount(distribution.right)} Right`,
    `${formatCount(distribution.untracked)} unrated`,
  ].join(' · ');
}

function coverageView(distribution: BiasDistribution): CoverageView {
  return { distribution, rated: (distribution?.trackedTotal ?? 0) > 0, counts: coverageCounts(distribution) };
}

function beforeAfter(before: string, after: string): string {
  return before === after ? `${before}, no change` : `${before} → ${after}`;
}

function headlineLine(impact: ManagementStoryImpact): string | null {
  const before = impact.headlineBefore?.trim() || null;
  const after = impact.headlineAfter?.trim() || null;
  if (before && after && before !== after) {
    return `${before} → ${after}`;
  }
  return before ?? after;
}

function impactTitle(impact: ManagementStoryImpact, request: ManagementChangeRequest, other: boolean): string {
  if (impact.ref && impact.ref === request.storyRef) {
    return 'This story';
  }
  if (impact.ref && impact.ref === request.targetStoryRef) {
    return request.kind === 'COMBINE_STORIES' ? 'The story combined into this one' : 'The story it moves to';
  }
  if (other && request.kind === 'SEPARATE_ARTICLES') {
    return 'The new story';
  }
  return 'Another story';
}

function impactView(impact: ManagementStoryImpact, request: ManagementChangeRequest, other: boolean): ImpactView {
  const added = joinList(impact.sourcesAdded ?? []);
  const removed = joinList(impact.sourcesRemoved ?? []);
  return {
    key: `${other ? 'other' : 'story'}-${impact.ref ?? 'new'}`,
    title: impactTitle(impact, request, other),
    headline: headlineLine(impact),
    status: beforeAfter(
      IMPACT_STATUS_LABELS[impact.statusBefore] ?? 'Not recorded',
      IMPACT_STATUS_LABELS[impact.statusAfter] ?? 'Not recorded',
    ),
    articles: beforeAfter(pluralize(impact.articlesBefore, 'article'), pluralize(impact.articlesAfter, 'article')),
    sources: beforeAfter(pluralize(impact.sourcesBefore, 'news source'), pluralize(impact.sourcesAfter, 'news source')),
    added: added || null,
    removed: removed || null,
    now: coverageView(impact.coverageBefore),
    after: coverageView(impact.coverageAfter),
  };
}

/** What readers would see change, story by story, from the server's preview. */
export function previewImpacts(preview: ManagementChangePreview, request: ManagementChangeRequest): ImpactView[] {
  const views = [impactView(preview.story, request, false)];
  if (preview.otherStory) {
    views.push(impactView(preview.otherStory, request, true));
  }
  return views;
}
