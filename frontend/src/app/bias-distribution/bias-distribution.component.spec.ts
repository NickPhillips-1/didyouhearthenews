import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Article } from '../models';
import { BiasDistributionComponent } from './bias-distribution.component';

describe('BiasDistributionComponent', () => {
  let fixture: ComponentFixture<BiasDistributionComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BiasDistributionComponent]
    });
    fixture = TestBed.createComponent(BiasDistributionComponent);
  });

  it('shows the Spotlight PA logo instead of generated initials', () => {
    fixture.componentInstance.articles = [article({
      id: 1,
      domain: 'spotlightpa.org',
      outletName: 'Spotlight PA',
      displayBias: 'CENTER'
    })];
    fixture.detectChanges();

    const button = mark('Spotlight PA, Center');
    const img = button.querySelector('img');
    expect(img?.getAttribute('src')).toBe('logos/spotlightpa.org.png');
    expect(button.textContent?.trim()).toBe('');
    expect(fixture.nativeElement.textContent).not.toContain('SPO');
  });

  it('leaves a circle empty when the domain has no logo file', () => {
    fixture.componentInstance.articles = [article({
      id: 2,
      domain: 'not-a-catalog.example',
      outletName: 'Spotlight PA',
      displayBias: 'CENTER'
    })];
    fixture.detectChanges();

    const button = mark('Spotlight PA, Center');
    expect(button.querySelector('img')).toBeNull();
    expect(button.textContent?.trim()).toBe('');
    expect(fixture.nativeElement.textContent).not.toContain('SPO');
  });

  function mark(label: string): HTMLButtonElement {
    const button = (fixture.nativeElement as HTMLElement).querySelector(
      `button[aria-label="${label}"]`
    );
    expect(button).not.toBeNull();
    return button as HTMLButtonElement;
  }
});

function article(partial: Pick<Article, 'id' | 'domain' | 'outletName' | 'displayBias'>): Article {
  return {
    url: `https://${partial.domain}/story`,
    title: partial.outletName,
    excerpt: null,
    imageUrl: null,
    publishedAt: null,
    bias: 'UNTRACKED',
    biasLabel: 'Untracked',
    fetchStatus: 'OK',
    fetchError: null,
    ...partial
  };
}
