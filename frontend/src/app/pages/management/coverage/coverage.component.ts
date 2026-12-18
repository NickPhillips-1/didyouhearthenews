import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-coverage',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="Political coverage" description="See which political perspectives are represented across the news sources covering each story." />
      <router-outlet />
    </div>
  `,
})
export class CoverageComponent {}
