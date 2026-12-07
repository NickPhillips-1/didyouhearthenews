export type BiasSide = 'LEFT' | 'CENTER' | 'RIGHT';

export interface BiasDistribution {
  left: number;
  center: number;
  right: number;
  untracked: number;
  trackedTotal: number;
  leftPct: number;
  centerPct: number;
  rightPct: number;
}

export interface Article {
  id: number;
  url: string;
  domain: string;
  title: string | null;
  excerpt: string | null;
  imageUrl: string | null;
  publishedAt: string | null;
  outletName: string;
  /** Catalog rating. Stays Untracked when the outlet is not in the catalog. */
  bias: string;
  biasLabel: string;
  /** Five-point lean for the spectrum mark. Null when the article was not counted. */
  displayBias: string | null;
  fetchStatus: 'OK' | 'FAILED';
  fetchError: string | null;
}

export interface Story {
  id: number;
  title: string;
  summary: string | null;
  origin: string;
  createdAt: string;
  distribution: BiasDistribution;
  articles: Article[];
}

export interface SideHeadline {
  side: BiasSide;
  outletName: string;
  title: string;
}

export interface CoveragePoint {
  side: BiasSide;
  outletName: string;
  text: string;
  url: string;
}

export interface RatedSource {
  side: BiasSide;
  outletName: string;
}

export interface StorySummary {
  id: number;
  title: string;
  createdAt: string;
  articleCount: number;
  distribution: BiasDistribution;
  imageUrl: string | null;
  /** One sentence from the reporting. Null when nothing was fetched. */
  summary: string | null;
  /** Two sourced ledes when the sides emphasize different facts. Otherwise empty. */
  difference: CoveragePoint[];
  /** Rated outlets behind the bar, one per tracked article. */
  sources: RatedSource[];
  sides: SideHeadline[];
}

export interface CreateStoryRequest {
  title?: string;
  urls: string[];
}

export interface FeedItem {
  publisherName: string;
  headline: string;
  publishedAt: string | null;
  url: string;
  /** Briefing photo, or the feed photo when the opened story has none. */
  imageUrl: string | null;
  /** This outlet's lean. One untracked article when the domain is off the catalog. */
  distribution: BiasDistribution;
  /** Briefing whose title is this headline. Null until that story exists. */
  storyId: number | null;
}

/** One clip on the Watch shelf. Not a story and not a bias rating. */
export interface WatchClip {
  videoId: string;
  seriesCode: string;
  seriesName: string;
  title: string;
  watchUrl: string;
  embedUrl: string;
  imageUrl: string | null;
  publishedAt: string | null;
}

/** One headline waiting in the editorial cluster queue. */
export interface ClusterReview {
  membershipId: number;
  eventId: number;
  storyId: number | null;
  headline: string;
  candidateTitle: string;
  objectTokens: string;
  veto: string | null;
  objectScore: number;
  cosine: number;
  entityScore: number;
  timeScore: number;
  lemmaScore: number;
  placeScore: number;
  sharedEntities: string[];
}

/** Signed-in reader. topicIds are top-level desks, in topics.ts order. */
export interface Account {
  email: string;
  onboarding: 'choose' | 'ready' | 'done';
  topicIds: string[];
}
