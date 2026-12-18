import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-activity',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="Recent activity" description="See what changed across the website and when it happened." />
      <router-outlet />
    </div>
  `,
})
export class ActivityComponent {}
