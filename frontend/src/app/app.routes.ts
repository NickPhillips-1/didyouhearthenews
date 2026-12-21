import { Routes } from '@angular/router';
import { adminGuard } from './admin.guard';
import { AccountComponent } from './pages/account/account.component';
import { AdministratorsComponent } from './pages/administrators/administrators.component';
import { HomeComponent } from './pages/home/home.component';
import { OfficeComponent } from './pages/office/office.component';
import { RatingSystemComponent } from './pages/rating-system/rating-system.component';
import { ReadingComponent } from './pages/reading/reading.component';
import { SettingsComponent } from './pages/settings/settings.component';
import { StoryComponent } from './pages/story/story.component';
import { ShellComponent } from './shell/shell.component';

export const routes: Routes = [
  { path: 'login', component: AccountComponent, data: { mode: 'login' } },
  { path: 'signup', component: AccountComponent, data: { mode: 'signup' } },
  { path: 'administrators', component: AdministratorsComponent },
  {
    path: 'management',
    canActivate: [adminGuard],
    loadChildren: () => import('./pages/management/management.routes').then((m) => m.MANAGEMENT_ROUTES),
  },
  { path: 'review', pathMatch: 'full', redirectTo: '/management/needs-review' },
  {
    path: '',
    component: ShellComponent,
    children: [
      { path: '', component: HomeComponent },
      { path: 'reading', component: ReadingComponent },
      { path: 'stories/:id', component: StoryComponent },
      { path: 'rating-system', component: RatingSystemComponent },
      { path: 'office', component: OfficeComponent },
      { path: 'office/:branch', component: OfficeComponent },
      { path: 'account', component: SettingsComponent },
      { path: '**', redirectTo: '/' }
    ]
  }
];
