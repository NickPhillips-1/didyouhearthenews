import { StorySummary } from '../../models';
import { FOR_YOU_TOPIC_ID, retiredLifeStory, storyMatchesTopic, storySubtopic, storyTopic } from '../../topics';

export type StorySegment =
  | { id: number; kind: 'spread'; lead: StorySummary; side: StorySummary[] }
  | { id: number; kind: 'row'; stories: StorySummary[] }
  | { id: number; kind: 'band'; stories: StorySummary[] };

export type TopicBlock = {
  id: string;
  label: string;
  topicId: string;
  subtopicId: string | null;
  storyIds: number[];
  segments: StorySegment[];
};

export type FrontBoard = {
  today: StorySummary[];
  underLead: StorySummary[];
  remainder: StorySummary[];
};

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

const RAIL_SIZE = 6;
const TODAY_LIMIT = 3;
const TODAY_MINIMUM = 5;
const UNDER_LEAD_LIMIT = 2;
/** Desk bands and More stories stop here so the front page stays a finite scroll. */
const TOPIC_BLOCK_LIMIT = 3;
const TOPIC_BLOCK_STORY_LIMIT = 6;
const MORE_STORIES_LIMIT = 9;

/** Stories matching the desk and the search, with saved desks first on For you. */
export function visibleStories(stories: StorySummary[], view: FrontPageView): StorySummary[] {
  const q = view.query.toLowerCase();
  const matched = stories.filter((story) => {
    if (retiredLifeStory(story.title)) {
      return false;
    }
    if (!storyMatchesTopic(story.title, view.topicId, view.subtopicId)) {
      return false;
    }
    if (!q) {
      return true;
    }
    return story.title.toLowerCase().includes(q) || (story.summary ?? '').toLowerCase().includes(q);
  });
  return partitionSavedDesks(matched, view);
}

/**
 * Lead stays the first visible story. Everything else is ranked once:
 * article count, then tracked total, then the current list order.
 * Saved desks then lead the rows under the lead, still in that rank
 * inside each tier. A story id is used once.
 */
export function frontBoard(visible: StorySummary[], view: FrontPageView): FrontBoard {
  const ordered = partitionSavedDesks(rankStories(visible.slice(1)), view);
  const today: StorySummary[] = [];
  if (ordered.length >= TODAY_MINIMUM) {
    const seenTopics = new Set<string>();
    for (const story of ordered) {
      if (today.length >= TODAY_LIMIT) {
        break;
      }
      const topicKey = storyTopic(story.title)?.id ?? '';
      if (seenTopics.has(topicKey)) {
        continue;
      }
      seenTopics.add(topicKey);
      today.push(story);
    }
  }
  const todayIds = new Set(today.map((story) => story.id));
  const afterToday = ordered.filter((story) => !todayIds.has(story.id));
  return {
    today,
    underLead: afterToday.slice(0, UNDER_LEAD_LIMIT),
    remainder: afterToday.slice(UNDER_LEAD_LIMIT),
  };
}

/**
 * Related stories leave the mixed list. Three or more on one desk become a section.
 * Inside a desk, the same rule uses its subtopics.
 */
export function topicBlocks(remainder: StorySummary[], view: FrontPageView): TopicBlock[] {
  if (view.subtopicId) {
    return [];
  }
  const stories = remainder;
  const narrowed = view.topicId !== FOR_YOU_TOPIC_ID;
  const buckets = new Map<string, TopicBlock & { firstIndex: number; stories: StorySummary[] }>();
  stories.forEach((story, index) => {
    const match = narrowed ? storySubtopic(story.title, view.topicId) : storyTopic(story.title);
    if (!match) {
      return;
    }
    const id = narrowed ? `${view.topicId}:${match.id}` : match.id;
    let bucket = buckets.get(id);
    if (!bucket) {
      bucket = {
        id,
        label: match.label,
        topicId: narrowed ? view.topicId : match.id,
        subtopicId: narrowed ? match.id : null,
        storyIds: [],
        segments: [],
        stories: [],
        firstIndex: index
      };
      buckets.set(id, bucket);
    }
    bucket.stories.push(story);
    bucket.storyIds.push(story.id);
  });
  return [...buckets.values()]
    .filter((bucket) => bucket.stories.length >= 3)
    .filter((bucket) => !(narrowed && bucket.stories.length === stories.length && buckets.size === 1))
    .sort((a, b) => a.firstIndex - b.firstIndex)
    .slice(0, TOPIC_BLOCK_LIMIT)
    .map((bucket) => {
      const shown = bucket.stories.slice(0, TOPIC_BLOCK_STORY_LIMIT);
      return {
        id: bucket.id,
        label: bucket.label,
        topicId: bucket.topicId,
        subtopicId: bucket.subtopicId,
        storyIds: shown.map((story) => story.id),
        segments: segmentsFor(shown)
      };
    });
}

