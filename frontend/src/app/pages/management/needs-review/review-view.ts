import { ParamMap } from '@angular/router';
import {
  ManagementChangePreview,
  ManagementDecisionKind,
  ManagementEvaluationAnswer,
  ManagementReviewAnswer,
  ManagementReviewCategory,
  ManagementReviewCounts,
  ManagementReviewHistoryItem,
  ManagementReviewItem,
  ManagementReviewPriority,
  ManagementReviewSide,
  ManagementStoryDetail,
} from '../../../models';
import type { ManagementReviewHistoryQuery, ManagementReviewQuery } from '../../../story-api.service';
import {
  BLOCKED_REASON_LABELS,
  DECISION_LABELS,
  EVALUATION_ANSWER_LABELS,
  LEAN_LABELS,
  REVIEW_ANSWER_LABELS,
  REVIEW_CATEGORY_LABELS,
  REVIEW_PRIORITY_LABELS,
  REVIEW_REASON_LABELS,
  REVIEW_SIDE_KIND_LABELS,
  SUGGESTION_LABELS,
} from '../shared/copy';
import { formatDecimal } from '../shared/format';
import { pluralize } from '../shared/plural';

/** Inbox, the daily accuracy check, or completed reviews. `category=daily` still opens the daily check. */
export type ReviewTab = 'inbox' | 'daily' | 'completed';
export type ReviewPriorityFilter = 'all' | ManagementReviewPriority;
export type ReviewStatusFilter = 'all' | 'new' | 'answered';

export const REVIEW_PAGE_SIZE = 20;

/** Short names for this page. Other pages keep the longer category labels. */
export const INBOX_CATEGORY_LABELS: Record<ManagementReviewCategory, string> = {
  MAY_BELONG_TOGETHER: 'Suggested groups',
  MAY_BE_WRONG: 'Grouping issues',
  POSSIBLE_DUPLICATES: 'Duplicate stories',
  WAITING_FOR_APPROVAL: 'Article approvals',
  NEEDS_RATING: 'Source ratings',
};

export const REVIEW_CATEGORIES = Object.keys(INBOX_CATEGORY_LABELS) as ManagementReviewCategory[];

export interface ReviewQuery {
  tab: ReviewTab;
  category: 'all' | ManagementReviewCategory;
  priority: ReviewPriorityFilter;
  status: ReviewStatusFilter;
  from: string;
  to: string;
  q: string;
  scope: 'all' | 'today';
  corrections: boolean;
  item: string | null;
}

export const DEFAULT_REVIEW_QUERY: ReviewQuery = {
  tab: 'inbox',
  category: 'all',
  priority: 'all',
  status: 'all',
  from: '',
  to: '',
  q: '',
  scope: 'all',
  corrections: false,
  item: null,
};

export function readReviewQuery(params: ParamMap): ReviewQuery {
  const rawCategory = params.get('category');
  const rawTab = params.get('tab');
  const legacyDaily = rawCategory === 'daily';
  const tab: ReviewTab = legacyDaily || rawTab === 'daily' ? 'daily' : rawTab === 'completed' ? 'completed' : 'inbox';
  const category = rawCategory && (REVIEW_CATEGORIES as readonly string[]).includes(rawCategory)
    ? (rawCategory as ManagementReviewCategory)
    : 'all';
  const priority = params.get('priority');
  const status = params.get('status');
  return {
    tab,
    category,
    priority: priority === 'HIGH' || priority === 'MEDIUM' || priority === 'LOW' ? priority : 'all',
    status: status === 'new' || status === 'answered' ? status : 'all',
    from: params.get('from') ?? '',
    to: params.get('to') ?? '',
    q: params.get('q') ?? '',
    scope: params.get('scope') === 'today' ? 'today' : 'all',
    corrections: params.get('corrections') === '1',
    item: params.get('item'),
  };
}

export function reviewApiQuery(query: ReviewQuery, cursor?: string | null): ManagementReviewQuery {
  return {
    category: query.category === 'all' ? undefined : query.category,
    priority: query.priority === 'all' ? undefined : query.priority,
    status: query.status === 'all' ? undefined : query.status,
    q: query.q.trim() || undefined,
    from: query.from || undefined,
    to: query.to || undefined,
    cursor: cursor || undefined,
    size: REVIEW_PAGE_SIZE,
  };
}

export function historyApiQuery(query: ReviewQuery, cursor?: string | null): ManagementReviewHistoryQuery {
  return {
    category: query.category === 'all' ? undefined : query.category,
    q: query.q.trim() || undefined,
    from: query.scope === 'today' ? undefined : query.from || undefined,
    to: query.scope === 'today' ? undefined : query.to || undefined,
    scope: query.scope === 'today' ? 'today' : undefined,
    corrections: query.corrections ? true : undefined,
    cursor: cursor || undefined,
    size: 50,
  };
}

