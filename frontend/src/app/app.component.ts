import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { AccountApiService } from './account-api.service';
import { ThemeService } from './theme.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css',
})
export class AppComponent {
  constructor(theme: ThemeService, accounts: AccountApiService) {
    // Login and signup render outside the shell, so the root is what
    // starts appearance tracking for every route.
    theme.preference();
    accounts.me().subscribe({
      error: () => undefined
    });
  }
}