export function storiesOutsideTopics(remainder: StorySummary[], blocks: TopicBlock[]): StorySummary[] {
  const grouped = new Set(blocks.flatMap((block) => block.storyIds));
  return remainder.filter((story) => !grouped.has(story.id));
}

/** Last stories leave the grid and close the page as a sideways row. */
export function railStories(outside: StorySummary[]): StorySummary[] {
  if (outside.length <= 10) {
    return [];
  }
  return outside.slice(-RAIL_SIZE);
}

/**
 * More stories is a sequence of segments, not one grid.
 * Spread, then a row of three, then a wide pair. A short tail closes the list.
 */
export function storySegments(outside: StorySummary[], rail: StorySummary[]): StorySegment[] {
  const railIds = new Set(rail.map((story) => story.id));
  const stories = outside
    .filter((story) => !railIds.has(story.id))
    .slice(0, MORE_STORIES_LIMIT);
  return segmentsFor(stories);
}

export function segmentsFor(stories: StorySummary[]): StorySegment[] {
  const segments: StorySegment[] = [];
  let index = 0;
  let pattern = 0;
  while (index < stories.length) {
    const remaining = stories.length - index;
    if (remaining < 3) {
      segments.push({
        id: stories[index].id,
        kind: remaining === 1 ? 'band' : 'row',
        stories: stories.slice(index)
      });
      break;
    }
    const step = pattern % 3;
    if (step === 0) {
      segments.push({
        id: stories[index].id,
        kind: 'spread',
        lead: stories[index],
        side: [stories[index + 1], stories[index + 2]]
      });
      index += 3;
    } else if (step === 1) {
      segments.push({
        id: stories[index].id,
        kind: 'row',
        stories: stories.slice(index, index + 3)
      });
      index += 3;
    } else {
      segments.push({
        id: stories[index].id,
        kind: 'band',
        stories: stories.slice(index, index + 2)
      });
      index += 2;
    }
    pattern += 1;
  }
  return segments;
}

/**
 * Ids of the stories the home page shows for a signed-out reader on For you with no search: the lead,
 * Today, the rows under the lead, the desk bands, More stories, and Keep reading. Latest is a feed of
 * articles and is not part of it.
 */
export function frontPageStoryIds(stories: StorySummary[]): number[] {
  const view = SIGNED_OUT_FRONT_PAGE;
  const visible = visibleStories(stories, view);
  if (visible.length === 0) {
    return [];
  }
  const board = frontBoard(visible, view);
  const blocks = topicBlocks(board.remainder, view);
  const outside = storiesOutsideTopics(board.remainder, blocks);
  const rail = railStories(outside);
  const more = storySegments(outside, rail).flatMap((segment) =>
    segment.kind === 'spread' ? [segment.lead, ...segment.side] : segment.stories,
  );
  const ids = [
    visible[0].id,
    ...board.underLead.map((story) => story.id),
    ...board.today.map((story) => story.id),
    ...blocks.flatMap((block) => block.storyIds),
    ...more.map((story) => story.id),
    ...rail.map((story) => story.id),
  ];
  return [...new Set(ids)];
}

/** For you, with saved desks and no search: matching stories keep their order and come first. */
function partitionSavedDesks(stories: StorySummary[], view: FrontPageView): StorySummary[] {
  if (!prefersSavedDesks(view)) {
    return stories;
  }
  const lead: StorySummary[] = [];
  const rest: StorySummary[] = [];
  for (const story of stories) {
    if (view.savedDeskIds.some((id) => storyMatchesTopic(story.title, id))) {
      lead.push(story);
    } else {
      rest.push(story);
    }
  }
  return lead.concat(rest);
}

function prefersSavedDesks(view: FrontPageView): boolean {
  return view.topicId === FOR_YOU_TOPIC_ID
    && !view.subtopicId
    && !view.query
    && view.savedDeskIds.length > 0;
}

function rankStories(stories: StorySummary[]): StorySummary[] {
  return stories
    .map((story, index) => ({ story, index }))
    .sort((left, right) => {
      const byCount = right.story.articleCount - left.story.articleCount;
      if (byCount !== 0) {
        return byCount;
      }
      const byTracked = right.story.distribution.trackedTotal - left.story.distribution.trackedTotal;
      if (byTracked !== 0) {
        return byTracked;
      }
      return left.index - right.index;
    })
    .map((entry) => entry.story);
}
