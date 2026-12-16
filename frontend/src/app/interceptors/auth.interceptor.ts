import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../services/auth.service';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const token = auth.token;

  const isPublicAuth = req.url.startsWith('/api/auth/login') || req.url.startsWith('/api/auth/register');

  const authReq = token && req.url.startsWith('/api') && !isPublicAuth
    ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : req;

  return next(authReq).pipe(
    catchError((err: HttpErrorResponse) => {
      const msg = String(err.error?.message || '').toLowerCase();
      if (!isPublicAuth
          && (err.status === 401 || (err.status === 403 && msg.includes('suspended')))) {
        auth.logout();
      }
      return throwError(() => err);
    })
  );
};
