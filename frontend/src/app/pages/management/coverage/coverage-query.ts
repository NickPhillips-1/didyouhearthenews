import { ParamMap } from '@angular/router';
import { ManagementCoverageFilter, ManagementCoverageView } from '../../../models';
import type { ManagementCoverageQuery } from '../../../story-api.service';
import { COVERAGE_FILTER_LABELS, COVERAGE_SORT_LABELS, COVERAGE_VIEW_LABELS } from '../shared/copy';
import type { CoverageMode } from '../shared/coverage-bar.component';

export const COVERAGE_PAGE_SIZE = 25;

export type CoverageSort = NonNullable<ManagementCoverageQuery['sort']>;

export const COVERAGE_VIEWS = Object.keys(COVERAGE_VIEW_LABELS) as ManagementCoverageView[];
export const COVERAGE_FILTERS = Object.keys(COVERAGE_FILTER_LABELS) as ManagementCoverageFilter[];
export const COVERAGE_SORTS = Object.keys(COVERAGE_SORT_LABELS) as CoverageSort[];

/** Everything the Political coverage page reads from the URL. breakdown never reaches the API. */
export interface CoverageQuery {
  view: ManagementCoverageView;
  breakdown: CoverageMode;
  filter: ManagementCoverageFilter;
  q: string;
  sort: CoverageSort;
  page: number;
}

export const DEFAULT_COVERAGE_QUERY: CoverageQuery = {
  view: 'by_article',
  breakdown: 'three',
  filter: 'all',
  q: '',
  sort: 'updated',
  page: 0,
};

export function readCoverageQuery(params: ParamMap): CoverageQuery {
  const view = params.get('view') as ManagementCoverageView | null;
  const filter = params.get('filter') as ManagementCoverageFilter | null;
  const sort = params.get('sort') as CoverageSort | null;
  const page = Number(params.get('page'));
  return {
    view: view && COVERAGE_VIEWS.includes(view) ? view : 'by_article',
    breakdown: params.get('breakdown') === 'five' ? 'five' : 'three',
    filter: filter && COVERAGE_FILTERS.includes(filter) ? filter : 'all',
    q: (params.get('q') ?? '').trim(),
    sort: sort && COVERAGE_SORTS.includes(sort) ? sort : 'updated',
    page: Number.isInteger(page) && page > 0 ? page : 0,
  };
}

export function coverageApiQuery(query: CoverageQuery): ManagementCoverageQuery {
  return {
    view: query.view,
    filter: query.filter,
    q: query.q || undefined,
    sort: query.sort,
    page: query.page,
    size: COVERAGE_PAGE_SIZE,
  };
}

/** Two queries with the same key ask the API for the same page. */
export function coverageRequestKey(query: CoverageQuery): string {
  return JSON.stringify(coverageApiQuery(query));
}

/** View, breakdown, and sort change how stories are shown, not which ones match. */
export function hasCoverageFilters(query: CoverageQuery): boolean {
  return query.filter !== 'all' || !!query.q;
}

/**
 * Fresh rows for the same request, without moving what is on screen: rows still returned keep
 * their place with fresh data, new rows go at the end, and rows the server dropped disappear.
 */
export function mergeInPlace<T>(shown: readonly T[], fresh: readonly T[], key: (item: T) => string): T[] {
  const byKey = new Map(fresh.map((item) => [key(item), item]));
  const kept = shown.filter((item) => byKey.has(key(item))).map((item) => byKey.get(key(item)) as T);
  const keptKeys = new Set(kept.map(key));
  return [...kept, ...fresh.filter((item) => !keptKeys.has(key(item)))];
}