/** True when two queries would load a different inbox page. Selection alone does not. */
export function sameInboxFetch(left: ReviewQuery, right: ReviewQuery): boolean {
  return left.category === right.category
    && left.priority === right.priority
    && left.status === right.status
    && left.from === right.from
    && left.to === right.to
    && left.q === right.q;
}

export function sameHistoryFetch(left: ReviewQuery, right: ReviewQuery): boolean {
  return sameInboxFetch(left, right) && left.scope === right.scope && left.corrections === right.corrections;
}

export function inboxFiltered(query: ReviewQuery): boolean {
  return query.category !== 'all' || query.priority !== 'all' || query.status !== 'all' || !!query.from || !!query.to || !!query.q.trim();
}

export function countFor(counts: ManagementReviewCounts, category: 'all' | ManagementReviewCategory): number {
  switch (category) {
    case 'all':
      return counts.total;
    case 'MAY_BELONG_TOGETHER':
      return counts.mayBelongTogether;
    case 'MAY_BE_WRONG':
      return counts.mayBeWrong;
    case 'POSSIBLE_DUPLICATES':
      return counts.possibleDuplicates;
    case 'WAITING_FOR_APPROVAL':
      return counts.waitingForApproval;
    case 'NEEDS_RATING':
      return counts.needsRating;
  }
}

/**
 * Answers that change what readers see. "I'm not sure", confirming a close call, and marking
 * similar stories as different only record a verdict.
 */
export function answerChangesWebsite(category: ManagementReviewCategory, answer: ManagementReviewAnswer): boolean {
  if (answer === 'NOT_SURE') {
    return false;
  }
  if (category === 'MAY_BE_WRONG' && answer === 'BELONG_TOGETHER') {
    return false;
  }
  if (category === 'POSSIBLE_DUPLICATES' && answer === 'DIFFERENT') {
    return false;
  }
  return category !== 'WAITING_FOR_APPROVAL' && category !== 'NEEDS_RATING';
}

export function actionLabel(category: ManagementReviewCategory, answer: ManagementReviewAnswer): string {
  if (category === 'MAY_BELONG_TOGETHER' && answer === 'BELONG_TOGETHER') {
    return 'Group them';
  }
  if (category === 'MAY_BELONG_TOGETHER' && answer === 'DIFFERENT') {
    return 'Keep separate';
  }
  if (category === 'MAY_BE_WRONG' && answer === 'BELONG_TOGETHER') {
    return 'Keep in this story';
  }
  if (category === 'MAY_BE_WRONG' && answer === 'DIFFERENT') {
    return 'Remove from this story';
  }
  if (category === 'POSSIBLE_DUPLICATES' && answer === 'BELONG_TOGETHER') {
    return 'Merge stories';
  }
  if (category === 'POSSIBLE_DUPLICATES' && answer === 'DIFFERENT') {
    return 'Keep separate';
  }
  return REVIEW_ANSWER_LABELS[answer];
}

export type ReviewShortcut = ManagementReviewAnswer | 'later' | 'next' | 'prev' | 'open' | 'close';

/** J/K move, A accepts, R rejects, S skips, Enter opens, Escape closes. Y/N/U stay as aliases. */
export function reviewShortcut(key: string, answers: readonly ManagementReviewAnswer[]): ReviewShortcut | null {
  if (key === 'Enter') {
    return 'open';
  }
  if (key === 'Escape') {
    return 'close';
  }
  const letter = key.length === 1 ? key.toUpperCase() : '';
  if (letter === 'J') {
    return 'next';
  }
  if (letter === 'K') {
    return 'prev';
  }
  if (letter === 'S' || letter === 'L') {
    return 'later';
  }
  if ((letter === 'A' || letter === 'Y') && answers.includes('BELONG_TOGETHER')) {
    return 'BELONG_TOGETHER';
  }
  if (letter === 'A' && answers.includes('APPROVE')) {
    return 'APPROVE';
  }
  if ((letter === 'R' || letter === 'N') && answers.includes('DIFFERENT')) {
    return 'DIFFERENT';
  }
  if (letter === 'R' && answers.includes('REJECT')) {
    return 'REJECT';
  }
  if (letter === 'U' && answers.includes('NOT_SURE')) {
    return 'NOT_SURE';
  }
  return null;
}

/** Moves the item to the end of this pass and returns the id that should be shown next. */
export function moveToEnd(items: readonly ManagementReviewItem[], id: string): { items: ManagementReviewItem[]; nextId: string } {
  const index = items.findIndex((item) => item.id === id);
  if (index < 0 || items.length < 2) {
    return { items: [...items], nextId: id };
  }
  const next = items[index + 1] ?? items[0];
  const item = items[index];
  return { items: [...items.filter((entry) => entry.id !== id), item], nextId: next.id };
}

/**
 * Keeps the on-screen order. Items from the page being refreshed drop out when the server no
 * longer returns them. Items loaded from later pages stay. New items are appended.
 */
