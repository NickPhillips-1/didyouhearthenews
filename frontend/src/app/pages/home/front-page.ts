import { FeedItem, StorySummary } from '../../models';
import { FOR_YOU_TOPIC_ID, offCatalogStory, storyMatchesTopic, storySubtopic, storyTopic } from '../../topics';

/** What the reader asked for: the desk, the subtopic, the search, and the desks they saved. */
export interface FrontPageView {
  topicId: string;
  subtopicId: string | null;
  query: string;
  savedDeskIds: readonly string[];
}

/** A signed-out reader on For you with no search. Management's "On the front page" uses this view. */
export const SIGNED_OUT_FRONT_PAGE: FrontPageView = {
  topicId: FOR_YOU_TOPIC_ID,
  subtopicId: null,
  query: '',
  savedDeskIds: [],
};

export interface EditionDesk {
  label: string;
  query: Record<string, string> | null;
  stories: StorySummary[];
}

export interface Edition {
  top: StorySummary[];
  differences: StorySummary[];
  desks: EditionDesk[];
  all: StorySummary[];
}

/** Today's pictured edition, capped for the Daily Briefing card. */
export interface DailyBriefing {
  lead: StorySummary;
  storyCount: number;
  articleCount: number;
  readMinutes: number;
}

const HOUR = 3600000;
const TOP_LIMIT = 3;
const DIFFERENCE_LIMIT = 2;
const DESK_LIMIT = 6;
const DESK_STORY_LIMIT = 4;
const LATEST_LIMIT = 8;
const BRIEFING_LIMIT = 8;
const TOP_NEWS_LIMIT = 5;
/** On For you, pictured stories under the lead in Top stories, to balance Daily Briefing + Top News Stories. */
const TOP_SUPPORT_LIMIT = TOP_NEWS_LIMIT - 1;

export function timestamp(iso: string | null | undefined): number {
  const time = iso ? Date.parse(iso) : NaN;
  return Number.isFinite(time) && time <= Date.now() ? time : 0;
}

/** Latest report or editorial change, else the briefing date. Future dates are ignored. */
export function eventTime(story: StorySummary): number {
  return Math.max(timestamp(story.reading?.latestReportAt), timestamp(story.reading?.developmentAt))
    || timestamp(story.createdAt);
}

/**
 * Recency plus reviewed impact and evidence. Bonuses are in hours so an old
 * story cannot hold the lead indefinitely. Political labels add nothing.
 */
function rank(story: StorySummary): number {
  const reading = story.reading;
  const time = eventTime(story);
  const recentChange = timestamp(reading?.developmentAt);
  return time + HOUR * (
    (reading?.hasImpact ? 12 : 0)
    + (reading?.hasEvidence ? 8 : 0)
    + (recentChange && time - recentChange <= 24 * HOUR ? 6 : 0)
    + (reading?.origin === 'CLUSTERED' && reading.publicationCount >= 2 ? 2 : 0)
  );
}

/**
 * Clustered coverage whose rated groups differ by at least 50 points.
 * Needs four rated articles from at least three rated publications.
 */
export function uneven(story: StorySummary): boolean {
  const dist = story.distribution;
  if (story.reading?.origin !== 'CLUSTERED' || dist.trackedTotal < 4 || (story.reading?.ratedPublicationCount ?? 0) < 3) {
    return false;
  }
  const counts = [dist.left, dist.center, dist.right];
  return 2 * (Math.max(...counts) - Math.min(...counts)) >= dist.trackedTotal;
}

function titleKey(title: string): string {
  return title.trim().toLowerCase().replace(/\s+/g, ' ');
}

function matchesView(story: StorySummary, view: FrontPageView): boolean {
  if (offCatalogStory(story.title)) {
    return false;
  }
  if (!storyMatchesTopic(story.title, view.topicId, view.subtopicId)) {
    return false;
  }
  const query = view.query.toLowerCase();
  if (!query) {
    return true;
  }
  return [story.title, story.reading?.summary, story.summary]
    .some((text) => text?.toLowerCase().includes(query));
}

