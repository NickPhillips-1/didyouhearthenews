import { Component, effect } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BiasBarComponent } from '../../bias-bar/bias-bar.component';
import { AccountApiService } from '../../account-api.service';
import { StorySummary } from '../../models';
import { ReadingHistoryService } from '../../reading-history.service';
import { StoryApiService } from '../../story-api.service';

@Component({
  selector: 'app-reading',
  imports: [RouterLink, BiasBarComponent],
  templateUrl: './reading.component.html',
  styleUrl: './reading.component.css'
})
export class ReadingComponent {
  stories: StorySummary[] = [];
  loading = true;
  error: string | null = null;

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
        this.stories = [];
        this.loading = false;
        this.error = null;
        return;
      }
      this.load();
    });
  }

  get reader() {
    return this.accounts.account();
  }

  get settled() {
    return this.accounts.settled();
  }

  private load(): void {
    this.loading = true;
    this.error = null;
    const ids = this.history.ids();
    if (ids.length === 0) {
      this.loading = false;
      return;
    }
    this.api.list().subscribe({
      next: (stories) => {
        const byId = new Map(stories.map((story) => [story.id, story]));
        this.stories = ids
          .map((id) => byId.get(id))
          .filter((story): story is StorySummary => !!story);
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.error = 'Could not load the stories you opened.';
      }
    });
  }
}
