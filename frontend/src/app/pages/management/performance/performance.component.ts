import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-performance',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="Algorithm performance" description="See how well articles are being grouped and whether performance is changing over time." />
      <router-outlet />
    </div>
  `,
})
export class PerformanceComponent {}
