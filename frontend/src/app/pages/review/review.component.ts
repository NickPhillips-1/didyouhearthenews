import { Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ClusterReview } from '../../models';
import { StoryApiService } from '../../story-api.service';

@Component({
  selector: 'app-review',
  imports: [FormsModule, RouterLink],
  templateUrl: './review.component.html',
  styleUrl: './review.component.css',
})
export class ReviewComponent implements OnInit {
  items: ClusterReview[] = [];
  loading = true;
  error: string | null = null;
  survivorEventId: number | null = null;
  absorbedEventId: number | null = null;
  splitEventId: number | null = null;
  splitArticleKeys = '';
  reviewing = false;
  writesEnabled = false;

  constructor(private api: StoryApiService) {}

  ngOnInit(): void {
    this.api.managementAccess().subscribe((access) => {
      this.writesEnabled = access.admin && access.writesEnabled;
    });
    this.reload();
  }

  reviewAll(): void {
    if (this.reviewing || this.items.length === 0 || !this.writesEnabled) {
      return;
    }
    const confirmed = confirm('Reject every article waiting for review? They stay off those stories.');
    if (!confirmed) {
      return;
    }
    this.reviewing = true;
    this.error = null;
    this.api.reviewAll().subscribe({
      next: () => {
        this.reviewing = false;
        this.reload();
      },
      error: () => {
        this.reviewing = false;
        this.error = 'Could not review every article.';
      },
    });
  }

  approve(item: ClusterReview): void {
    this.api.approveReview(item.membershipId).subscribe({
      next: () => this.reload(),
      error: () => (this.error = 'Could not approve that article.'),
    });
  }

  reject(item: ClusterReview): void {
    this.api.rejectReview(item.membershipId).subscribe({
      next: () => this.reload(),
      error: () => (this.error = 'Could not reject that article.'),
    });
  }

  reassign(item: ClusterReview, destination: string): void {
    const destinationEventId = Number(destination);
    if (!Number.isFinite(destinationEventId) || destinationEventId <= 0) {
      return;
    }
    this.api.reassignReview(item.membershipId, destinationEventId).subscribe({
      next: () => this.reload(),
      error: () => (this.error = 'Could not reassign that article.'),
    });
  }

  merge(): void {
    if (this.survivorEventId == null || this.absorbedEventId == null) {
      return;
    }
    this.api.mergeReview(this.survivorEventId, this.absorbedEventId).subscribe({
      next: () => this.reload(),
      error: () => (this.error = 'Could not merge those events.'),
    });
  }

  split(): void {
    if (this.splitEventId == null) {
      return;
    }
    const articleKeys = this.splitArticleKeys
      .split(/[,\s]+/)
      .map((value) => Number(value))
      .filter((value) => Number.isFinite(value) && value > 0);
    if (articleKeys.length === 0) {
      return;
    }
    this.api.splitReview(this.splitEventId, articleKeys).subscribe({
      next: () => this.reload(),
      error: () => (this.error = 'Could not split that event.'),
    });
  }

  score(item: ClusterReview): string {
    return [
      `Object ${this.num(item.objectScore)}`,
      `Cosine ${this.num(item.cosine)}`,
      `Entities ${this.num(item.entityScore)}`,
      `Time ${this.num(item.timeScore)}`,
      `Action ${this.num(item.lemmaScore)}`,
      `Place ${this.num(item.placeScore)}`,
    ].join(' · ');
  }

  private reload(): void {
    this.loading = true;
    this.error = null;
    this.api.reviewQueue().subscribe({
      next: (items) => {
        this.items = items;
        this.loading = false;
      },
      error: () => {
        this.items = [];
        this.loading = false;
        this.error = 'Could not load the review queue.';
      },
    });
  }

  private num(value: number): string {
    return Number.isFinite(value) ? value.toFixed(2) : '0.00';
  }
}