export function mergeReviewItems(
  shown: readonly ManagementReviewItem[],
  fresh: readonly ManagementReviewItem[],
  replaceIds: ReadonlySet<string>,
): ManagementReviewItem[] {
  const freshById = new Map(fresh.map((item) => [item.id, item]));
  const kept = shown.filter((item) => freshById.has(item.id) || !replaceIds.has(item.id)).map((item) => freshById.get(item.id) ?? item);
  const seen = new Set(kept.map((item) => item.id));
  return [...kept, ...fresh.filter((item) => !seen.has(item.id))];
}

export interface SideView {
  headline: string;
  kind: string;
  source: string | null;
  lean: string | null;
  url: string | null;
  storyRef: string | null;
  extra: string | null;
}

export function sideView(side: ManagementReviewSide): SideView {
  const headline = side.headline?.trim() || fallbackHeadline(side.kind);
  const source = side.sourceName?.trim() || null;
  return {
    headline,
    kind: REVIEW_SIDE_KIND_LABELS[side.kind] ?? 'Item',
    source,
    lean: side.lean ? LEAN_LABELS[side.lean] : source ? 'Unrated' : null,
    url: side.url?.trim() || null,
    storyRef: side.storyRef?.trim() || null,
    extra: side.articleCount != null ? pluralize(side.articleCount, 'article') : null,
  };
}

function fallbackHeadline(kind: ManagementReviewSide['kind']): string {
  if (kind === 'SOURCE') {
    return 'Untitled news source';
  }
  if (kind === 'STORY') {
    return 'Untitled story';
  }
  return 'Untitled article';
}

/** Why a category cannot be answered from the grouping buttons. */
export function reviewGuidance(category: ManagementReviewCategory): string | null {
  if (category === 'WAITING_FOR_APPROVAL') {
    return 'Approving this news source lets its articles appear on the website.';
  }
  if (category === 'NEEDS_RATING') {
    return 'A political leaning belongs to the news source. It is a demo catalog label, not a measurement.';
  }
  return null;
}

export function scoreLine(label: string, value: number | null): string | null {
  const shown = formatDecimal(value);
  return shown ? `${label} ${shown}` : null;
}

export function itemHeadline(item: ManagementReviewItem): string {
  return sideView(item.left).headline;
}

export function itemContext(item: ManagementReviewItem): string | null {
  if (!item.right) {
    return item.left.articleCount != null ? pluralize(item.left.articleCount, 'article') : null;
  }
  const right = sideView(item.right);
  return right.headline;
}

export function whyFlagged(item: ManagementReviewItem): string {
  return REVIEW_REASON_LABELS[item.reasonCode] ?? 'It was flagged for a person to check.';
}

/** A stored suggestion for this article, when the story detail includes one. */
export function storedSuggestion(detail: ManagementStoryDetail | null, articleId: number | null): string | null {
  if (!detail || articleId == null) {
    return null;
  }
  const match = detail.suggestions.find((suggestion) => suggestion.articleId === articleId);
  return match ? SUGGESTION_LABELS[match.kind] : null;
}

export function historyHeadline(item: ManagementReviewHistoryItem): string {
  return item.headline.trim() || 'Untitled';
}

export function historyCategory(item: ManagementReviewHistoryItem): string {
  return item.category ? INBOX_CATEGORY_LABELS[item.category] : 'Review';
}

export function historyDecision(code: string | null): string {
  if (!code) {
    return 'Not recorded';
  }
  if (code in DECISION_LABELS) {
    return DECISION_LABELS[code as ManagementDecisionKind];
  }
  return 'Recorded decision';
}

export function historyAnswer(code: string | null): string {
  if (!code) {
    return 'Not recorded';
  }
  if (code in REVIEW_ANSWER_LABELS) {
    return REVIEW_ANSWER_LABELS[code as ManagementReviewAnswer];
  }
  if (code in EVALUATION_ANSWER_LABELS) {
    return EVALUATION_ANSWER_LABELS[code as ManagementEvaluationAnswer];
  }
  return 'Recorded decision';
}

export function historyCorrection(item: ManagementReviewHistoryItem): string {
  if (item.reversedAt) {
    return item.correctionApplied ? 'Yes, then reversed' : 'Reversed';
  }
  return item.correctionApplied ? 'Yes' : 'No';
}

export function previewSentence(preview: ManagementChangePreview | null): string | null {
  if (!preview) {
    return null;
  }
  if (!preview.allowed && preview.blockedReason) {
    return BLOCKED_REASON_LABELS[preview.blockedReason];
  }
  if (preview.visibleToReaders) {
    return 'Readers would see a different story.';
  }
  return 'Saved for the record. Readers would see the same story.';
}

export const ANSWER_ORDER: readonly ManagementReviewAnswer[] = ['BELONG_TOGETHER', 'APPROVE', 'DIFFERENT', 'REJECT', 'NOT_SURE'];

export function orderedAnswers(answers: readonly ManagementReviewAnswer[]): ManagementReviewAnswer[] {
  return ANSWER_ORDER.filter((answer) => answers.includes(answer));
}

export { REVIEW_CATEGORY_LABELS, REVIEW_PRIORITY_LABELS };
