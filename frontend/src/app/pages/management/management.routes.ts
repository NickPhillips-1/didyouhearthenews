import { inject } from '@angular/core';
import { Router, Routes, UrlTree } from '@angular/router';
import { ManagementShellComponent } from './shell/management-shell.component';

/** Where the old one-page tabs (/management?tab=…) live now. */
export const LEGACY_TABS: Record<string, string> = {
  overview: 'overview',
  clustering: 'stories',
  bias: 'political-coverage',
  sources: 'news-sources',
  review: 'needs-review',
  logs: 'recent-activity',
};

export function legacyManagementUrl(router: Router, tab: unknown): UrlTree {
  const page = (typeof tab === 'string' && LEGACY_TABS[tab]) || 'overview';
  return router.createUrlTree(['/management', page]);
}

function pageTitle(name: string): string {
  return `${name} · Did you hear the news`;
}

/** Lazy Management routes. The administrator guard sits on the parent path in app.routes.ts. */
export const MANAGEMENT_ROUTES: Routes = [
  {
    path: '',
    component: ManagementShellComponent,
    children: [
      {
        path: '',
        pathMatch: 'full',
        redirectTo: ({ queryParams }) => legacyManagementUrl(inject(Router), queryParams['tab']),
      },
      {
        path: 'overview',
        title: pageTitle('Overview'),
        loadComponent: () => import('./overview/overview.component').then((m) => m.OverviewComponent),
      },
      {
        path: 'stories',
        title: pageTitle('Stories'),
        loadComponent: () => import('./stories/stories.component').then((m) => m.StoriesComponent),
        children: [
          { path: '', children: [] },
          {
            path: ':ref',
            loadComponent: () => import('./stories/story-detail.component').then((m) => m.StoryDetailComponent),
          },
        ],
      },
      {
        path: 'needs-review',
        title: pageTitle('Needs review'),
        loadComponent: () => import('./needs-review/needs-review.component').then((m) => m.NeedsReviewComponent),
      },
      {
        path: 'political-coverage',
        title: pageTitle('Political coverage'),
        loadComponent: () => import('./coverage/coverage.component').then((m) => m.CoverageComponent),
      },
      {
        path: 'news-sources',
        title: pageTitle('News sources'),
        loadComponent: () => import('./news-sources/news-sources.component').then((m) => m.NewsSourcesComponent),
        children: [
          { path: '', children: [] },
          {
            path: ':code',
            loadComponent: () => import('./news-sources/news-source-detail.component').then((m) => m.NewsSourceDetailComponent),
          },
        ],
      },
      {
        path: 'algorithm-performance',
        title: pageTitle('Algorithm performance'),
        loadComponent: () => import('./performance/performance.component').then((m) => m.PerformanceComponent),
      },
      {
        path: 'system-health',
        title: pageTitle('System health'),
        loadComponent: () => import('./health/health.component').then((m) => m.HealthComponent),
      },
      {
        path: 'recent-activity',
        title: pageTitle('Recent activity'),
        loadComponent: () => import('./activity/activity.component').then((m) => m.ActivityComponent),
      },
      { path: '**', redirectTo: 'overview' },
    ],
  },
];
