import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { expectCleanText, textOf } from '../testing/dom-checks';
import { fakeApi, health } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { HealthComponent } from './health.component';

describe('HealthComponent', () => {
  function setup(overrides: Record<string, unknown> = {}): { root: HTMLElement; fixture: ComponentFixture<HealthComponent> } {
    TestBed.configureTestingModule({
      imports: [HealthComponent],
      providers: [provideRouter([]), ManagementLiveService, { provide: StoryApiService, useValue: fakeApi(overrides) }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
    });
    const fixture = TestBed.createComponent(HealthComponent);
    fixture.detectChanges();
    return { root: fixture.nativeElement as HTMLElement, fixture };
  }

  it('shows every process waiting for data on a fresh database', () => {
    const { root } = setup();
    expect(textOf(root.querySelector('h1'))).toBe('System health');
    expect(textOf(root)).toContain('All systems operational');
    for (const name of [
      'Article collection',
      'Article processing',
      'Embedding generation',
      'Article grouping',
      'Political coverage calculations',
      'Publishing',
      'Real-time updates',
      'Database connectivity',
    ]) {
      expect(textOf(root)).toContain(name);
    }
    expect(textOf(root)).toContain('Waiting for data');
    expect(textOf(root)).toContain('Healthy services');
    expect(root.querySelectorAll('button.hl-kpi').length).toBe(0);
    expect(root.querySelectorAll('.hl-kpi').length).toBe(4);
    expect(textOf(root)).toContain('News processing pipeline');
    expect(textOf(root)).toContain('Processing time');
    expect(textOf(root)).toContain('Service availability');
    expect(textOf(root)).toContain('Service health');
    expect(textOf(root)).not.toContain('Active incidents');
    expect(textOf(root)).toContain('Not tracked');
    expect(textOf(root)).toContain('Not recorded');
    expect(root.querySelectorAll('h1').length).toBe(1);
    expectCleanText(root, { noPercent: true });
  });

  it('keeps a raw error inside technical details', () => {
    const report = health();
    report.processes[0] = {
      ...report.processes[0],
      status: 'FAILED',
      failed: 2,
      recentErrors: [{ at: '2026-12-17T21:00:00.000Z', subject: 'Washington Post', code: 'TIMEOUT', technical: 'java.lang.IllegalStateException: connection reset' }],
    };
    const { root, fixture } = setup({ managementHealth: () => of(report) });
    const button = Array.from(root.querySelectorAll('button')).find((item) => textOf(item) === 'Article collection');
    button?.click();
    fixture.detectChanges();
    const panel = root.querySelector('.hl-drawer');
    expect(textOf(panel)).toContain('Failed');
    expect(textOf(panel)).toContain('2 failed tasks');
    expect(textOf(panel)).toContain('1 recent error');
    const errors = Array.from(panel?.querySelectorAll('button') ?? []).find((item) => textOf(item) === 'Errors');
    errors?.click();
    fixture.detectChanges();
    expect(textOf(root.querySelector('.hl-drawer'))).toContain('A problem was reported for Washington Post.');
    expect(root.querySelector('.hl-drawer pre')?.textContent).toContain('connection reset');
  });

  it('marks a delayed service with the info tone', () => {
    const report = health();
    report.processes[0] = { ...report.processes[0], status: 'DELAYED', lastSuccessAt: '2026-12-18T22:00:00.000Z' };
    report.summary = { ...report.summary, status: 'DEGRADED', degraded: 1, healthy: 7, reason: 'Article collection is reporting a delay.' };
    const { root } = setup({ managementHealth: () => of(report) });
    const chip = Array.from(root.querySelectorAll('.m-pill')).find((item) => textOf(item) === 'Delayed');
    expect(chip?.getAttribute('data-tone')).toBe('info');
    expect(chip?.getAttribute('data-tone')).not.toBe('warn');
    expect(root.querySelector('.hl-kpi[data-tone="info"]')).not.toBeNull();
    expect(root.querySelector('.hl-kpi[data-tone="warn"]')).toBeNull();
    expectCleanText(root, { noPercent: true });
  });

  it('does not call the system operational when the check is stale', () => {
    const report = health({
      summary: {
        ...health().summary,
        status: 'UNKNOWN',
        reason: 'A required health check did not complete.',
        checksFresh: false,
        lastCheckAt: null,
        healthy: 0,
        unknown: 8,
      },
    });
    const { root } = setup({ managementHealth: () => of(report) });
    expect(textOf(root)).toContain('Status unknown');
    expect(textOf(root)).not.toContain('All systems operational');
    expectCleanText(root, { noPercent: true });
  });
});
