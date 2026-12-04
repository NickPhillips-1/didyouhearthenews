import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../story-api.service';
import { ReviewComponent } from './review.component';

describe('ReviewComponent', () => {
  let fixture: ComponentFixture<ReviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ReviewComponent],
      providers: [
        {
          provide: StoryApiService,
          useValue: { reviewQueue: () => of([]) },
        },
      ],
    });
    fixture = TestBed.createComponent(ReviewComponent);
    fixture.detectChanges();
  });

  it('says when nothing is waiting', () => {
    const status = (fixture.nativeElement as HTMLElement).querySelector('[role="status"]');
    expect(status?.textContent?.trim()).toBe('No articles are waiting for review.');
  });
});
