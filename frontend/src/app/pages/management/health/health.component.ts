import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-health',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="System health" description="Check whether article collection, grouping, and publishing are working properly." />
      <router-outlet />
    </div>
  `,
})
export class HealthComponent {}
