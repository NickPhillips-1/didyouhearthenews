import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { expectCleanText, textOf } from '../testing/dom-checks';
import { fakeApi, health } from '../testing/management-fixtures';
import { HealthComponent } from './health.component';

describe('HealthComponent', () => {
  function setup(overrides: Record<string, unknown> = {}): HTMLElement {
    TestBed.configureTestingModule({
      imports: [HealthComponent],
      providers: [provideRouter([]), ManagementLiveService, { provide: StoryApiService, useValue: fakeApi(overrides) }],
    });
    const fixture: ComponentFixture<HealthComponent> = TestBed.createComponent(HealthComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows every process waiting for data on a fresh database', () => {
    const root = setup();
    expect(textOf(root.querySelector('h1'))).toBe('System health');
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
    expect(textOf(root)).toContain('Not tracked');
    expect(textOf(root)).toContain('Not recorded');
    expect(textOf(root)).toContain('No recent errors');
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
    const root = setup({ managementHealth: () => of(report) });
    const row = root.querySelector('li');
    expect(textOf(row)).toContain('Failed');
    expect(textOf(row)).toContain('2 failed tasks');
    expect(textOf(row)).toContain('1 recent error');
    expect(textOf(row)).toContain('A problem was reported for Washington Post.');
    expect(row?.querySelector('pre')?.textContent).toContain('connection reset');
  });
});
