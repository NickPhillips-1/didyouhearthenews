import { Routes } from '@angular/router';
import { AccountComponent } from './pages/account/account.component';
import { HomeComponent } from './pages/home/home.component';
import { OfficeComponent } from './pages/office/office.component';
import { RatingSystemComponent } from './pages/rating-system/rating-system.component';
import { ReviewComponent } from './pages/review/review.component';
import { SettingsComponent } from './pages/settings/settings.component';
import { StoryComponent } from './pages/story/story.component';
import { ShellComponent } from './shell/shell.component';

export const routes: Routes = [
  { path: 'login', component: AccountComponent, data: { mode: 'login' } },
  { path: 'signup', component: AccountComponent, data: { mode: 'signup' } },
  {
    path: '',
    component: ShellComponent,
    children: [
      { path: '', component: HomeComponent },
      { path: 'stories/:id', component: StoryComponent },
      { path: 'review', component: ReviewComponent },
      { path: 'rating-system', component: RatingSystemComponent },
      { path: 'office', component: OfficeComponent },
      { path: 'office/:branch', component: OfficeComponent },
      { path: 'account', component: SettingsComponent },
      { path: '**', redirectTo: '/' }
    ]
  }
];