/**
 * Finite edition for the current view. Ranked by latest report or development,
 * with reviewed impact and evidence bonuses. Saved desks lead on For you.
 * A title is used once.
 */
export function edition(stories: StorySummary[], view: FrontPageView): Edition {
  const preferSaved = !view.query && view.topicId === FOR_YOU_TOPIC_ID && !view.subtopicId;
  const ranked = stories
    .filter((story) => matchesView(story, view))
    .map((story) => ({
      story,
      score: rank(story),
      time: eventTime(story),
      saved: preferSaved && view.savedDeskIds.some((id) => storyMatchesTopic(story.title, id)),
    }))
    .sort((left, right) =>
      Number(right.saved) - Number(left.saved)
      || right.score - left.score
      || right.time - left.time
    );

  const seen = new Set<number>();
  const titles = new Set<string>();
  const top: StorySummary[] = [];
  const differences: StorySummary[] = [];
  const desks = new Map<string, EditionDesk>();
  const all: StorySummary[] = [];

  for (const { story } of ranked) {
    const title = titleKey(story.title);
    if (seen.has(story.id) || titles.has(title)) {
      continue;
    }
    seen.add(story.id);
    titles.add(title);
    if (top.length < TOP_LIMIT) {
      top.push(story);
    } else if (uneven(story) && differences.length < DIFFERENCE_LIMIT) {
      differences.push(story);
    } else {
      const broad = view.topicId === FOR_YOU_TOPIC_ID;
      const desk = broad ? storyTopic(story.title) : !view.subtopicId ? storySubtopic(story.title, view.topicId) : null;
      const id = desk?.id ?? 'other';
      if (!desks.has(id)) {
        if (desks.size >= DESK_LIMIT) {
          continue;
        }
        desks.set(id, {
          label: desk?.label ?? 'More stories',
          query: !desk ? null : broad ? { topic: id } : { topic: view.topicId, subtopic: id },
          stories: [],
        });
      }
      const rows = desks.get(id)!.stories;
      if (rows.length >= DESK_STORY_LIMIT) {
        continue;
      }
      rows.push(story);
    }
    all.push(story);
  }

  return { top, differences, desks: [...desks.values()], all };
}

/**
 * Ids of the stories the home page shows for a signed-out reader on For you
 * with no search. Latest is a feed of articles and is not part of it.
 */
export function frontPageStoryIds(stories: StorySummary[]): number[] {
  return edition(stories, SIGNED_OUT_FRONT_PAGE).all.map((story) => story.id);
}

/** Feed rows in the order the API returned, capped. Held review headlines stay in the list. */
export function latest(items: FeedItem[]): FeedItem[] {
  return items.slice(0, LATEST_LIMIT);
}

/**
 * Daily Briefing for the reader's pictured edition. The first pictured story
 * of that ranking leads, and it is the same lead as Top stories.
 * Counts cover the pictured stories on the card. The lead title opens that briefing.
 */
export function dailyBriefing(stories: StorySummary[]): DailyBriefing | null {
  const picked = stories.slice(0, BRIEFING_LIMIT);
  const lead = picked[0];
  if (!lead) {
    return null;
  }
  return {
    lead,
    storyCount: picked.length,
    articleCount: picked.reduce((sum, story) => sum + (story.articleCount || 0), 0),
    readMinutes: Math.max(1, picked.length),
  };
}

/** Top News Stories under Daily Briefing. The reader's pictured edition order, capped. */
export function topNewsStories(stories: StorySummary[]): StorySummary[] {
  return stories.slice(0, TOP_NEWS_LIMIT);
}

/** Pictured stories under the For you lead, excluding the lead, capped. */
export function supportingTopStories(all: StorySummary[], leadId: number): StorySummary[] {
  return all.filter((story) => story.id !== leadId).slice(0, TOP_SUPPORT_LIMIT);
}
