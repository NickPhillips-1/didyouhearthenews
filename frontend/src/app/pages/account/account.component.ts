import { Component, OnDestroy, OnInit } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

@Component({
  selector: 'app-account',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './account.component.html',
  styleUrl: './account.component.css'
})
export class AccountComponent implements OnInit, OnDestroy {
  mode: 'login' | 'signup' = 'login';
  notice = '';
  private dataSub?: Subscription;

  constructor(private route: ActivatedRoute) {}

  ngOnInit(): void {
    this.dataSub = this.route.data.subscribe((data) => {
      this.mode = data['mode'] === 'signup' ? 'signup' : 'login';
      this.notice = '';
    });
  }

  ngOnDestroy(): void {
    this.dataSub?.unsubscribe();
  }

  get heading(): string {
    return this.mode === 'signup' ? 'Sign up' : 'Log in';
  }

  get lede(): string {
    return this.mode === 'signup'
      ? 'Create an account and keep reading where you left off.'
      : 'Log in and keep reading where you left off.';
  }

  get passwordAutocomplete(): string {
    return this.mode === 'signup' ? 'new-password' : 'current-password';
  }

  submit(event: Event): void {
    event.preventDefault();
    const form = event.target as HTMLFormElement;
    if (!form.reportValidity()) {
      return;
    }
    this.notice = 'This edition does not keep accounts yet.';
  }
}
