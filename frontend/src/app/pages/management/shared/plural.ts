const COUNT_FORMAT = new Intl.NumberFormat('en-US');

/** Words whose plural is not a suffix. Keys are lower case. */
const IRREGULAR: Record<string, string> = {
  person: 'people',
  child: 'children',
  analysis: 'analyses',
};

/** "1,234". A count that is not a finite number prints as a dash, never NaN. */
export function formatCount(count: number | null | undefined): string {
  return typeof count === 'number' && Number.isFinite(count) ? COUNT_FORMAT.format(count) : '—';
}

/**
 * Plural of a noun phrase. Only the last word changes:
 * "news source" → "news sources", "story" → "stories", "match" → "matches".
 */
export function pluralNoun(one: string): string {
  const match = /^(.*?)([A-Za-z']+)$/.exec(one);
  if (!match) {
    return one;
  }
  const [, head, word] = match;
  const irregular = IRREGULAR[word.toLowerCase()];
  if (irregular) {
    return head + irregular;
  }
  if (/[^aeiou]y$/i.test(word)) {
    return head + word.slice(0, -1) + 'ies';
  }
  if (/(s|x|z|ch|sh)$/i.test(word)) {
    return head + word + 'es';
  }
  return head + word + 's';
}

/** The noun that agrees with a count: 1 story, 0 stories, 2 stories. */
export function nounFor(count: number | null | undefined, one: string, many?: string): string {
  return count === 1 ? one : many ?? pluralNoun(one);
}

/** A count with its noun: "1 article", "2 articles", "1 news source", "5 stories". */
export function pluralize(count: number | null | undefined, one: string, many?: string): string {
  return `${formatCount(count)} ${nounFor(count, one, many)}`;
}

/** "is" for one, "are" otherwise. */
export function isAre(count: number | null | undefined): string {
  return count === 1 ? 'is' : 'are';
}

/** "was" for one, "were" otherwise. */
export function wasWere(count: number | null | undefined): string {
  return count === 1 ? 'was' : 'were';
}

/** "has" for one, "have" otherwise. */
export function hasHave(count: number | null | undefined): string {
  return count === 1 ? 'has' : 'have';
}

/** "A, B, and C" with an Oxford comma. */
export function joinList(items: readonly string[]): string {
  const clean = items.map((item) => item.trim()).filter((item) => item.length > 0);
  if (clean.length <= 1) {
    return clean[0] ?? '';
  }
  if (clean.length === 2) {
    return `${clean[0]} and ${clean[1]}`;
  }
  return `${clean.slice(0, -1).join(', ')}, and ${clean[clean.length - 1]}`;
}
