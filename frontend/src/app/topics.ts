export interface Subtopic {
  id: string;
  label: string;
  keywords: string[];
}

export interface TopicGroup {
  label: string;
  subtopics: Subtopic[];
}

export interface Topic {
  id: string;
  label: string;
  keywords: string[];
  groups: TopicGroup[];
}

/** Query value is omitted for this id so the default URL stays clean. */
export const FOR_YOU_TOPIC_ID = 'all';

export const TOPICS: Topic[] = [
  { id: FOR_YOU_TOPIC_ID, label: 'For you', keywords: [], groups: [] },
  topic('technology', 'Technology', [
    group('Technology', [
      sub('artificial-intelligence', 'Artificial intelligence', [
        'artificial intelligence', 'generative ai', 'machine learning', 'large language',
        'openai', 'chatgpt', 'anthropic', 'gemini', 'llm', 'a.i.', 'ai'
      ]),
      sub('software-and-computing', 'Software and computing', [
        'software', 'computing', 'cloud computing', 'open source', 'developer', 'operating system'
      ]),
      sub('robotics-and-automation', 'Robotics and automation', [
        'robotics', 'robot', 'automation', 'humanoid'
      ]),
      sub('cybersecurity-and-privacy', 'Cybersecurity and privacy', [
        'cybersecurity', 'cyberattack', 'ransomware', 'data breach', 'privacy', 'hacker', 'hacking'
      ]),
      sub('semiconductors', 'Semiconductors', [
        'semiconductor', 'semiconductors', 'chipmaker', 'tsmc', 'foundry'
      ]),
      sub('quantum-computing', 'Quantum computing', [
        'quantum computing', 'quantum computer', 'qubit'
      ]),
      sub('space-technology', 'Space technology', [
        'space technology', 'spacecraft', 'satellite', 'spacex', 'nasa', 'rocket launch'
      ]),
      sub('biotechnology-and-longevity', 'Biotechnology and longevity', [
        'biotechnology', 'biotech', 'longevity', 'crispr', 'gene editing'
      ]),
      sub('emerging-technologies', 'Emerging technologies', [
        'emerging technology', 'emerging tech'
      ]),
      sub('technology-regulation', 'Technology regulation', [
        'technology regulation', 'tech regulation', 'ai regulation', 'tech antitrust'
      ])
    ])
  ]),
  topic('economy', 'Economy', [
    group('Economy', [
      sub('us-economy', 'US economy', [
        'us economy', 'u.s. economy', 'american economy', 'gdp', 'gross domestic'
      ]),
      sub('federal-reserve', 'Federal Reserve and interest rates', [
        'federal reserve', 'interest rate', 'interest rates', 'jerome powell', 'fomc',
        'rate cut', 'rate hike', 'fed'
      ]),
      sub('inflation', 'Inflation and cost of living', [
        'inflation', 'cost of living', 'consumer price', 'consumer prices', 'cpi'
      ]),
      sub('employment', 'Employment and wages', [
        'employment', 'unemployment', 'wages', 'jobs report', 'jobless claims', 'jobless', 'payrolls', 'payroll'
      ]),
      sub('stock-market', 'Stock market', [
        'stock market', 'stocks', 'nasdaq', 's&p', 'dow jones', 'wall street'
      ]),
      sub('housing-market', 'Housing market', [
        'housing market', 'home prices', 'mortgage rates', 'mortgage'
      ]),
      sub('government-spending', 'Government spending and national debt', [
        'national debt', 'government spending', 'budget deficit', 'treasury'
      ]),
      sub('cryptocurrency', 'Cryptocurrency and blockchain', [
        'cryptocurrency', 'crypto', 'blockchain'
      ]),
      sub('bitcoin', 'Bitcoin and digital assets', [
        'bitcoin', 'digital asset', 'digital assets'
      ]),
      sub('financial-regulation', 'Financial regulation', [
        'financial regulation', 'securities and exchange', 'banking regulation'
      ])
    ])
  ]),
  topic('business', 'Business', [
    group('Business', [
      sub('startups', 'Startups and entrepreneurship', [
        'startup', 'startups', 'entrepreneurship', 'entrepreneur'
      ]),
      sub('venture-capital', 'Venture capital and fundraising', [
        'venture capital', 'fundraising', 'series a', 'series b'
      ]),
      sub('big-tech', 'Big Tech', [
        'big tech', 'apple', 'google', 'microsoft', 'amazon', 'alphabet', 'nvidia'
      ]),
      sub('corporate-strategy', 'Corporate strategy', ['corporate strategy']),
      sub('mergers', 'Mergers and acquisitions', [
        'merger', 'mergers', 'acquisition', 'acquisitions'
      ]),
      sub('ipos', 'IPOs', ['ipo', 'ipos', 'initial public offering']),
      sub('earnings', 'Earnings and financial performance', [
        'earnings', 'quarterly results', 'quarterly earnings'
      ]),
      sub('leadership', 'Leadership and executive changes', [
        'chief executive', 'executive change', 'ceo'
      ]),
      sub('ecommerce', 'E-commerce and consumer trends', [
        'e-commerce', 'ecommerce', 'consumer trend', 'consumer trends', 'retail sales'
      ]),
      sub('emerging-industries', 'Emerging industries', [
        'emerging industry', 'emerging industries'
      ])
    ])
  ]),
  topic('politics', 'Politics', [
    group('Politics', [
      sub('congress', 'Congress', ['congress', 'senate']),
      sub('white-house', 'White House', ['white house']),
      sub('elections', 'Elections', ['election', 'elections', 'campaign']),
      sub('parties', 'Parties', ['democrat', 'republican']),
      sub('administration', 'Administration', ['trump']),
      sub('national-politics', 'National politics', ['politics']),
      sub('supreme-court', 'Supreme Court', ['supreme court', 'scotus']),
      sub('immigration', 'Immigration', ['immigration', 'deportation']),
      sub('justice-department', 'Justice Department', ['justice department']),
      sub('national-security', 'National security', ['pentagon', 'homeland security'])
    ])
  ]),
  topic('media', 'Media', [
    group('Media', [
      sub('movies', 'Movies', [
        'movie', 'movies', 'film', 'films', 'cinema', 'box office'
      ]),
      sub('television', 'Television', [
        'television', 'tv show', 'tv shows', 'tv series', 'sitcom'
      ]),
      sub('streaming', 'Streaming', [
        'streaming service', 'netflix', 'disney+', 'hulu', 'max series'
      ]),
      sub('studios', 'Studios and Hollywood', [
        'hollywood', 'movie studio', 'film studio', 'showrunner'
      ]),
      sub('media-awards', 'Awards', [
        'oscar', 'oscars', 'emmy', 'emmys', 'academy award', 'academy awards'
      ])
    ])
  ])
];

