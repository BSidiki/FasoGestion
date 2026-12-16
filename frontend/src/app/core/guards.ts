import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Auth } from './auth';

export const authGuard: CanActivateFn = () => {
  const auth = inject(Auth);
  return auth.token ? true : inject(Router).parseUrl('/connexion');
};

/** route.data.perms : il suffit d'avoir l'une des permissions. */
export const permGuard: CanActivateFn = (route) => {
  const auth = inject(Auth);
  const perms = (route.data['perms'] as string[] | undefined) ?? [];
  return auth.has(...perms) ? true : inject(Router).parseUrl('/');
};
