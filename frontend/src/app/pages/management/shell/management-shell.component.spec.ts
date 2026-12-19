import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { LIVE_STATE_LABELS } from '../shared/copy';
import { textOf } from '../testing/dom-checks';
import { FakeEventSource, fakeApi, liveCounts } from '../testing/management-fixtures';
import { ManagementLiveService } from './management-live.service';
import { ManagementShellComponent } from './management-shell.component';

@Component({ template: '<h1>Page</h1>' })
class PageStubComponent {}

const PAGES: [string, string][] = [
  ['overview', 'Overview'],
  ['stories', 'Stories'],
  ['stories/s12', 'Stories'],
  ['needs-review', 'Needs review'],
  ['political-coverage', 'Political coverage'],
  ['news-sources', 'News sources'],
  ['news-sources/axios', 'News sources'],
  ['algorithm-performance', 'Algorithm performance'],
  ['system-health', 'System health'],
  ['recent-activity', 'Recent activity'],
];

describe('ManagementShellComponent', () => {
  let harness: RouterTestingHarness;
  let waiting: number;

  beforeEach(async () => {
    FakeEventSource.created = [];
    waiting = 0;
    localStorage.removeItem('news-rater.management.rail');
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'management',
            component: ManagementShellComponent,
            children: [
              { path: 'stories/:ref', component: PageStubComponent },
              { path: 'news-sources/:code', component: PageStubComponent },
              { path: ':page', component: PageStubComponent },
            ],
          },
        ]),
        {
          provide: StoryApiService,
          useValue: fakeApi({ managementCounts: () => of(liveCounts({ waitingForReview: waiting })) }),
        },
      ],
    });
    harness = await RouterTestingHarness.create();
  });

  function root(): HTMLElement {
    return harness.fixture.nativeElement as HTMLElement;
  }

  function live(): ManagementLiveService {
    return harness.fixture.debugElement.query(By.directive(ManagementShellComponent)).injector.get(ManagementLiveService);
  }

  function current(): string[] {
    return Array.from(root().querySelectorAll('nav a[aria-current="page"]')).map((link) => textOf(link.querySelector('.mgmt-nav-label')));
  }

  it('marks exactly one item as the current page on every page', async () => {
    for (const [path, label] of PAGES) {
      await harness.navigateByUrl(`/management/${path}?filter=hidden&tab=reviews`);
      expect(current()).withContext(path).toEqual([label]);
      expect(root().querySelectorAll('nav a.is-active').length).withContext(path).toBe(1);
    }
  });

  it('lists the two sections in order', async () => {
    await harness.navigateByUrl('/management/overview');
    const sections = Array.from(root().querySelectorAll('.mgmt-nav-section')).map((section) => textOf(section));
    expect(sections).toEqual(['Management', 'Monitoring']);
    const toggles = Array.from(root().querySelectorAll('button.mgmt-nav-section')) as HTMLButtonElement[];
    expect(toggles.map((toggle) => toggle.getAttribute('aria-expanded'))).toEqual(['true', 'true']);
    const labels = Array.from(root().querySelectorAll('.mgmt-nav-label')).map((label) => textOf(label));
    expect(labels).toEqual([
      'Overview',
      'Stories',
      'Needs review',
      'Political coverage',
      'News sources',
      'Algorithm performance',
      'System health',
      'Recent activity',
    ]);
    toggles[1].click();
    harness.detectChanges();
    expect(toggles[1].getAttribute('aria-expanded')).toBe('false');
    expect(root().querySelector('#mgmt-nav-list-monitoring')?.closest('.mgmt-nav-panel')?.classList.contains('open')).toBe(false);
    toggles[1].click();
    harness.detectChanges();
    expect(toggles[1].getAttribute('aria-expanded')).toBe('true');
    expect(root().querySelector('#mgmt-nav-list-monitoring')?.closest('.mgmt-nav-panel')?.classList.contains('open')).toBe(true);
  });

  it('styles hover differently from the selected item', async () => {
    await harness.navigateByUrl('/management/overview');
    const rules = Array.from(document.styleSheets).flatMap((sheet) => {
      try {
        return Array.from(sheet.cssRules);
      } catch {
        return [];
      }
    }) as CSSStyleRule[];
    const hover = rules.find((rule) => rule.selectorText === '.mgmt-nav a:hover');
    const selected = rules.find((rule) => rule.selectorText === '.mgmt-nav a.is-active');
    const selectedLabel = rules.find((rule) => rule.selectorText === '.mgmt-nav a.is-active .mgmt-nav-label');
    const selectedIcon = rules.find((rule) => rule.selectorText === '.mgmt-nav a.is-active svg');
    expect(hover).toBeDefined();
    expect(selected).toBeDefined();
    expect(selectedLabel).toBeDefined();
    expect(selectedIcon).toBeDefined();
    expect(hover?.style.background).toBe('');
    expect(hover?.style.backgroundColor).toBe('');
    expect(hover?.style.boxShadow).toBe('');
    expect(hover?.style.fontWeight).toBe('');
    expect(selected?.style.background).toBe('');
    expect(selected?.style.backgroundColor).toBe('');
    expect(selected?.style.boxShadow).toBe('');
    expect(selectedLabel?.style.fontWeight).toBe('700');
    expect(selectedIcon?.style.strokeWidth).toBe('2.4');
    const links = Array.from(root().querySelectorAll('nav a'));
    const activeLabel = links[0].querySelector('.mgmt-nav-label') as HTMLElement;
    const otherLabel = links[1].querySelector('.mgmt-nav-label') as HTMLElement;
    expect(Number.parseInt(getComputedStyle(activeLabel).fontWeight, 10)).toBeGreaterThan(
      Number.parseInt(getComputedStyle(otherLabel).fontWeight, 10),
    );
    const activeIcon = links[0].querySelector('svg') as SVGElement;
    const otherIcon = links[1].querySelector('svg') as SVGElement;
    expect(Number.parseFloat(getComputedStyle(activeIcon).strokeWidth)).toBeGreaterThan(
      Number.parseFloat(getComputedStyle(otherIcon).strokeWidth),
    );
  });

  it('shows the Needs review count only when items are waiting', async () => {
    await harness.navigateByUrl('/management/overview');
    expect(root().querySelector('.mgmt-badge')).toBeNull();
    waiting = 122;
    live().refresh();
    harness.detectChanges();
    const badge = root().querySelector('.mgmt-badge');
    expect(textOf(badge)).toBe('122');
    expect(badge?.getAttribute('aria-hidden')).toBe('true');
    expect(textOf(badge?.parentElement?.querySelector('.sr-only'))).toBe(', 122 items waiting');
    expect(textOf(badge?.parentElement?.querySelector('.mgmt-nav-label'))).toBe('Needs review');
  });

  it('shows one connection state at a time and explains pausing', async () => {
    await harness.navigateByUrl('/management/overview');
    const shown = (): string[] =>
      Object.values(LIVE_STATE_LABELS).filter((label) => textOf(root().querySelector('.mgmt-rail-foot')).includes(label));
    expect(shown()).toEqual(['Connecting']);
    FakeEventSource.latest().emit('ready');
    harness.detectChanges();
    expect(shown()).toEqual(['Live']);
    expect(root().querySelector('#mgmt-pause-note')?.textContent).toContain('Article collection and publishing keep running');
    (Array.from(root().querySelectorAll('button')).find((button) => textOf(button) === 'Pause updates') as HTMLButtonElement).click();
    harness.detectChanges();
    expect(shown()).toEqual(['Paused']);
    expect(textOf(root().querySelector('.mgmt-live-note'))).toBe(
      'Updates are paused on this page. Article collection and publishing keep running.',
    );
    expect(textOf(root())).not.toContain('Updates stay live');
  });

  function screenWidth(narrow: boolean): void {
    spyOn(window, 'matchMedia').and.returnValue({
      matches: narrow,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    } as unknown as MediaQueryList);
  }

  it('opens the page list from a menu button on a narrow screen', async () => {
    screenWidth(true);
    await harness.navigateByUrl('/management/stories');
    const menu = Array.from(root().querySelectorAll('button')).find((button) => textOf(button) === 'Menu') as HTMLButtonElement;
    expect(menu.getAttribute('aria-expanded')).toBe('false');
    expect(root().querySelector('.mgmt-collapse')).toBeNull();
    menu.click();
    harness.detectChanges();
    expect(menu.getAttribute('aria-expanded')).toBe('true');
    expect(root().querySelector('.mgmt')?.classList).toContain('mgmt--menu-open');
  });

  it('collapses to icons and keeps every label for screen readers', async () => {
    screenWidth(false);
    await harness.navigateByUrl('/management/stories');
    const toggle = root().querySelector('.mgmt-collapse') as HTMLButtonElement;
    expect(toggle.getAttribute('aria-label')).toBe('Collapse sidebar');
    toggle.click();
    harness.detectChanges();
    expect(root().querySelector('.mgmt')?.classList).toContain('mgmt--collapsed');
    expect(toggle.getAttribute('aria-label')).toBe('Expand sidebar');
    expect(localStorage.getItem('news-rater.management.rail')).toBe('collapsed');
    expect(current()).toEqual(['Stories']);
    localStorage.removeItem('news-rater.management.rail');
  });

  it('never uses Management as a page heading', async () => {
    await harness.navigateByUrl('/management/overview');
    const shellHeadings = Array.from(root().querySelectorAll('h1')).map((heading) => textOf(heading));
    expect(shellHeadings).toEqual(['Page']);
    expect(textOf(root().querySelector('.mgmt-brand'))).toBe('Did you hear the news');
  });
});
