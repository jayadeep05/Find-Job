import { Component, ElementRef, EventEmitter, Output, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../services/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.css'
})
export class LoginComponent {
  @Output() loggedIn = new EventEmitter<void>();
  @ViewChild('loginUserInput') loginUserInput?: ElementRef<HTMLInputElement>;
  @ViewChild('regNameInput') regNameInput?: ElementRef<HTMLInputElement>;

  mode: 'signin' | 'signup' = 'signin';

  // Sign In state
  username = '';
  password = '';
  showPassword = false;
  loading = false;
  errorMessage = '';

  // Sign Up state
  regFullName = '';
  regUsername = '';
  regPassword = '';
  regConfirmPassword = '';
  regCompany = '';
  regCompanyDomain = '';
  showRegPassword = false;
  regLoading = false;
  regErrorMessage = '';

  readonly currentYear = new Date().getFullYear();

  constructor(private auth: AuthService) {}

  switchMode(next: 'signin' | 'signup'): void {
    this.mode = next;
    this.errorMessage = '';
    this.regErrorMessage = '';
    setTimeout(() => {
      const target = next === 'signin'
        ? this.loginUserInput?.nativeElement
        : this.regNameInput?.nativeElement;
      target?.focus();
    });
  }

  submitLogin(): void {
    if (!this.username.trim() || !this.password) {
      this.errorMessage = 'Please enter both username and password.';
      return;
    }
    this.loading = true;
    this.errorMessage = '';
    this.auth.login(this.username.trim(), this.password).subscribe({
      next: () => {
        this.loading = false;
        this.loggedIn.emit();
      },
      error: (err) => {
        this.loading = false;
        this.errorMessage = this.formatAuthError(err, 'Sign in failed. Please verify your credentials.');
      }
    });
  }

  submitSignup(): void {
    const cleanUser = this.regUsername.trim();
    if (cleanUser.length < 3) {
      this.regErrorMessage = 'Username must be at least 3 characters.';
      return;
    }
    if (cleanUser.includes(':')) {
      this.regErrorMessage = 'Username cannot contain ":".';
      return;
    }
    if (this.regPassword.trim().length < 6) {
      this.regErrorMessage = 'Password must be at least 6 characters.';
      return;
    }
    if (this.regPassword !== this.regConfirmPassword) {
      this.regErrorMessage = 'Passwords do not match.';
      return;
    }

    this.regLoading = true;
    this.regErrorMessage = '';
    this.auth.register({
      username: cleanUser,
      password: this.regPassword,
      fullName: this.regFullName.trim() || cleanUser,
      currentCompany: this.regCompany.trim(),
      currentCompanyDomain: this.regCompanyDomain.trim()
    }).subscribe({
      next: () => {
        this.regLoading = false;
        this.loggedIn.emit();
      },
      error: (err) => {
        this.regLoading = false;
        this.regErrorMessage = this.formatAuthError(err, 'Could not create account. Please try again.');
      }
    });
  }

  private formatAuthError(err: any, fallback: string): string {
    if (err?.status === 0 || err?.status === 502 || err?.status === 504) {
      return 'Cannot reach the backend server (port 8080). Please start the backend and try again.';
    }
    return err?.error?.message || fallback;
  }
}