/**
 * Desks that left the catalog. A headline belongs to one of them when its
 * longest keyword beats every desk still on the list. The same rule lives in
 * `CatalogDesk` on the API.
 */
const RETIRED_KEYWORDS = [
  'new music', 'music', 'album', 'albums', 'single release',
  'concert', 'concerts', 'concert tour', 'world tour', 'festival lineup',
  'billboard', 'music chart', 'music charts', 'spotify', 'streaming numbers',
  'singer', 'rapper', 'musician', 'music artist',
  'music industry', 'record label', 'record labels', 'music business',
  'grammy', 'grammys', 'music award', 'music awards',
  'health', 'hospital', 'vaccine', 'fda', 'drug',
  'opinion', 'editorial', 'columnist', 'commentary', 'op-ed', 'oped',
  'science', 'research', 'scientist', 'mars', 'biology', 'genome',
  'climate', 'warming', 'wildfire', 'pollution', 'emission',
  'war', 'ukraine', 'gaza', 'israel', 'nato',
  'nfl', 'nba', 'mlb', 'nhl', 'football', 'basketball', 'baseball', 'soccer',
  'olympic', 'championship',
  'school', 'university', 'college', 'student', 'campus', 'education',
  'restaurant', 'recipe', 'chef', 'travel', 'airline', 'hotel', 'fashion', 'style',
  'crossword', 'horoscope'
];

const CATALOG_KEYWORDS = TOPICS.flatMap((topic) => topic.keywords);
const DESK_TOPICS = TOPICS.filter((item) => item.keywords.length > 0);
const offCatalogCache = new Map<string, boolean>();
const storyTopicCache = new Map<string, Topic | undefined>();
const storyMatchCache = new Map<string, boolean>();
const storySubtopicCache = new Map<string, Subtopic | undefined>();
const shortKeywordPatterns = new Map<string, RegExp>();

/** True when this headline is filed under a desk that is no longer on the list. */
export function offCatalogStory(title: string): boolean {
  const cached = offCatalogCache.get(title);
  if (cached !== undefined) {
    return cached;
  }
  const retired = longestKeyword(title, RETIRED_KEYWORDS);
  const value = retired > 0 && retired >= longestKeyword(title, CATALOG_KEYWORDS);
  offCatalogCache.set(title, value);
  return value;
}

/** Every desk a reader can choose. */
export function onboardingDesks(): Topic[] {
  return TOPICS.filter((topic) => topic.id !== FOR_YOU_TOPIC_ID);
}

/** Unknown topic ids show every story. An unknown subtopic falls back to its chip. */
export function storyMatchesTopic(title: string, topicId: string, subtopicId?: string | null): boolean {
  const topic = TOPICS.find((item) => item.id === topicId);
  if (!topic || topic.keywords.length === 0) {
    return true;
  }
  const key = `${topicId}\0${subtopicId ?? ''}\0${title}`;
  const cached = storyMatchCache.get(key);
  if (cached !== undefined) {
    return cached;
  }
  const keywords = findSubtopic(topicId, subtopicId)?.keywords ?? topic.keywords;
  const haystack = title.toLowerCase();
  const value = keywords.some((keyword) => containsKeyword(haystack, keyword.toLowerCase()));
  storyMatchCache.set(key, value);
  return value;
}

