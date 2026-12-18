import { formatCount, isAre, joinList, nounFor, pluralize, pluralNoun } from './plural';
import {
  errorSentence,
  errorStatus,
  formatChange,
  formatDuration,
  formatEstimate,
  formatMetric,
  formatPct,
  formatRate,
  formatRatio,
  relativeTime,
} from './format';
import { estimate, httpError, rate } from '../testing/management-fixtures';

describe('pluralize', () => {
  it('agrees with the count', () => {
    expect(pluralize(0, 'article')).toBe('0 articles');
    expect(pluralize(1, 'article')).toBe('1 article');
    expect(pluralize(2, 'article')).toBe('2 articles');
    expect(pluralize(1, 'story')).toBe('1 story');
    expect(pluralize(5, 'story')).toBe('5 stories');
    expect(pluralize(1, 'news source')).toBe('1 news source');
    expect(pluralize(3, 'news source')).toBe('3 news sources');
    expect(pluralize(2, 'match')).toBe('2 matches');
    expect(pluralize(2, 'day')).toBe('2 days');
    expect(pluralize(2, 'person')).toBe('2 people');
    expect(pluralize(2, 'pair of stories', 'pairs of stories')).toBe('2 pairs of stories');
  });

  it('groups thousands and never prints NaN', () => {
    expect(pluralize(3041, 'article')).toBe('3,041 articles');
    expect(pluralize(Number.NaN, 'article')).toBe('— articles');
    expect(formatCount(null)).toBe('—');
  });

  it('picks verbs and nouns', () => {
    expect(isAre(1)).toBe('is');
    expect(isAre(2)).toBe('are');
    expect(nounFor(1, 'item')).toBe('item');
    expect(nounFor(0, 'item')).toBe('items');
    expect(pluralNoun('reviewed story')).toBe('reviewed stories');
    expect(joinList(['CNN', 'NPR', 'Reuters'])).toBe('CNN, NPR, and Reuters');
    expect(joinList(['CNN', ' '])).toBe('CNN');
  });
});

describe('Management number formatting', () => {
  it('prints a percent only when there is a denominator', () => {
    expect(formatRatio(0.423)).toBe('42%');
    expect(formatRatio(0.004)).toBe('0.4%');
    expect(formatRatio(null)).toBeNull();
    expect(formatRatio(Number.NaN)).toBeNull();
    expect(formatRate(rate())).toBeNull();
    expect(formatRate(rate({ numerator: 0, denominator: 278, ratio: 0 }))).toBe('0%');
    expect(formatPct(null)).toBeNull();
    expect(formatPct(33)).toBe('33%');
  });

  it('hides an estimate until there are enough reviews', () => {
    expect(formatEstimate(estimate({ value: 0.9, enoughData: false }))).toBeNull();
    expect(formatEstimate(estimate({ value: 0.9, enoughData: true }))).toBe('90%');
  });

  it('formats metrics and changes in their unit', () => {
    expect(formatMetric(2.44, 'ARTICLES')).toBe('2.4 articles');
    expect(formatMetric(0.25, 'RATIO')).toBe('25%');
    expect(formatMetric(1234, 'COUNT')).toBe('1,234');
    expect(formatMetric(null, 'COUNT')).toBeNull();
    expect(formatChange(0.1, 'RATIO')).toBe('+10 points');
    expect(formatChange(-0.01, 'RATIO')).toBe('−1 point');
    expect(formatChange(0, 'COUNT')).toBe('0');
    expect(formatDuration(450)).toBe('450 ms');
    expect(formatDuration(1500)).toBe('1.5 seconds');
  });

  it('writes relative times', () => {
    const now = Date.parse('2026-12-17T21:00:00Z');
    expect(relativeTime('2026-12-17T20:59:40Z', now)).toBe('Just now');
    expect(relativeTime('2026-12-17T20:55:00Z', now)).toBe('5 minutes ago');
    expect(relativeTime('2026-12-17T20:00:00Z', now)).toBe('1 hour ago');
    expect(relativeTime('2026-12-15T21:00:00Z', now)).toBe('2 days ago');
    expect(relativeTime(null, now)).toBeNull();
    expect(relativeTime('not a time', now)).toBeNull();
  });

  it('never shows the raw server message for a failure', () => {
    expect(errorStatus(httpError(500))).toBe(500);
    expect(errorStatus({ status: 0 })).toBeNull();
    for (const status of [0, 400, 401, 403, 404, 409, 500, 503]) {
      const sentence = errorSentence(httpError(status));
      expect(sentence).not.toContain('Http failure');
      expect(sentence).not.toContain('Exception');
      expect(sentence.length).toBeGreaterThan(10);
    }
  });
});
