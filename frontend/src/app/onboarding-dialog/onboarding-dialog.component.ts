import {
  AfterViewInit,
  Component,
  ElementRef,
  Input,
  OnChanges,
  OnDestroy,
  OnInit,
  SimpleChanges,
  ViewChild
} from '@angular/core';
import { Router } from '@angular/router';
import { AccountApiService } from '../account-api.service';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { TopicMarkComponent } from '../topic-mark/topic-mark.component';
import { FOR_YOU_TOPIC_ID, onboardingDesks, POPULAR_DESK_IDS, TOPICS, Topic } from '../topics';

@Component({
  selector: 'app-onboarding-dialog',
  imports: [BrandMarkComponent, TopicMarkComponent],
  templateUrl: './onboarding-dialog.component.html',
  styleUrl: './onboarding-dialog.component.css'
})
export class OnboardingDialogComponent implements OnInit, AfterViewInit, OnChanges, OnDestroy {
  @Input({ required: true }) step: 'choose' | 'ready' = 'choose';
  @Input() topicIds: string[] = [];
  @ViewChild('dialog') dialog?: ElementRef<HTMLElement>;
  @ViewChild('heading') heading?: ElementRef<HTMLElement>;

  busy = false;
  error = '';
  private readonly selected = new Set<string>();
  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (event.key !== 'Tab') {
      return;
    }
    const controls = this.focusable();
    const active = document.activeElement;
    const inside = !!this.dialog?.nativeElement.contains(active);
    if (controls.length === 0) {
      event.preventDefault();
      this.heading?.nativeElement.focus();
      return;
    }
    const first = controls[0];
    const last = controls[controls.length - 1];
    const current = active instanceof HTMLElement ? active : null;
    if (event.shiftKey) {
      if (!inside || current === first || !current || !controls.includes(current)) {
        event.preventDefault();
        last.focus();
      }
      return;
    }
    if (!inside || current === last) {
      event.preventDefault();
      first.focus();
    }
  };

  constructor(
    private accounts: AccountApiService,
    private router: Router
  ) {}

  ngOnInit(): void {
    document.body.style.overflow = 'hidden';
    document.addEventListener('keydown', this.onKeydown, true);
  }

  ngAfterViewInit(): void {
    this.heading?.nativeElement.focus();
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (!changes['step'] || changes['step'].firstChange) {
      return;
    }
    this.error = '';
    queueMicrotask(() => this.heading?.nativeElement.focus());
  }

  ngOnDestroy(): void {
    document.removeEventListener('keydown', this.onKeydown, true);
    document.body.style.overflow = '';
    const main = document.querySelector('main.container');
    if (main instanceof HTMLElement) {
      main.focus({ preventScroll: true });
    }
  }

  get headingText(): string {
    return this.step === 'choose' ? 'Choose at least 3 desks' : 'Your front page is ready';
  }

  get bodyText(): string {
    if (this.step === 'choose') {
      return 'Stories from these desks will lead For you. The rest of the news stays on the page.';
    }
    return this.topicIds.length > 0
      ? 'Stories from your desks will lead For you. Everything else still follows.'
      : 'For you will keep the standard story order.';
  }

  get popularDesks(): Topic[] {
    const popular = new Set<string>(POPULAR_DESK_IDS);
    return onboardingDesks().filter((topic) => popular.has(topic.id));
  }

  get moreDesks(): Topic[] {
    const popular = new Set<string>(POPULAR_DESK_IDS);
    return onboardingDesks().filter((topic) => !popular.has(topic.id));
  }

  get countLabel(): string {
    const count = this.selected.size;
    const noun = count === 1 ? 'desk' : 'desks';
    return `${count} ${noun} chosen`;
  }

  get chosenCount(): number {
    return this.selected.size;
  }

  isChosen(id: string): boolean {
    return this.selected.has(id);
  }

  chooseName(label: string): string {
    return `Choose ${label}`;
  }

  toggle(id: string): void {
    if (this.busy) {
      return;
    }
    if (this.selected.has(id)) {
      this.selected.delete(id);
      return;
    }
    this.selected.add(id);
  }

  continue(): void {
    if (this.busy || this.selected.size < 3) {
      return;
    }
    const topicIds = TOPICS
      .filter((topic) => topic.id !== FOR_YOU_TOPIC_ID && this.selected.has(topic.id))
      .map((topic) => topic.id);
    this.save(topicIds);
  }

  skip(): void {
    if (this.busy) {
      return;
    }
    this.save([]);
  }

  start(): void {
    if (this.busy) {
      return;
    }
    this.busy = true;
    this.error = '';
    this.accounts.finish().subscribe({
      next: () => {
        this.busy = false;
        void this.router.navigate(['/']);
      },
      error: (error: unknown) => {
        this.busy = false;
        this.error = messageFrom(error);
      }
    });
  }

  private save(topicIds: string[]): void {
    this.busy = true;
    this.error = '';
    this.accounts.onboarding(topicIds).subscribe({
      next: () => {
        this.busy = false;
      },
      error: (error: unknown) => {
        this.busy = false;
        this.error = messageFrom(error);
      }
    });
  }

  private focusable(): HTMLElement[] {
    const root = this.dialog?.nativeElement;
    if (!root) {
      return [];
    }
    return Array.from(
      root.querySelectorAll<HTMLElement>(
        'a[href], button:not([disabled]), input:not([disabled]), textarea:not([disabled]), select:not([disabled])'
      )
    ).filter((el) => el.tabIndex >= 0);
  }
}

function messageFrom(error: unknown): string {
  if (typeof error === 'object' && error !== null && 'error' in error) {
    const body = (error as { error?: unknown }).error;
    if (typeof body === 'object' && body !== null && 'message' in body) {
      const message = (body as { message?: unknown }).message;
      if (typeof message === 'string' && message.trim()) {
        return message;
      }
    }
  }
  return 'Something went wrong. Try again.';
}
