import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { ThemeService } from './theme.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css',
})
export class AppComponent {
  constructor(theme: ThemeService) {
    // Login and signup render outside the shell, so the root is what
    // starts appearance tracking for every route.
    theme.preference();
  }
}
