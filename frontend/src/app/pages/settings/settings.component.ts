import { Component, OnDestroy, OnInit, effect } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { ThemePreference, ThemeService } from '../../theme.service';

type SettingsSection = 'account' | 'subscription' | 'preferences';

@Component({
  selector: 'app-settings',
  imports: [RouterLink],
  templateUrl: './settings.component.html',
  styleUrl: './settings.component.css'
})
export class SettingsComponent implements OnInit, OnDestroy {
  section: SettingsSection = 'account';
  private loggingOut = false;
  private querySub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private accounts: AccountApiService,
    private theme: ThemeService
  ) {
    effect(() => {
      if (!this.accounts.settled() || this.loggingOut) {
        return;
      }
      if (!this.accounts.account()) {
        void this.router.navigate(['/login'], { replaceUrl: true });
      }
    });
  }

  ngOnInit(): void {
    this.querySub = this.route.queryParamMap.subscribe((params) => {
      this.section = sectionFrom(params.get('section'));
    });
  }

  ngOnDestroy(): void {
    this.querySub?.unsubscribe();
  }

  get ready(): boolean {
    return this.accounts.settled() && !!this.accounts.account();
  }

  get email(): string {
    return this.accounts.account()?.email ?? '';
  }

  get appearance(): ThemePreference {
    return this.theme.preference();
  }

  chooseAppearance(preference: ThemePreference): void {
    this.theme.setPreference(preference);
  }

  logOut(): void {
    if (this.loggingOut) {
      return;
    }
    this.loggingOut = true;
    this.accounts.logout().subscribe({
      next: () => {
        void this.router.navigate(['/']);
      },
      error: () => {
        this.loggingOut = false;
      }
    });
  }
}

function sectionFrom(value: string | null): SettingsSection {
  if (value === 'subscription' || value === 'preferences') {
    return value;
  }
  return 'account';
}
