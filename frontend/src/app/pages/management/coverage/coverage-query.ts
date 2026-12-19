import { ParamMap } from '@angular/router';
import {
  ManagementCoverageBase,
  ManagementCoverageBasis,
  ManagementCoverageFilter,
  ManagementCoverageMetric,
  ManagementCoverageRange,
  ManagementCoverageSourceSort,
  ManagementCoverageView,
} from '../../../models';
import type { ManagementCoverageHistoryQuery, ManagementCoverageQuery } from '../../../story-api.service';
import {
  COVERAGE_BASE_LABELS,
  COVERAGE_BASIS_LABELS,
  COVERAGE_FILTER_LABELS,
  COVERAGE_METRIC_LABELS,
  COVERAGE_RANGE_LABELS,
  COVERAGE_SORT_LABELS,
  COVERAGE_SOURCE_SORT_LABELS,
  COVERAGE_VIEW_LABELS,
} from '../shared/copy';
import type { CoverageMode } from '../shared/coverage-bar.component';

export const COVERAGE_PAGE_SIZE = 25;

export type CoverageSort = NonNullable<ManagementCoverageQuery['sort']>;

export const COVERAGE_VIEWS = Object.keys(COVERAGE_VIEW_LABELS) as ManagementCoverageView[];
export const COVERAGE_BASES = Object.keys(COVERAGE_BASE_LABELS) as ManagementCoverageBase[];
export const COVERAGE_FILTERS = Object.keys(COVERAGE_FILTER_LABELS) as ManagementCoverageFilter[];
export const COVERAGE_SORTS = Object.keys(COVERAGE_SORT_LABELS) as CoverageSort[];
export const COVERAGE_METRICS = Object.keys(COVERAGE_METRIC_LABELS) as ManagementCoverageMetric[];
export const COVERAGE_RANGES = Object.keys(COVERAGE_RANGE_LABELS) as ManagementCoverageRange[];
export const COVERAGE_BASES_HISTORY = Object.keys(COVERAGE_BASIS_LABELS) as ManagementCoverageBasis[];
export const COVERAGE_SOURCE_SORTS = Object.keys(COVERAGE_SOURCE_SORT_LABELS) as ManagementCoverageSourceSort[];

/** Everything the Political coverage page reads from the URL. */
export interface CoverageQuery {
  view: ManagementCoverageView;
  base: ManagementCoverageBase;
  breakdown: CoverageMode;
  filter: ManagementCoverageFilter;
  q: string;
  sort: CoverageSort;
  page: number;
  source: string;
  from: string;
  to: string;
  range: ManagementCoverageRange;
  metric: ManagementCoverageMetric;
  basis: ManagementCoverageBasis;
  sourceSort: ManagementCoverageSourceSort;
  open: string;
}

export const DEFAULT_COVERAGE_QUERY: CoverageQuery = {
  view: 'by_article',
  base: 'rated',
  breakdown: 'three',
  filter: 'all',
  q: '',
  sort: 'updated',
  page: 0,
  source: '',
  from: '',
  to: '',
  range: '1w',
  metric: 'distribution',
  basis: 'recorded',
  sourceSort: 'articles',
  open: '',
};

export function readCoverageQuery(params: ParamMap): CoverageQuery {
  const view = params.get('view') as ManagementCoverageView | null;
  const base = params.get('base') as ManagementCoverageBase | null;
  const filter = params.get('filter') as ManagementCoverageFilter | null;
  const sort = params.get('sort') as CoverageSort | null;
  const range = params.get('range') as ManagementCoverageRange | null;
  const metric = params.get('metric') as ManagementCoverageMetric | null;
  const basis = params.get('basis') as ManagementCoverageBasis | null;
  const sourceSort = params.get('sourceSort') as ManagementCoverageSourceSort | null;
  const page = Number(params.get('page'));
  return {
    view: view && COVERAGE_VIEWS.includes(view) ? view : 'by_article',
    base: base && COVERAGE_BASES.includes(base) ? base : 'rated',
    breakdown: params.get('breakdown') === 'five' ? 'five' : 'three',
    filter: filter && COVERAGE_FILTERS.includes(filter) ? filter : 'all',
    q: (params.get('q') ?? '').trim(),
    sort: sort && COVERAGE_SORTS.includes(sort) ? sort : 'updated',
    page: Number.isInteger(page) && page > 0 ? page : 0,
    source: (params.get('source') ?? '').trim(),
    from: (params.get('from') ?? '').trim(),
    to: (params.get('to') ?? '').trim(),
    range: range && COVERAGE_RANGES.includes(range) ? range : '1w',
    metric: metric && COVERAGE_METRICS.includes(metric) ? metric : 'distribution',
    basis: basis && COVERAGE_BASES_HISTORY.includes(basis) ? basis : 'recorded',
    sourceSort: sourceSort && COVERAGE_SOURCE_SORTS.includes(sourceSort) ? sourceSort : 'articles',
    open: (params.get('open') ?? '').trim(),
  };
}

export function coverageApiQuery(query: CoverageQuery, ids?: number[]): ManagementCoverageQuery {
  return {
    view: query.view,
    base: query.base,
    filter: query.filter,
    q: query.q || undefined,
    sort: query.sort,
    source: query.source || undefined,
    from: query.from || undefined,
    to: query.to || undefined,
    ids: query.filter === 'front_page' ? ids ?? [] : undefined,
    page: query.page,
    size: COVERAGE_PAGE_SIZE,
  };
}

export function coverageHistoryQuery(query: CoverageQuery): ManagementCoverageHistoryQuery {
  return {
    metric: query.metric,
    range: query.range,
    basis: query.basis,
    view: query.view,
    base: query.base,
  };
}

/** Two queries with the same key ask the API for the same page. Chart and source sort stay out of it. */
export function coverageRequestKey(query: CoverageQuery, ids?: number[]): string {
  return JSON.stringify(coverageApiQuery(query, ids));
}

export function coverageHistoryKey(query: CoverageQuery): string {
  return JSON.stringify(coverageHistoryQuery(query));
}

/** Scope filters change which stories are counted. Breakdown, sort, and the chart do not. */
export function hasCoverageFilters(query: CoverageQuery): boolean {
  return query.filter !== 'all' || !!query.q || !!query.source || !!query.from || !!query.to;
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
