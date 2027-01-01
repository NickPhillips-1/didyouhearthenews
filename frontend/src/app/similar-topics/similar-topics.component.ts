import { Component, Input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AccountApiService } from '../account-api.service';
import { TopicMarkComponent } from '../topic-mark/topic-mark.component';
import { toggleFollowedTopicIds, TOPICS, Topic } from '../topics';

const SIMILAR_TOPIC_IDS = ['business', 'technology', 'economy', 'politics', 'media'];

@Component({
  selector: 'app-similar-topics',
  imports: [RouterLink, TopicMarkComponent],
  templateUrl: './similar-topics.component.html',
  styleUrl: './similar-topics.component.css'
})
export class SimilarTopicsComponent {
  followingId: string | null = null;
  private readonly hiddenImages = new Set<string>();

  @Input() images: Record<string, string> = {};
  /** Desk ids to list. Home omits this and keeps the five landing desks. */
  @Input() topicIds: string[] | null = null;
  /** Story rail under Coverage breakdown. Home keeps the larger landing list. */
  @Input() compact = false;

  get topics(): Topic[] {
    const ids = this.topicIds ?? SIMILAR_TOPIC_IDS;
    return ids
      .map((id) => TOPICS.find((topic) => topic.id === id))
      .filter((topic): topic is Topic => !!topic);
  }

  constructor(
    private accounts: AccountApiService,
    private router: Router
  ) {}

  followed(topic: Topic): boolean {
    return this.accounts.account()?.topicIds.includes(topic.id) ?? false;
  }

  imageFor(topic: Topic): string | null {
    if (this.hiddenImages.has(topic.id)) {
      return null;
    }
    return this.images[topic.id] ?? null;
  }

  hideImage(topic: Topic): void {
    this.hiddenImages.add(topic.id);
  }

  followLabel(topic: Topic): string {
    return this.followed(topic)
      ? `Unfollow ${topic.label} in Similar News Topics`
      : `Follow ${topic.label} in Similar News Topics`;
  }

  toggle(topic: Topic): void {
    const reader = this.accounts.account();
    if (!reader) {
      void this.router.navigate(['/signup']);
      return;
    }
    if (this.followingId) {
      return;
    }
    this.followingId = topic.id;
    this.accounts.onboarding(toggleFollowedTopicIds(reader.topicIds, topic.id)).subscribe({
      next: () => {
        this.followingId = null;
      },
      error: () => {
        this.followingId = null;
      }
    });
  }
}
