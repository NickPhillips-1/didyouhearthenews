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
  bias: string;
  biasLabel: string;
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
}
