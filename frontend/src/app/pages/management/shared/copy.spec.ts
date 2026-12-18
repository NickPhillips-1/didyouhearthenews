import { ManagementActivityType } from '../../../models';
import { activityItem, evidence } from '../testing/management-fixtures';
import {
  ACTIVITY_SENTENCES,
  ATTENTION_COPY,
  ENUM_LABELS,
  EVIDENCE_SENTENCES,
  FACTOR_SENTENCES,
  METRIC_COPY,
  targetQuery,
  valueLabel,
} from './copy';

/** Reads every string-literal union in the Management block of models.ts, as served by Karma. */
async function contractUnions(): Promise<Map<string, string[]>> {
  const response = await fetch('/base/src/app/models.ts');
  expect(response.ok).withContext('karma.conf.js serves src/app/models.ts').toBeTrue();
  const source = await response.text();
  const start = source.indexOf('Management contract (phase 1)');
  expect(start).withContext('models.ts still has the Management contract block').toBeGreaterThan(0);
  const unions = new Map<string, string[]>();
  for (const match of source.slice(start).matchAll(/export type (Management\w+)\s*=\s*([^;]+);/g)) {
    const body = match[2];
    const values = [...body.matchAll(/'([^']+)'/g)].map((value) => value[1]);
    const leftover = body.replace(/'[^']*'/g, '').replace(/[|\s]/g, '');
    if (values.length > 0 && leftover === '') {
      unions.set(match[1], values);
    }
  }
  return unions;
}

type Entry = string | ((arg: never) => string) | { label: string } | { title: string };

function labelsOf(union: string, value: string, entry: Entry): string[] {
  if (typeof entry === 'string') {
    return [entry];
  }
  if (typeof entry === 'function') {
    const call = entry as (arg: unknown) => string;
    if (union === 'ManagementEvidenceReason') {
      return [call(evidence()), call(evidence({ sharedPeople: ['Jane Doe'], sharedPlaces: ['Ohio'], action: 'vote', spanMinutes: 95 }))];
    }
    if (union === 'ManagementFactorCode') {
      return [call({ code: value, subject: null, count: null, at: null }), call({ code: value, subject: 'Reuters', count: 3, at: '2026-12-01T00:00:00Z' })];
    }
    return [
      call(activityItem({ type: value as ManagementActivityType })),
      call(activityItem({ type: value as ManagementActivityType, sourceName: 'Reuters', actor: 'admin@example.test', count: 2, storyHeadline: 'Farm bill passes', updatedValue: 'single_article_share' })),
    ];
  }
  const labels = ['label' in entry ? entry.label : entry.title];
  if (union === 'ManagementAttentionCode') {
    const copy = ATTENTION_COPY[value as keyof typeof ATTENTION_COPY];
    labels.push(copy.what(0), copy.what(1), copy.what(2), copy.why, copy.action);
  }
  if (union === 'ManagementMetricCode') {
    const copy = METRIC_COPY[value as keyof typeof METRIC_COPY];
    labels.push(copy.explanation, copy.definition);
  }
  return labels;
}