/** Best-matching desk for a mixed front page. Longer keywords win. */
export function storyTopic(title: string): Topic | undefined {
  if (storyTopicCache.has(title)) {
    return storyTopicCache.get(title);
  }
  const value = bestKeywordMatch(title, DESK_TOPICS);
  storyTopicCache.set(title, value);
  return value;
}

/** Desks ranked by coverage on the current list. For you stays off this list. */
export function trendingDesks(stories: { title: string; articleCount: number }[]): Topic[] {
  const skipped = new Set([FOR_YOU_TOPIC_ID]);
  const scores = new Map<string, number>();
  for (const story of stories) {
    const topic = storyTopic(story.title);
    if (!topic || skipped.has(topic.id)) {
      continue;
    }
    scores.set(topic.id, (scores.get(topic.id) ?? 0) + story.articleCount);
  }
  return TOPICS
    .filter((topic) => !skipped.has(topic.id) && (scores.get(topic.id) ?? 0) > 0)
    .sort((left, right) => {
      const byScore = (scores.get(right.id) ?? 0) - (scores.get(left.id) ?? 0);
      if (byScore !== 0) {
        return byScore;
      }
      return TOPICS.indexOf(left) - TOPICS.indexOf(right);
    })
    .slice(0, 5);
}

/** Catalog-ordered ids after following or unfollowing one desk. */
export function toggleFollowedTopicIds(topicIds: string[], topicId: string): string[] {
  const chosen = new Set(topicIds);
  if (chosen.has(topicId)) {
    chosen.delete(topicId);
  } else {
    chosen.add(topicId);
  }
  return TOPICS
    .filter((item) => item.id !== FOR_YOU_TOPIC_ID && chosen.has(item.id))
    .map((item) => item.id);
}

/** Best-matching subtopic once the reader is already inside a desk. */
export function storySubtopic(title: string, topicId: string): Subtopic | undefined {
  const key = `${topicId}\0${title}`;
  if (storySubtopicCache.has(key)) {
    return storySubtopicCache.get(key);
  }
  const topic = TOPICS.find((item) => item.id === topicId);
  const subtopics = topic?.groups.flatMap((column) => column.subtopics) ?? [];
  const value = bestKeywordMatch(title, subtopics);
  storySubtopicCache.set(key, value);
  return value;
}

export function topicLabel(topicId: string, subtopicId?: string | null): string {
  return findSubtopic(topicId, subtopicId)?.label
    ?? TOPICS.find((item) => item.id === topicId)?.label
    ?? 'For you';
}

export function findSubtopic(topicId: string, subtopicId?: string | null): Subtopic | undefined {
  if (!subtopicId) {
    return undefined;
  }
  const topic = TOPICS.find((item) => item.id === topicId);
  for (const column of topic?.groups ?? []) {
    const match = column.subtopics.find((item) => item.id === subtopicId);
    if (match) {
      return match;
    }
  }
  return undefined;
}

function topic(id: string, label: string, groups: TopicGroup[]): Topic {
  const keywords = [...new Set(groups.flatMap((column) => column.subtopics.flatMap((item) => item.keywords)))];
  return { id, label, keywords, groups };
}

function group(label: string, subtopics: Subtopic[]): TopicGroup {
  return { label, subtopics };
}

function sub(id: string, label: string, keywords: string[]): Subtopic {
  return { id, label, keywords };
}

function bestKeywordMatch<T extends { keywords: string[] }>(title: string, items: T[]): T | undefined {
  const haystack = title.toLowerCase();
  let best: { item: T; length: number } | undefined;
  for (const item of items) {
    for (const keyword of item.keywords) {
      const word = keyword.toLowerCase();
      if (!containsKeyword(haystack, word)) {
        continue;
      }
      if (!best || word.length > best.length) {
        best = { item, length: word.length };
      }
    }
  }
  return best?.item;
}

function longestKeyword(title: string, keywords: string[]): number {
  const haystack = title.toLowerCase();
  let best = 0;
  for (const keyword of keywords) {
    const word = keyword.toLowerCase();
    if (containsKeyword(haystack, word) && word.length > best) {
      best = word.length;
    }
  }
  return best;
}

function containsKeyword(haystack: string, keyword: string): boolean {
  // Short tokens must be whole words so "ai" does not match "against".
  if (keyword.length <= 3) {
    let pattern = shortKeywordPatterns.get(keyword);
    if (!pattern) {
      const escaped = keyword.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      pattern = new RegExp(`(?:^|[^a-z0-9])${escaped}(?:$|[^a-z0-9])`, 'i');
      shortKeywordPatterns.set(keyword, pattern);
    }
    return pattern.test(haystack);
  }
  return haystack.includes(keyword);
}
