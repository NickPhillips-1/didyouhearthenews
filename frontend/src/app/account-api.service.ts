import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, finalize, map, of, tap } from 'rxjs';
import { Account } from './models';

/**
 * Reader session. Call {@link AccountApiService.me} once at startup.
 * A 204 response clears the account. Later navigations do not refetch.
 */
@Injectable({ providedIn: 'root' })
export class AccountApiService {
  readonly account = signal<Account | null>(null);
  /** True after {@link AccountApiService.me}, signup, login, or logout settles, including a failure. */
  readonly settled = signal(false);
  private readonly base = '/api/account';
  private generation = 0;

  constructor(private http: HttpClient) {}

  me(): Observable<Account | null> {
    const generation = this.generation;
    return this.http.get<Account>(`${this.base}/me`, { observe: 'response', withCredentials: true }).pipe(
      map((response) => (response.status === 204 ? null : response.body)),
      tap((account) => {
        if (this.generation === generation) {
          this.account.set(account);
        }
      }),
      finalize(() => this.settled.set(true))
    );
  }

  signup(email: string, password: string): Observable<Account> {
    this.generation += 1;
    return this.http.post<Account>(`${this.base}/signup`, { email, password }, { withCredentials: true }).pipe(
      tap((account) => {
        this.account.set(account);
        this.settled.set(true);
      }),
      finalize(() => this.settled.set(true))
    );
  }

  login(email: string, password: string): Observable<Account> {
    this.generation += 1;
    return this.http.post<Account>(`${this.base}/login`, { email, password }, { withCredentials: true }).pipe(
      tap((account) => {
        this.account.set(account);
        this.settled.set(true);
      }),
      finalize(() => this.settled.set(true))
    );
  }

  /** True when the local profile offers passwordless administrator login. */
  localAdminLoginAvailable(): Observable<boolean> {
    return this.http.get(`${this.base}/local-admin`, { observe: 'response', withCredentials: true }).pipe(
      map((response) => response.status === 204),
      catchError(() => of(false))
    );
  }

  localAdminLogin(): Observable<Account> {
    this.generation += 1;
    return this.http.post<Account>(`${this.base}/local-admin`, {}, { withCredentials: true }).pipe(
      tap((account) => {
        this.account.set(account);
        this.settled.set(true);
      }),
      finalize(() => this.settled.set(true))
    );
  }

  onboarding(topicIds: string[]): Observable<Account> {
    return this.http.put<Account>(`${this.base}/onboarding`, { topicIds }, { withCredentials: true }).pipe(
      tap((account) => this.account.set(account))
    );
  }

  finish(): Observable<Account> {
    return this.http.post<Account>(`${this.base}/finish`, {}, { withCredentials: true }).pipe(
      tap((account) => this.account.set(account))
    );
  }

  logout(): Observable<void> {
    this.generation += 1;
    return this.http.post<void>(`${this.base}/logout`, {}, { withCredentials: true }).pipe(
      tap(() => this.account.set(null)),
      map(() => undefined),
      finalize(() => this.settled.set(true))
    );
  }
}
