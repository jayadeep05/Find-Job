import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, tap } from 'rxjs';
import { LoginResponse, UserProfile } from '../models/email-system.models';

const TOKEN_KEY = 'ess_auth_token';
const USER_KEY = 'ess_auth_user';

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly baseUrl = '/api/auth';
  private readonly userSubject = new BehaviorSubject<UserProfile | null>(this.readStoredUser());
  readonly currentUser$ = this.userSubject.asObservable();

  constructor(private http: HttpClient) {
    // Clean up legacy shared localStorage tokens so sessions stay isolated per browser tab
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
  }

  get token(): string | null {
    return sessionStorage.getItem(TOKEN_KEY);
  }

  get currentUser(): UserProfile | null {
    return this.userSubject.value;
  }

  get isLoggedIn(): boolean {
    return !!this.token && !!this.userSubject.value;
  }

  get isAdmin(): boolean {
    return this.userSubject.value?.role === 'ADMIN';
  }

  login(username: string, password: string): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(`${this.baseUrl}/login`, { username, password }).pipe(
      tap((res) => {
        sessionStorage.setItem(TOKEN_KEY, res.token);
        sessionStorage.setItem(USER_KEY, JSON.stringify(res.user));
        this.userSubject.next(res.user);
      })
    );
  }

  register(payload: {
    username: string;
    password: string;
    fullName?: string;
    currentCompany?: string;
    currentCompanyDomain?: string;
  }): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(`${this.baseUrl}/register`, payload).pipe(
      tap((res) => {
        sessionStorage.setItem(TOKEN_KEY, res.token);
        sessionStorage.setItem(USER_KEY, JSON.stringify(res.user));
        this.userSubject.next(res.user);
      })
    );
  }

  refreshMe(): Observable<UserProfile> {
    return this.http.get<UserProfile>(`${this.baseUrl}/me`).pipe(
      tap((user) => {
        sessionStorage.setItem(USER_KEY, JSON.stringify(user));
        this.userSubject.next(user);
      })
    );
  }

  updateOwnProfile(payload: {
    fullName?: string;
    currentCompany?: string;
    currentCompanyDomain?: string;
    targetRoles?: string;
    preferredLocations?: string;
    yearsExperience?: number;
    newPassword?: string;
  }): Observable<UserProfile> {
    return this.http.put<UserProfile>(`${this.baseUrl}/me`, payload).pipe(
      tap((user) => {
        sessionStorage.setItem(USER_KEY, JSON.stringify(user));
        this.userSubject.next(user);
      })
    );
  }

  logout(): void {
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USER_KEY);
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    this.userSubject.next(null);
  }

  private readStoredUser(): UserProfile | null {
    try {
      const raw = sessionStorage.getItem(USER_KEY);
      return raw ? (JSON.parse(raw) as UserProfile) : null;
    } catch {
      return null;
    }
  }
}
