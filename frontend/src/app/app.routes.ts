import { Routes } from '@angular/router';
import { HomeComponent } from './pages/home/home.component';
import { StoryComponent } from './pages/story/story.component';
import { AccountComponent } from './pages/account/account.component';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  { path: 'stories/:id', component: StoryComponent },
  { path: 'login', component: AccountComponent, data: { mode: 'login' } },
  { path: 'signup', component: AccountComponent, data: { mode: 'signup' } },
  { path: '**', redirectTo: '' }
];
