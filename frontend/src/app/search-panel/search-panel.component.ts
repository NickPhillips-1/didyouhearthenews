import {
  AfterViewInit,
  Component,
  ElementRef,
  EventEmitter,
  OnDestroy,
  OnInit,
  Output,
  ViewChild,
} from '@angular/core';

import { Router, RouterLink } from '@angular/router';
import { StoryApiService } from '../story-api.service';
import { StorySummary } from '../models';
import { FOR_YOU_TOPIC_ID, Subtopic, TOPICS, Topic } from '../topics';

interface TopicHit {
  key: string;
  label: string;
  topic: Topic;
  subtopic: Subtopic | null;
}

@Component({
  selector: 'app-search-panel',
  imports: [RouterLink],
  templateUrl: './search-panel.component.html',
  styleUrl: './search-panel.component.css',
})
export class SearchPanelComponent implements OnInit, AfterViewInit, OnDestroy {
  @Output() closed = new EventEmitter<void>();
  @ViewChild('queryInput') queryInput?: ElementRef<HTMLInputElement>;
  @ViewChild('backdrop') backdropRef?: ElementRef<HTMLElement>;
  @ViewChild('panel') panelRef?: ElementRef<HTMLElement>;

  query = '';
  closing = false;
  stories: StorySummary[] = [];
  loading = true;
  error: string | null = null;
  activeIndex = 0;

  private hiddenImages = new Set<number>();
  private finished = false;
  private destroyed = false;
  private closeTimer: number | null = null;

  constructor(
    private api: StoryApiService,
    private router: Router,
  ) {}

  ngOnInit(): void {
    this.api.list().subscribe({
      next: (stories) => {
        this.stories = [...stories].sort(
          (a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt),
        );
        this.loading = false;
      },
      error: () => {
        this.stories = [];
        this.loading = false;
        this.error = 'Could not load stories.';
      },
    });
  }

  ngAfterViewInit(): void {
    this.queryInput?.nativeElement.focus();
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    if (this.closeTimer != null) {
      window.clearTimeout(this.closeTimer);
      this.closeTimer = null;
    }
  }

  get topicHits(): TopicHit[] {
    const q = this.query.trim().toLowerCase();
    if (q.length < 2) {
      return [];
    }
    const hits: TopicHit[] = [];
    const seen = new Set<string>();
    for (const topic of TOPICS) {
      if (labelMatches(topic.label, q)) {
        const key = topic.id;
        if (!seen.has(key)) {
          seen.add(key);
          hits.push({ key, label: topic.label, topic, subtopic: null });
        }
      }
      for (const column of topic.groups) {
        for (const subtopic of column.subtopics) {
          if (!labelMatches(subtopic.label, q)) {
            continue;
          }
          const key = `${topic.id}/${subtopic.id}`;
          if (seen.has(key)) {
            continue;
          }
          seen.add(key);
          hits.push({ key, label: subtopic.label, topic, subtopic });
        }
      }
    }
    return hits.slice(0, 4);
  }

  get storyHits(): StorySummary[] {
    const q = this.query.trim().toLowerCase();
    const matched = q
      ? this.stories.filter((story) => this.storyMatches(story, q))
      : this.stories;
    return matched.slice(0, 6);
  }

  get storyHeading(): string | null {
    if (this.loading || this.error || this.storyHits.length === 0) {
      return null;
    }
    return this.query.trim() ? 'Stories' : 'Trending';
  }

  onInput(event: Event): void {
    this.query = (event.target as HTMLInputElement).value;
    this.activeIndex = 0;
  }

