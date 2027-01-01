import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountApiService } from './account-api.service';
import { Account } from './models';

describe('AccountApiService', () => {
  let service: AccountApiService;
  let http: HttpTestingController;
  const created: Account = {
    email: 'reader@example.test',
    onboarding: 'choose',
    topicIds: []
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AccountApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('does not let a late me() 204 clear the account after signup', () => {
    service.me().subscribe();
    service.signup('reader@example.test', 'NewsRater123!').subscribe();

    const signup = http.expectOne('/api/account/signup');
    expect(signup.request.method).toBe('POST');
    signup.flush(created, { status: 201, statusText: 'Created' });
    expect(service.account()).toEqual(created);
    expect(service.settled()).toBeTrue();

    const me = http.expectOne('/api/account/me');
    expect(me.request.method).toBe('GET');
    me.flush(null, { status: 204, statusText: 'No Content' });
    expect(service.account()).toEqual(created);
    expect(service.settled()).toBeTrue();
  });

  it('sets settled after me, signup, login, and logout errors', () => {
    service.me().subscribe({ error: () => undefined });
    http.expectOne('/api/account/me').flush({ message: 'down' }, { status: 500, statusText: 'Error' });
    expect(service.settled()).toBeTrue();

    service.settled.set(false);
    service.signup('reader@example.test', 'NewsRater123!').subscribe({ error: () => undefined });
    http.expectOne('/api/account/signup').flush({ message: 'down' }, { status: 500, statusText: 'Error' });
    expect(service.settled()).toBeTrue();

    service.settled.set(false);
    service.login('reader@example.test', 'NewsRater123!').subscribe({ error: () => undefined });
    http.expectOne('/api/account/login').flush({ message: 'down' }, { status: 401, statusText: 'Unauthorized' });
    expect(service.settled()).toBeTrue();

    service.settled.set(false);
    service.logout().subscribe({ error: () => undefined });
    http.expectOne('/api/account/logout').flush({ message: 'down' }, { status: 500, statusText: 'Error' });
    expect(service.settled()).toBeTrue();
  });

  it('reports local administrator login from a 204 and hides it on 404', () => {
    let available: boolean | undefined;
    service.localAdminLoginAvailable().subscribe((value) => {
      available = value;
    });
    http.expectOne('/api/account/local-admin').flush(null, { status: 204, statusText: 'No Content' });
    expect(available).toBeTrue();

    service.localAdminLoginAvailable().subscribe((value) => {
      available = value;
    });
    http.expectOne('/api/account/local-admin').flush(null, { status: 404, statusText: 'Not Found' });
    expect(available).toBeFalse();
  });
});
