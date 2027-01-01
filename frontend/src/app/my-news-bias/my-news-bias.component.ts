import { Component, effect } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AccountApiService } from '../account-api.service';
import { BiasBarComponent } from '../bias-bar/bias-bar.component';
import { BiasDistribution, StorySummary } from '../models';
import { ReadingHistoryService } from '../reading-history.service';
import { StoryApiService } from '../story-api.service';

const EMPTY: BiasDistribution = {
  left: 0,
  center: 0,
  right: 0,
  untracked: 0,
  trackedTotal: 0,
  leftPct: 0,
  centerPct: 0,
  rightPct: 0
};

@Component({
  selector: 'app-my-news-bias',
  imports: [RouterLink, BiasBarComponent],
  templateUrl: './my-news-bias.component.html',
  styleUrl: './my-news-bias.component.css'
})
export class MyNewsBiasComponent {
  storyCount = 0;
  articleCount = 0;
  distribution: BiasDistribution = EMPTY;

  constructor(
    private api: StoryApiService,
    private accounts: AccountApiService,
    private history: ReadingHistoryService
  ) {
    effect(() => {
      this.accounts.settled();
      const account = this.accounts.account();
      if (!this.accounts.settled()) {
        return;
      }
      if (!account) {
        this.storyCount = 0;
        this.articleCount = 0;
        this.distribution = EMPTY;
        return;
      }
      this.load();
    });
  }

  get name(): string {
    const email = this.accounts.account()?.email ?? '';
    const local = email.split('@')[0]?.trim();
    return local || email;
  }

  get storyLabel(): string {
    return this.storyCount === 1 ? 'Story' : 'Stories';
  }

  get articleLabel(): string {
    return this.articleCount === 1 ? 'Article' : 'Articles';
  }

  private load(): void {
    const ids = this.history.ids();
    if (ids.length === 0) {
      this.storyCount = 0;
      this.articleCount = 0;
      this.distribution = EMPTY;
      return;
    }
    this.api.list().subscribe({
      next: (stories) => this.apply(ids, stories),
      error: () => {
        this.storyCount = ids.length;
        this.articleCount = 0;
        this.distribution = EMPTY;
      }
    });
  }

  private apply(ids: number[], stories: StorySummary[]): void {
    const byId = new Map(stories.map((story) => [story.id, story]));
    const opened = ids.map((id) => byId.get(id)).filter((story): story is StorySummary => !!story);
    this.storyCount = opened.length;
    this.articleCount = opened.reduce((sum, story) => sum + story.articleCount, 0);
    if (opened.length === 0) {
      this.distribution = EMPTY;
      return;
    }
    this.api.distributionFor(opened.map((story) => story.id)).subscribe({
      next: (distribution) => {
        this.distribution = distribution;
      },
      error: () => {
        this.distribution = EMPTY;
      }
    });
  }
}
