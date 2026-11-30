import { Routes } from '@angular/router';
import { AccountComponent } from './pages/account/account.component';
import { HomeComponent } from './pages/home/home.component';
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
      { path: '**', redirectTo: '/' }
    ]
  }
];
