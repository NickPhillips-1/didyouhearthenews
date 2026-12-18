import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { PageHeaderComponent } from '../shared/ui';

@Component({
  selector: 'app-mgmt-news-sources',
  imports: [PageHeaderComponent, RouterOutlet],
  template: `
    <div class="mgmt-page">
      <app-mgmt-page-header title="News sources" description="Manage the publications that provide articles to the website." />
      <router-outlet />
    </div>
  `,
})
export class NewsSourcesComponent {}
