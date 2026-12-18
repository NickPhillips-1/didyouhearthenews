import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-stories',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="Stories" description="See which articles have been grouped together and what readers can see." />
      <router-outlet />
    </div>
  `,
})
export class StoriesComponent {}
