import { ParamMap } from '@angular/router';
import {
  ManagementReviewAnswer,
  ManagementReviewCategory,
  ManagementReviewCounts,
  ManagementReviewItem,
  ManagementReviewSide,
} from '../../../models';
import type { ManagementReviewQuery } from '../../../story-api.service';
import { LEAN_LABELS, REVIEW_CATEGORY_LABELS, REVIEW_SIDE_KIND_LABELS } from '../shared/copy';
import { formatDecimal } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';

/** Needs review categories, plus the daily accuracy check the Overview page links to. */
export type ReviewFilter = 'all' | 'daily' | ManagementReviewCategory;

export const REVIEW_CATEGORIES = Object.keys(REVIEW_CATEGORY_LABELS) as ManagementReviewCategory[];

export const REVIEW_FILTERS: readonly ReviewFilter[] = ['all', ...REVIEW_CATEGORIES, 'daily'];

export const REVIEW_PAGE_SIZE = 20;

export const DAILY_TAB_LABEL = "Today's pairs";

export interface ReviewQuery {
  category: ReviewFilter;
}

export const DEFAULT_REVIEW_QUERY: ReviewQuery = { category: 'all' };

export function readReviewQuery(params: ParamMap): ReviewQuery {
  const category = params.get('category');
  return { category: category && (REVIEW_FILTERS as readonly string[]).includes(category) ? (category as ReviewFilter) : 'all' };
}

/** `daily` is a page on this screen. It is not a review-item category. */
export function reviewApiQuery(query: ReviewQuery, cursor?: string | null): ManagementReviewQuery {
  return {
    category: query.category === 'all' || query.category === 'daily' ? undefined : query.category,
    cursor: cursor || undefined,
    size: query.category === 'daily' ? 1 : REVIEW_PAGE_SIZE,
  };
}

export function countFor(counts: ManagementReviewCounts, category: ReviewFilter): number | null {
  switch (category) {
    case 'daily':
      return null;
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

/** "3 of 10 done". Null when there is nothing in this pass. */
export function progressLabel(done: number, remaining: number): string | null {
  const total = done + remaining;
  if (!(total > 0)) {
    return null;
  }
  return `${formatCount(done)} of ${formatCount(total)} done`;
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

export type ReviewShortcut = ManagementReviewAnswer | 'later' | 'next' | 'prev';

/** Y/A belong or approve, N/R different or reject, U not sure, L later, J/K move. */
export function reviewShortcut(key: string, answers: readonly ManagementReviewAnswer[]): ReviewShortcut | null {
  const letter = key.length === 1 ? key.toUpperCase() : '';
  if (letter === 'Y' && answers.includes('BELONG_TOGETHER')) {
    return 'BELONG_TOGETHER';
  }
  if (letter === 'A' && answers.includes('APPROVE')) {
    return 'APPROVE';
  }
  if (letter === 'A' && answers.includes('BELONG_TOGETHER')) {
    return 'BELONG_TOGETHER';
  }
  if (letter === 'N' && answers.includes('DIFFERENT')) {
    return 'DIFFERENT';
  }
  if (letter === 'R' && answers.includes('REJECT')) {
    return 'REJECT';
  }
  if (letter === 'R' && answers.includes('DIFFERENT')) {
    return 'DIFFERENT';
  }
  if (letter === 'U' && answers.includes('NOT_SURE')) {
    return 'NOT_SURE';
  }
  if (letter === 'L') {
    return 'later';
  }
  if (letter === 'J') {
    return 'next';
  }
  if (letter === 'K') {
    return 'prev';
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

export function filterLabel(category: ReviewFilter): string {
  return category === 'all' ? 'All' : category === 'daily' ? DAILY_TAB_LABEL : REVIEW_CATEGORY_LABELS[category];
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

/** Why a category cannot be answered from this page. */
export function reviewGuidance(category: ManagementReviewCategory): string | null {
  if (category === 'WAITING_FOR_APPROVAL') {
    return "Approval is set in news-rater.ingest.sources and depends on a publishing grant. This page can't approve the news source.";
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

export const ANSWER_ORDER: readonly ManagementReviewAnswer[] = ['BELONG_TOGETHER', 'APPROVE', 'DIFFERENT', 'REJECT', 'NOT_SURE'];

export function orderedAnswers(answers: readonly ManagementReviewAnswer[]): ManagementReviewAnswer[] {
  return ANSWER_ORDER.filter((answer) => answers.includes(answer));
}
