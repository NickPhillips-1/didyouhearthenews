import { ParamMap } from '@angular/router';
import { ManagementSourceTab } from '../../../models';
import type { ManagementSourceQuery } from '../../../story-api.service';
import { SOURCE_SORT_LABELS, SOURCE_TAB_LABELS } from '../shared/copy';

export const SOURCE_PAGE_SIZE = 25;

export type SourceSort = NonNullable<ManagementSourceQuery['sort']>;
export type SourceOrder = NonNullable<ManagementSourceQuery['order']>;

export const SOURCE_TABS = Object.keys(SOURCE_TAB_LABELS) as ManagementSourceTab[];
export const SOURCE_SORTS = Object.keys(SOURCE_SORT_LABELS) as SourceSort[];

/** Everything the News sources table reads from the URL. */
export interface SourcesQuery {
  tab: ManagementSourceTab;
  q: string;
  sort: SourceSort;
  order: SourceOrder;
  page: number;
}

export const DEFAULT_SOURCES_QUERY: SourcesQuery = {
  tab: 'all',
  q: '',
  sort: 'name',
  order: 'asc',
  page: 0,
};

export function readSourcesQuery(params: ParamMap): SourcesQuery {
  const tab = params.get('tab') as ManagementSourceTab | null;
  const sort = params.get('sort') as SourceSort | null;
  const page = Number(params.get('page'));
  return {
    tab: tab && SOURCE_TABS.includes(tab) ? tab : 'all',
    q: (params.get('q') ?? '').trim(),
    sort: sort && SOURCE_SORTS.includes(sort) ? sort : 'name',
    order: params.get('order') === 'desc' ? 'desc' : 'asc',
    page: Number.isInteger(page) && page > 0 ? page : 0,
  };
}

export function sourcesApiQuery(query: SourcesQuery): ManagementSourceQuery {
  return {
    tab: query.tab,
    q: query.q || undefined,
    sort: query.sort,
    order: query.order,
    page: query.page,
    size: SOURCE_PAGE_SIZE,
  };
}

export function sourcesRequestKey(query: SourcesQuery): string {
  return JSON.stringify(sourcesApiQuery(query));
}

export function hasSourceFilters(query: SourcesQuery): boolean {
  return query.tab !== 'all' || !!query.q;
}