  onKeydown(event: KeyboardEvent): void {
    const total = this.topicHits.length + this.storyHits.length;
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      if (total === 0) {
        return;
      }
      const delta = event.key === 'ArrowDown' ? 1 : -1;
      this.activeIndex = (this.activeIndex + delta + total) % total;
      this.scrollActive();
      return;
    }
    if (event.key === 'Enter') {
      event.preventDefault();
      this.openActive();
      return;
    }
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.close();
    }
  }

  showImage(story: StorySummary): boolean {
    return !!story.imageUrl && !this.hiddenImages.has(story.id);
  }

  hideImage(id: number): void {
    this.hiddenImages.add(id);
  }

  meta(story: StorySummary): string {
    const count = story.articleCount;
    const sources = count === 1 ? '1 source' : `${count} sources`;
    const when = relativeTime(story.createdAt);
    return when ? `${sources} · ${when}` : sources;
  }

  topicParams(hit: TopicHit): { topic: string; subtopic?: string } | null {
    if (hit.subtopic) {
      return { topic: hit.topic.id, subtopic: hit.subtopic.id };
    }
    return hit.topic.id === FOR_YOU_TOPIC_ID ? null : { topic: hit.topic.id };
  }

  openTopic(hit: TopicHit): void {
    this.router.navigate(['/'], { queryParams: this.topicParams(hit) ?? {} });
    this.close();
  }

  openStory(story: StorySummary): void {
    this.router.navigate(['/stories', story.id]);
    this.close();
  }

  close(): void {
    if (this.finished || this.closing) {
      return;
    }
    this.closing = true;
    const panel = this.panelRef?.nativeElement;
    if (
      !panel ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      this.finish();
      return;
    }
    let panelAnim: Animation;
    try {
      panelAnim = this.playOut(panel, [
        { opacity: 0, transform: 'translate3d(0, -6px, 0) scale(0.988)' },
      ]);
      const backdrop = this.backdropRef?.nativeElement;
      if (backdrop) {
        this.playOut(backdrop, [{ opacity: 0 }]);
      }
    } catch {
      this.finish();
      return;
    }
    const done = () => this.finish();
    panelAnim.finished.then(done, done);
    this.closeTimer = window.setTimeout(done, 420);
  }

  private finish(): void {
    if (this.finished) {
      return;
    }
    this.finished = true;
    if (this.closeTimer != null) {
      window.clearTimeout(this.closeTimer);
      this.closeTimer = null;
    }
    if (this.destroyed) {
      return;
    }
    queueMicrotask(() => {
      if (!this.destroyed) {
        this.closed.emit();
      }
    });
  }

  private playOut(el: HTMLElement, keyframes: Keyframe[]): Animation {
    for (const animation of [...el.getAnimations()]) {
      if (typeof animation.commitStyles === 'function') {
        try {
          animation.commitStyles();
        } catch {
          // A finished or idle animation has nothing to commit.
        }
      }
      animation.cancel();
    }
    el.style.animation = 'none';
    return el.animate(keyframes, {
      duration: 240,
      easing: 'cubic-bezier(0.4, 0, 0.2, 1)',
      fill: 'forwards',
    });
  }

  private openActive(): void {
    const topics = this.topicHits;
    if (this.activeIndex < topics.length) {
      const hit = topics[this.activeIndex];
      if (hit) {
        this.openTopic(hit);
      }
      return;
    }
    const story = this.storyHits[this.activeIndex - topics.length];
    if (story) {
      this.openStory(story);
    }
  }

  private scrollActive(): void {
    const id = `search-hit-${this.activeIndex}`;
    requestAnimationFrame(() =>
      document.getElementById(id)?.scrollIntoView({ block: 'nearest' }),
    );
  }

  private storyMatches(story: StorySummary, query: string): boolean {
    if (story.title.toLowerCase().includes(query)) {
      return true;
    }
    if ((story.summary ?? '').toLowerCase().includes(query)) {
      return true;
    }
    return (story.sources ?? []).some((source) =>
      source.outletName.toLowerCase().includes(query),
    );
  }
}

function labelMatches(label: string, query: string): boolean {
  const q = query.replace(/[^a-z0-9]/g, '');
  if (q.length < 2) {
    return false;
  }
  const compact = label.toLowerCase().replace(/[^a-z0-9]/g, '');
  if (compact.startsWith(q)) {
    return true;
  }
  return label
    .toLowerCase()
    .split(/[^a-z0-9]+/)
    .some((word) => word.startsWith(q));
}

function relativeTime(iso: string): string {
  const then = Date.parse(iso);
  if (Number.isNaN(then)) {
    return '';
  }
  const minutes = Math.floor(Math.max(0, Date.now() - then) / 60000);
  if (minutes < 1) {
    return 'just now';
  }
  if (minutes < 60) {
    return `${minutes}m ago`;
  }
  const hours = Math.floor(minutes / 60);
  if (hours < 24) {
    return `${hours}h ago`;
  }
  const days = Math.floor(hours / 24);
  if (days < 7) {
    return `${days}d ago`;
  }
  return new Date(then).toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
  });
}
