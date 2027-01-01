import { AfterViewInit, Component, ElementRef, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { BrandMarkComponent } from '../../brand-mark/brand-mark.component';

@Component({
    selector: 'app-account',
    imports: [RouterLink, BrandMarkComponent],
    templateUrl: './account.component.html',
    styleUrl: './account.component.css'
})
export class AccountComponent implements OnInit, AfterViewInit, OnDestroy {
  mode: 'login' | 'signup' = 'login';
  error = '';
  pending = false;
  localAdminLogin = false;
  @ViewChild('email') emailInput?: ElementRef<HTMLInputElement>;
  private dataSub?: Subscription;
  private inflight?: Subscription;
  private localAdminSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private accounts: AccountApiService
  ) {}

  ngOnInit(): void {
    this.dataSub = this.route.data.subscribe((data) => {
      this.mode = data['mode'] === 'signup' ? 'signup' : 'login';
      this.error = '';
      this.pending = false;
      this.inflight?.unsubscribe();
      this.localAdminLogin = false;
      this.localAdminSub?.unsubscribe();
      if (this.mode === 'login') {
        this.localAdminSub = this.accounts.localAdminLoginAvailable().subscribe((available) => {
          this.localAdminLogin = available;
        });
      }
    });
  }

  ngAfterViewInit(): void {
    this.emailInput?.nativeElement.focus();
  }

  ngOnDestroy(): void {
    this.dataSub?.unsubscribe();
    this.inflight?.unsubscribe();
    this.localAdminSub?.unsubscribe();
  }

  get heading(): string {
    return this.mode === 'signup' ? 'Sign up' : 'Log in';
  }

  get passwordAutocomplete(): string {
    return this.mode === 'signup' ? 'new-password' : 'current-password';
  }

  submit(event: Event): void {
    event.preventDefault();
    if (this.pending) {
      return;
    }
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.reportValidity()) {
      return;
    }
    const data = new FormData(form);
    const email = String(data.get('email') ?? '');
    const password = String(data.get('password') ?? '');
    this.pending = true;
    this.error = '';
    const request = this.mode === 'signup'
      ? this.accounts.signup(email, password)
      : this.accounts.login(email, password);
    this.inflight?.unsubscribe();
    this.inflight = request.subscribe({
        next: () => {
        this.pending = false;
        const next = this.route.snapshot.queryParamMap.get('next');
        const target = next && next.startsWith('/') && !next.startsWith('//') ? next : '/';
        void this.router.navigateByUrl(target);
      },
      error: (failure: unknown) => {
        this.pending = false;
        this.error = messageFrom(failure);
      }
    });
  }

  loginAsAdmin(): void {
    if (this.pending || this.mode !== 'login' || !this.localAdminLogin) {
      return;
    }
    this.pending = true;
    this.error = '';
    this.inflight?.unsubscribe();
    this.inflight = this.accounts.localAdminLogin().subscribe({
      next: () => {
        this.pending = false;
        const next = this.route.snapshot.queryParamMap.get('next');
        const target = next && next.startsWith('/') && !next.startsWith('//') ? next : '/';
        void this.router.navigateByUrl(target);
      },
      error: (failure: unknown) => {
        this.pending = false;
        this.error = messageFrom(failure);
      }
    });
  }
}

function messageFrom(error: unknown): string {
  if (typeof error === 'object' && error !== null && 'error' in error) {
    const body = (error as { error?: unknown }).error;
    if (typeof body === 'object' && body !== null && 'message' in body) {
      const message = (body as { message?: unknown }).message;
      if (typeof message === 'string' && message.trim()) {
        return message;
      }
    }
  }
  return 'Something went wrong. Try again.';
}