describe('Management copy', () => {
  let unions: Map<string, string[]>;

  beforeAll(async () => {
    unions = await contractUnions();
  });

  it('reads the contract unions from models.ts', () => {
    expect(unions.size).toBeGreaterThan(40);
    expect(unions.get('ManagementLean')).toEqual(['LEFT', 'LEAN_LEFT', 'CENTER', 'LEAN_RIGHT', 'RIGHT']);
  });

  it('has a plain label for every value of every contract union', () => {
    const registry = ENUM_LABELS as unknown as Record<string, Record<string, Entry>>;
    for (const [union, values] of unions) {
      const map = registry[union];
      expect(map).withContext(`copy.ts ENUM_LABELS has no entry for ${union}`).toBeDefined();
      if (!map) {
        continue;
      }
      for (const value of values) {
        const entry = map[value];
        expect(entry).withContext(`${union}.${value} has no label`).toBeDefined();
        if (entry === undefined) {
          continue;
        }
        for (const label of labelsOf(union, value, entry)) {
          expect(typeof label).withContext(`${union}.${value}`).toBe('string');
          expect(label.trim().length).withContext(`${union}.${value} is empty`).toBeGreaterThan(0);
          expect(label).withContext(`${union}.${value} shows its raw code`).not.toBe(value);
          expect(label).withContext(`${union}.${value}: ${label}`).not.toMatch(/\b(undefined|null|NaN)\b|\[object Object\]/i);
        }
      }
    }
  });

  it('has no labels for values that are not in the contract', () => {
    const registry = ENUM_LABELS as unknown as Record<string, Record<string, unknown>>;
    for (const [union, map] of Object.entries(registry)) {
      const values = unions.get(union);
      expect(values).withContext(`${union} is listed in ENUM_LABELS but not in models.ts`).toBeDefined();
      for (const key of Object.keys(map)) {
        expect(values ?? []).withContext(`${union}.${key} is not a contract value`).toContain(key);
      }
    }
  });

  it('writes activity sentences with correct grammar and fallbacks', () => {
    const collected = ACTIVITY_SENTENCES.ARTICLES_COLLECTED;
    expect(collected(activityItem({ sourceName: 'Reuters', count: 1 }))).toBe('1 new article from Reuters was collected.');
    expect(collected(activityItem({ sourceName: 'Reuters', count: 3 }))).toBe('3 new articles from Reuters were collected.');
    expect(collected(activityItem({ sourceName: null, count: null }))).toBe('New articles from a news source were collected.');
    expect(ACTIVITY_SENTENCES.ARTICLE_JOINED(activityItem({ sourceName: 'Reuters' }))).toBe(
      'A new article from Reuters was added to an existing story.',
    );
    expect(ACTIVITY_SENTENCES.ARTICLE_HELD(activityItem())).toBe('A new article is waiting for review.');
    expect(ACTIVITY_SENTENCES.SOURCE_STOPPED(activityItem({ sourceName: null }))).toBe('A news source stopped responding.');
  });

  it('explains evidence only from the fields it is given', () => {
    expect(EVIDENCE_SENTENCES.SAME_PEOPLE_AND_ORGANIZATIONS(evidence({ sharedPeople: ['Jane Doe'], sharedOrganizations: ['Senate'] }))).toBe(
      'They mention the same people and organizations: Jane Doe and Senate.',
    );
    expect(EVIDENCE_SENTENCES.PUBLISHED_CLOSE_TOGETHER(evidence({ spanMinutes: null }))).toBe('They were published around the same time.');
    expect(EVIDENCE_SENTENCES.PUBLISHED_CLOSE_TOGETHER(evidence({ spanMinutes: 120 }))).toBe('They were published within 2 hours of each other.');
  });

  it('writes factor sentences without inventing numbers', () => {
    expect(FACTOR_SENTENCES.VOLUME_CHANGED({ code: 'VOLUME_CHANGED', subject: null, count: null, at: null })).toBe('Article volume changed.');
    expect(FACTOR_SENTENCES.VOLUME_CHANGED({ code: 'VOLUME_CHANGED', subject: null, count: -20, at: null })).toBe('Article volume fell by 20%.');
    expect(FACTOR_SENTENCES.COLLECTION_FAILURES({ code: 'COLLECTION_FAILURES', subject: null, count: 1, at: null })).toBe('1 collection task failed.');
  });

  it('turns codes in previous and updated values into words', () => {
    expect(valueLabel('LEAN_LEFT')).toBe('Lean left');
    expect(valueLabel('HIDDEN')).toBe('Hidden');
    expect(valueLabel('Senate passes the farm bill')).toBe('Senate passes the farm bill');
    expect(valueLabel('   ')).toBeNull();
    expect(valueLabel(null)).toBeNull();
  });

  it('opens the filtered page an attention item points at', () => {
    expect(targetQuery('NEEDS_REVIEW', 'MAY_BE_WRONG')).toEqual({ category: 'MAY_BE_WRONG' });
    expect(targetQuery('NEWS_SOURCES', 'tab=waiting&q=ap')).toEqual({ tab: 'waiting', q: 'ap' });
    expect(targetQuery('SYSTEM_HEALTH', 'COLLECTION')).toEqual({});
    expect(targetQuery('STORIES', null)).toEqual({});
  });
});
