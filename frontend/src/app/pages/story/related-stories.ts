/**
 * Other briefings whose titles share at least two content words with this one.
 * A single shared word ("trade", "ground") is too loose to call a story like this.
 */
export function storiesLikeThis<T extends { id: number; title: string }>(
  title: string,
  stories: readonly T[],
  excludeId: number,
  limit = 4,
): T[] {
  const tokens = titleTokens(title);
  if (tokens.size < 2) {
    return [];
  }
  const ranked: { story: T; shared: number; index: number }[] = [];
  stories.forEach((story, index) => {
    if (story.id === excludeId) {
      return;
    }
    const shared = sharedCount(tokens, titleTokens(story.title));
    if (shared >= 2) {
      ranked.push({ story, shared, index });
    }
  });
  ranked.sort((a, b) => b.shared - a.shared || a.index - b.index);
  return ranked.slice(0, limit).map((row) => row.story);
}

const STOP_WORDS = new Set([
  'about',
  'after',
  'again',
  'against',
  'also',
  'amid',
  'back',
  'been',
  'before',
  'being',
  'between',
  'could',
  'days',
  'during',
  'fires',
  'from',
  'have',
  'here',
  'into',
  'just',
  'major',
  'might',
  'more',
  'most',
  'over',
  'plan',
  'plans',
  'report',
  'reports',
  'said',
  'says',
  'should',
  'since',
  'some',
  'than',
  'that',
  'their',
  'them',
  'then',
  'there',
  'these',
  'this',
  'those',
  'today',
  'tomorrow',
  'under',
  'week',
  'weeks',
  'were',
  'what',
  'when',
  'where',
  'which',
  'while',
  'will',
  'with',
  'would',
  'year',
  'years',
]);

function titleTokens(title: string): Set<string> {
  const folded = title.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
  const words = folded.match(/[a-z0-9]+/g) ?? [];
  return new Set(
    words.filter((word) => word.length >= 4 && !STOP_WORDS.has(word) && !/^\d+$/.test(word)),
  );
}

function sharedCount(left: Set<string>, right: Set<string>): number {
  let count = 0;
  for (const token of left) {
    if (right.has(token)) {
      count += 1;
    }
  }
  return count;
}
