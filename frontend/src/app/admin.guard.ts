import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { StoryApiService } from './story-api.service';

/** Administrator session. A reader is turned away before the page loads. */
export const adminGuard: CanActivateFn = (_route, state) => {
  const api = inject(StoryApiService);
  const router = inject(Router);
  return api.managementAccess().pipe(
    map((access) => {
      if (!access.signedIn) {
        return router.createUrlTree(['/login'], { queryParams: { next: state.url } });
      }
      if (!access.admin) {
        return router.createUrlTree(['/administrators']);
      }
      return true;
    }),
    catchError(() => of(router.createUrlTree(['/login'], { queryParams: { next: state.url } })))
  );
};
