import { Component, EventEmitter, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AccountStatus, AdminUserRequest, UserProfile, UserRole } from '../../models/email-system.models';
import { AuthService } from '../../services/auth.service';
import { EmailApiService } from '../../services/email-api.service';
import { PaginationComponent, paginateList } from '../pagination/pagination.component';

@Component({
  selector: 'app-admin-users-tab',
  standalone: true,
  imports: [CommonModule, FormsModule, PaginationComponent],
  templateUrl: './admin-users-tab.component.html',
  styleUrl: './admin-users-tab.component.css'
})
export class AdminUsersTabComponent implements OnInit {
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();

  users: UserProfile[] = [];
  loading = false;
  saving = false;
  searchQuery = '';
  currentPage = 1;
  pageSize = 25;

  editingUserId: number | null = null;
  username = '';
  fullName = '';
  password = '';
  role: UserRole = 'USER';
  status: AccountStatus = 'ACTIVE';
  currentCompany = '';
  currentCompanyDomain = '';

  constructor(private api: EmailApiService, public auth: AuthService) {}

  ngOnInit(): void {
    this.loadUsers();
  }

  loadUsers(): void {
    this.loading = true;
    this.api.getAdminUsers().subscribe({
      next: (list) => {
        this.users = list;
        this.currentPage = paginateList(this.filteredUsers, this.currentPage, this.pageSize).page;
        this.loading = false;
      },
      error: (err) => {
        this.loading = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to load users.' });
      }
    });
  }

  get filteredUsers(): UserProfile[] {
    const q = this.searchQuery.trim().toLowerCase();
    if (!q) return this.users;
    return this.users.filter((u) =>
      (u.username || '').toLowerCase().includes(q)
      || (u.fullName || '').toLowerCase().includes(q)
      || (u.currentCompany || '').toLowerCase().includes(q)
      || (u.currentCompanyDomain || '').toLowerCase().includes(q)
      || (u.role || '').toLowerCase().includes(q)
      || (u.status || '').toLowerCase().includes(q)
    );
  }

  get pagedUsers(): UserProfile[] {
    return paginateList(this.filteredUsers, this.currentPage, this.pageSize).items;
  }

  saveUser(): void {
    if (!this.username.trim()) {
      this.notify.emit({ success: false, message: 'Username is required.' });
      return;
    }
    if (this.username.includes(':')) {
      this.notify.emit({ success: false, message: 'Username cannot contain ":".' });
      return;
    }
    if (!this.editingUserId && (!this.password || this.password.trim().length < 6)) {
      this.notify.emit({ success: false, message: 'Password (min 6 characters) is required for a new user.' });
      return;
    }
    if (this.editingUserId && this.password.trim() && this.password.trim().length < 6) {
      this.notify.emit({ success: false, message: 'New password must be at least 6 characters.' });
      return;
    }

    const payload: AdminUserRequest = {
      username: this.username.trim(),
      fullName: this.fullName.trim(),
      role: this.role,
      status: this.status,
      currentCompany: this.currentCompany.trim(),
      currentCompanyDomain: this.currentCompanyDomain.trim()
    };
    if (this.password.trim()) {
      payload.password = this.password.trim();
    }

    this.saving = true;
    const req$ = this.editingUserId
      ? this.api.updateAdminUser(this.editingUserId, payload)
      : this.api.createAdminUser(payload);

    req$.subscribe({
      next: (saved) => {
        this.saving = false;
        const editedSelf = this.editingUserId !== null && this.auth.currentUser?.id === this.editingUserId;
        this.notify.emit({
          success: true,
          message: this.editingUserId
            ? `Updated user "${saved.username}".`
            : `Created user "${saved.username}".`
        });
        this.resetForm();
        this.loadUsers();
        if (editedSelf) {
          this.auth.refreshMe().subscribe({ error: () => {} });
        }
      },
      error: (err) => {
        this.saving = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Could not save user.' });
      }
    });
  }

  startEdit(u: UserProfile): void {
    this.editingUserId = u.id;
    this.username = u.username;
    this.fullName = u.fullName || '';
    this.password = '';
    this.role = u.role;
    this.status = u.status;
    this.currentCompany = u.currentCompany || '';
    this.currentCompanyDomain = u.currentCompanyDomain || '';
  }

  resetForm(): void {
    this.editingUserId = null;
    this.username = '';
    this.fullName = '';
    this.password = '';
    this.role = 'USER';
    this.status = 'ACTIVE';
    this.currentCompany = '';
    this.currentCompanyDomain = '';
  }

  toggleSuspend(u: UserProfile): void {
    const req$ = u.status === 'ACTIVE'
      ? this.api.suspendAdminUser(u.id)
      : this.api.activateAdminUser(u.id);

    req$.subscribe({
      next: (updated) => {
        this.notify.emit({
          success: true,
          message: `Account "${updated.username}" is now ${updated.status}.`
        });
        this.loadUsers();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Status update failed.' });
      }
    });
  }

  deleteUser(u: UserProfile): void {
    if (!confirm(`Delete user "${u.username}" and all their contacts, schedules, and logs?`)) {
      return;
    }
    this.api.deleteAdminUser(u.id).subscribe({
      next: (res) => {
        this.notify.emit(res);
        if (this.editingUserId === u.id) this.resetForm();
        this.loadUsers();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Delete user failed.' });
      }
    });
  }

  isSelf(u: UserProfile): boolean {
    return this.auth.currentUser?.id === u.id;
  }
}
