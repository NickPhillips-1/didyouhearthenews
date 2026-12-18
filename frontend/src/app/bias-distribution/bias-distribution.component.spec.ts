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

  afterEach(() => {
    fixture.destroy();
  });

  it('shows the PublicSource logo instead of generated initials', () => {
    fixture.componentInstance.articles = [article({
      id: 1,
      domain: 'publicsource.org',
      outletName: 'publicsource.org',
      displayBias: 'LEFT'
    })];
    fixture.detectChanges();
    openDialog();

    const link = circle('publicsource.org, Left');
    const img = link.querySelector('img');
    expect(link.getAttribute('href')).toBe('https://publicsource.org/story');
    expect(img?.getAttribute('src')).toBe('logos/publicsource.org.png');
    expect(link.textContent?.trim()).toBe('');
    expect(link.textContent).not.toContain('PUB');
  });

  it('shows the outlet initial when the domain has no logo file', () => {
    fixture.componentInstance.articles = [article({
      id: 2,
      domain: 'not-a-catalog.example',
      outletName: 'Spotlight',
      displayBias: 'CENTER'
    })];
    fixture.detectChanges();
    openDialog();

    const link = circle('Spotlight, Center');
    expect(link.getAttribute('href')).toBe('https://not-a-catalog.example/story');
    expect(link.querySelector('img')).toBeNull();
    expect(link.querySelector('.initial')?.textContent).toBe('S');
    expect(link.textContent).not.toContain('SPO');
  });

  function openDialog(): void {
    const launcher = (fixture.nativeElement as HTMLElement).querySelector(
      'button[aria-label="Open bias distribution"]'
    );
    expect(launcher).not.toBeNull();
    (launcher as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(document.body.querySelector('.layer')).not.toBeNull();
  }

  function circle(label: string): HTMLAnchorElement {
    const link = document.body.querySelector(`a[aria-label="${label}"]`);
    expect(link).not.toBeNull();
    return link as HTMLAnchorElement;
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
