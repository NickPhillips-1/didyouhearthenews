import { ParamMap } from '@angular/router';
import { ManagementStoryCounts, ManagementStoryFilter, ManagementStoryRow, ManagementStorySort } from '../../../models';
import type { ManagementStoryQuery } from '../../../story-api.service';
import { STORY_FILTER_LABELS, STORY_SORT_LABELS, Tone } from '../shared/copy';

export const PAGE_SIZE = 25;
export const STORY_FILTERS = Object.keys(STORY_FILTER_LABELS) as ManagementStoryFilter[];
export const STORY_SORTS = Object.keys(STORY_SORT_LABELS) as ManagementStorySort[];

/** Tabs on the Stories desk. The other filters live in the filters popover. */
export const STORY_TABS = ['all', 'published', 'waiting_for_review', 'hidden'] as const;

export type StoryTab = (typeof STORY_TABS)[number];

export function isStoryTab(filter: ManagementStoryFilter): filter is StoryTab {
  return (STORY_TABS as readonly string[]).includes(filter);
}

export const TAB_LABELS: Record<StoryTab, string> = {
  all: 'All stories',
  published: 'Published',
  waiting_for_review: 'Needs review',
  hidden: 'Hidden',
};

/**
 * Review status is separate from publishing. Grouping issue and Needs review come from stored
 * signals. Reviewed is not claimed: nothing on the row records a finished review.
 */
export function reviewOf(row: { possibleMistake: boolean; waitingCount: number }): { label: string; tone: Tone } {
  if (row.possibleMistake) {
    return { label: 'Grouping issue', tone: 'bad' };
  }
  if (row.waitingCount > 0) {
    return { label: 'Needs review', tone: 'info' };
  }
  return { label: 'Not reviewed', tone: 'muted' };
}

export type StoryOrder = 'asc' | 'desc';

/** Everything the Stories list reads from the URL. Dates are yyyy-mm-dd, or empty. */
export interface StoriesQuery {
  filter: ManagementStoryFilter;
  q: string;
  sort: ManagementStorySort;
  order: StoryOrder;
  from: string;
  to: string;
  source: string;
  page: number;
}

export const DEFAULT_STORIES_QUERY: StoriesQuery = {
  filter: 'all',
  q: '',
  sort: 'updated',
  order: 'desc',
  from: '',
  to: '',
  source: '',
  page: 0,
};

/** What the order button says for each sort. The sort labels already read as "most first". */
export const ORDER_LABELS: Record<ManagementStorySort, Record<StoryOrder, string>> = {
  updated: { desc: 'Most recent first', asc: 'Least recent first' },
  created: { desc: 'Newest first', asc: 'Oldest first' },
  articles: { desc: 'Most first', asc: 'Fewest first' },
  sources: { desc: 'Most first', asc: 'Fewest first' },
  waiting: { desc: 'Most first', asc: 'Fewest first' },
};

const DATE = /^\d{4}-\d{2}-\d{2}$/;

export function isDateValue(value: string | null | undefined): value is string {
  return !!value && DATE.test(value) && Number.isFinite(Date.parse(`${value}T00:00:00Z`));
}

export function readStoriesQuery(params: ParamMap): StoriesQuery {
  const filter = params.get('filter') as ManagementStoryFilter | null;
  const sort = params.get('sort') as ManagementStorySort | null;
  const from = params.get('from');
  const to = params.get('to');
  const page = Number(params.get('page'));
  return {
    filter: filter && STORY_FILTERS.includes(filter) ? filter : 'all',
    q: (params.get('q') ?? '').trim(),
    sort: sort && STORY_SORTS.includes(sort) ? sort : 'updated',
    order: params.get('order') === 'asc' ? 'asc' : 'desc',
    from: isDateValue(from) ? from : '',
    to: isDateValue(to) ? to : '',
    source: (params.get('source') ?? '').trim(),
    page: Number.isInteger(page) && page > 0 ? page : 0,
  };
}

/** The API request for a list query. Dates become the start and end of that day in UTC. */
export function storiesApiQuery(query: StoriesQuery): ManagementStoryQuery {
  return {
    filter: query.filter,
    q: query.q || undefined,
    sort: query.sort,
    order: query.order,
    from: query.from ? `${query.from}T00:00:00.000Z` : undefined,
    to: query.to ? `${query.to}T23:59:59.999Z` : undefined,
    source: query.source || undefined,
    page: query.page,
    size: PAGE_SIZE,
  };
}

export function storiesQueryKey(query: StoriesQuery): string {
  return JSON.stringify(query);
}

/** Sort and order are not filters: clearing filters keeps them. */
export function hasFilters(query: StoriesQuery): boolean {
  return query.filter !== 'all' || !!query.q || !!query.from || !!query.to || !!query.source;
}

/**
 * Fresh rows for the same query, without moving anything the administrator is looking at:
 * rows still returned keep their place with fresh data, new rows go at the end, and rows the
 * server no longer returns are dropped.
 */
export function mergeRows(shown: readonly ManagementStoryRow[], fresh: readonly ManagementStoryRow[]): ManagementStoryRow[] {
  const byRef = new Map(fresh.map((row) => [row.ref, row]));
  const kept = shown.filter((row) => byRef.has(row.ref)).map((row) => byRef.get(row.ref) as ManagementStoryRow);
  const keptRefs = new Set(kept.map((row) => row.ref));
  return [...kept, ...fresh.filter((row) => !keptRefs.has(row.ref))];
}

/** The count beside a filter chip. On the front page is counted in the browser, so it is not here. */
export function filterCount(filter: ManagementStoryFilter, counts: ManagementStoryCounts): number | null {
  switch (filter) {
    case 'all':
      return counts.all;
    case 'published':
      return counts.published;
    case 'hidden':
      return counts.hidden;
    case 'not_published':
      return counts.notPublished;
    case 'waiting_for_review':
      return counts.waitingForReview;
    case 'single_article':
      return counts.singleArticle;
    case 'multi_article':
      return counts.multiArticle;
    case 'multi_source':
      return counts.multiSource;
    case 'possible_mistakes':
      return counts.possibleMistakes;
    case 'recently_updated':
      return counts.recentlyUpdated;
    case 'front_page':
      return null;
  }
}
