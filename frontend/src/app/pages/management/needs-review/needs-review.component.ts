import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-needs-review',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="Needs review" description="Check articles and stories that may need a correction." />
      <router-outlet />
    </div>
  `,
})
export class NeedsReviewComponent {}
