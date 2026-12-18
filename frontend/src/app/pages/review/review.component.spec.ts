import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { StoryApiService } from '../../story-api.service';
import { ReviewComponent } from './review.component';

describe('ReviewComponent', () => {
  let fixture: ComponentFixture<ReviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ReviewComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: {
            reviewQueue: () => of([]),
            managementAccess: () => of({ signedIn: true, admin: true, writesEnabled: true }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(ReviewComponent);
    fixture.detectChanges();
  });

  it('says when nothing is waiting', () => {
    const status = (fixture.nativeElement as HTMLElement).querySelector('[role="status"]');
    expect(status?.textContent?.trim()).toBe('No articles are waiting for review.');
    expect(buttonNamed(fixture, 'Review all')?.disabled).toBeTrue();
  });
});

describe('ReviewComponent with a waiting article', () => {
  let fixture: ComponentFixture<ReviewComponent>;
  let reviewAll: jasmine.Spy;
  let approveReview: jasmine.Spy;

  beforeEach(() => {
    reviewAll = jasmine.createSpy('reviewAll').and.returnValue(of(undefined));
    approveReview = jasmine.createSpy('approveReview').and.returnValue(of(undefined));
    TestBed.configureTestingModule({
      imports: [ReviewComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: {
            reviewQueue: () =>
              of([
                {
                  membershipId: 7,
                  eventId: 3,
                  storyId: 1,
                  headline: 'Held headline',
                  candidateTitle: 'Candidate',
                  objectTokens: 'tokens',
                  veto: 'DIFFERENT_OBJECT',
                  objectScore: 0,
                  cosine: 0,
                  entityScore: 0,
                  timeScore: 0,
                  lemmaScore: 0,
                  placeScore: 0,
                  sharedEntities: [],
                },
              ]),
            reviewAll,
            approveReview,
            managementAccess: () => of({ signedIn: true, admin: true, writesEnabled: true }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(ReviewComponent);
    fixture.detectChanges();
  });

  it('rejects the whole queue from Review all', () => {
    spyOn(window, 'confirm').and.returnValue(true);
    buttonNamed(fixture, 'Review all')?.click();
    expect(reviewAll).toHaveBeenCalled();
    expect(approveReview).not.toHaveBeenCalled();
  });

  it('leaves the queue when the reviewer cancels', () => {
    spyOn(window, 'confirm').and.returnValue(false);
    buttonNamed(fixture, 'Review all')?.click();
    expect(reviewAll).not.toHaveBeenCalled();
  });
});

function buttonNamed(fixture: ComponentFixture<ReviewComponent>, name: string): HTMLButtonElement | undefined {
  const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll('button');
  for (const button of buttons) {
    if (button.textContent?.trim() === name) {
      return button;
    }
  }
  return undefined;
}
