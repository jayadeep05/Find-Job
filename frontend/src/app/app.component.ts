import { Component, HostListener, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Subscription, interval } from 'rxjs';
import {
  BatchProgressResponse,
  DashboardStats,
  SmtpSettings
} from './models/email-system.models';
import { AuthService } from './services/auth.service';
import { EmailApiService } from './services/email-api.service';
import { OverviewTabComponent, NavPage } from './components/overview-tab/overview-tab.component';
import { RecruitersTabComponent } from './components/recruiters-tab/recruiters-tab.component';
import { ComposerTabComponent } from './components/composer-tab/composer-tab.component';
import { LogsTabComponent } from './components/logs-tab/logs-tab.component';
import { SettingsTabComponent } from './components/settings-tab/settings-tab.component';
import { SchedulesTabComponent } from './components/schedules-tab/schedules-tab.component';
import { AdminPdfsTabComponent } from './components/admin-pdfs-tab/admin-pdfs-tab.component';
import { AdminUsersTabComponent } from './components/admin-users-tab/admin-users-tab.component';
import { LoginComponent } from './components/login/login.component';

interface PageMeta {
  title: string;
  subtitle: string;
}

const PAGE_META: Record<NavPage, PageMeta> = {
  overview: {
    title: 'Overview',
    subtitle: 'Your readiness checklist, outreach summary, and active safeguards'
  },
  contacts: {
    title: 'Contacts',
    subtitle: 'Import recruiter emails, filter by location or status, and launch batches'
  },
  template: {
    title: 'Template & Resume',
    subtitle: 'Customize your email wording, preview it live, and send a test message'
  },
  schedules: {
    title: 'Schedules',
    subtitle: 'Automate daily, weekday, or one-time outreach runs'
  },
  history: {
    title: 'History',
    subtitle: 'Audit log of simulated and live emails sent from your account'
  },
  settings: {
    title: 'Settings',
    subtitle: 'Configure your email connection, delivery mode, blocklist, and profile'
  },
  'admin-pdfs': {
    title: 'Admin PDFs',
    subtitle: 'Upload and manage shared job PDFs that all users can extract from in Contacts'
  },
  users: {
    title: 'Users',
    subtitle: 'Manage user accounts, access status, and company domain protection'
  }
};

const VALID_PAGES: NavPage[] = ['overview', 'contacts', 'template', 'schedules', 'history', 'settings', 'admin-pdfs', 'users'];

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    CommonModule,
    LoginComponent,
    OverviewTabComponent,
    RecruitersTabComponent,
    ComposerTabComponent,
    SchedulesTabComponent,
    LogsTabComponent,
    SettingsTabComponent,
    AdminPdfsTabComponent,
    AdminUsersTabComponent
  ],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css'
})
export class AppComponent implements OnInit, OnDestroy {
  @ViewChild(OverviewTabComponent) overviewTab?: OverviewTabComponent;
  @ViewChild(RecruitersTabComponent) recruitersTab?: RecruitersTabComponent;
  @ViewChild(LogsTabComponent) logsTab?: LogsTabComponent;
  @ViewChild(SchedulesTabComponent) schedulesTab?: SchedulesTabComponent;
  @ViewChild(AdminPdfsTabComponent) adminPdfsTab?: AdminPdfsTabComponent;
  @ViewChild(AdminUsersTabComponent) adminUsersTab?: AdminUsersTabComponent;

  activePage: NavPage = 'overview';
  mobileNavOpen = false;
  accountMenuOpen = false;

  stats: DashboardStats = {
    totalContacts: 0,
    pendingContacts: 0,
    sentContacts: 0,
    failedContacts: 0,
    skippedContacts: 0,
    totalLogs: 0
  };
  progress: BatchProgressResponse | null = null;
  dryRunMode = true;

  toast: { success: boolean; message: string } | null = null;
  private toastTimer?: ReturnType<typeof setTimeout>;
  private pollSub?: Subscription;
  private authSub?: Subscription;

  constructor(private api: EmailApiService, public auth: AuthService) {}

  ngOnInit(): void {
    this.syncPageFromHash();
    this.authSub = this.auth.currentUser$.subscribe((user) => {
      if (user) {
        this.syncPageFromHash();
        this.loadAuthenticatedDashboard();
      } else {
        this.stopPolling();
        this.mobileNavOpen = false;
        this.accountMenuOpen = false;
        this.activePage = 'overview';
      }
    });
    if (this.auth.isLoggedIn) {
      this.auth.refreshMe().subscribe({ error: () => {} });
    }
  }

  ngOnDestroy(): void {
    this.stopPolling();
    this.authSub?.unsubscribe();
    if (this.toastTimer) clearTimeout(this.toastTimer);
  }

  @HostListener('window:hashchange')
  onHashChange(): void {
    if (this.auth.isLoggedIn) {
      this.syncPageFromHash(true);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.mobileNavOpen = false;
    this.accountMenuOpen = false;
  }

  @HostListener('document:click')
  onDocumentClick(): void {
    this.accountMenuOpen = false;
  }

  get pageMeta(): PageMeta {
    return PAGE_META[this.activePage];
  }

  get userDisplayName(): string {
    return this.auth.currentUser?.fullName || this.auth.currentUser?.username || 'Account';
  }

  get userInitials(): string {
    const parts = this.userDisplayName.replace(/\(.*?\)/g, '').trim().split(/[\s._@]+/).filter(Boolean);
    if (parts.length >= 2) {
      return (parts[0][0] + parts[1][0]).toUpperCase();
    }
    return (parts[0] || 'U').slice(0, 2).toUpperCase();
  }

  get progressPercent(): number {
    if (!this.progress || !this.progress.total) return 0;
    return Math.round((this.progress.processed / this.progress.total) * 100);
  }

  get currentYear(): number {
    return new Date().getFullYear();
  }

  toggleAccountMenu(event: MouseEvent): void {
    event.stopPropagation();
    this.accountMenuOpen = !this.accountMenuOpen;
  }

  onLoggedIn(): void {
    this.navigateTo('overview');
  }

  logout(): void {
    this.stopPolling();
    this.auth.logout();
    this.stats = {
      totalContacts: 0,
      pendingContacts: 0,
      sentContacts: 0,
      failedContacts: 0,
      skippedContacts: 0,
      totalLogs: 0
    };
    this.progress = null;
    this.dryRunMode = true;
    this.toast = null;
    this.accountMenuOpen = false;
    this.mobileNavOpen = false;
    if (window.location.hash) {
      history.replaceState(null, '', window.location.pathname + window.location.search);
    }
  }

  navigateTo(page: NavPage): void {
    if ((page === 'users' || page === 'admin-pdfs') && !this.auth.isAdmin) {
      page = 'overview';
    }
    this.activePage = page;
    this.mobileNavOpen = false;
    this.accountMenuOpen = false;
    const nextHash = `#/${page}`;
    if (window.location.hash !== nextHash) {
      window.location.hash = nextHash;
    }
    this.refreshActivePage();
  }

  refreshStats(): void {
    if (!this.auth.isLoggedIn) return;
    this.api.getStats().subscribe({
      next: (s) => (this.stats = s)
    });
  }

  loadSmtpMode(): void {
    if (!this.auth.isLoggedIn) return;
    this.api.getSmtpSettings().subscribe({
      next: (s) => (this.dryRunMode = s.dryRunMode)
    });
  }

  onSettingsUpdated(settings: SmtpSettings): void {
    this.dryRunMode = settings.dryRunMode;
    this.overviewTab?.loadOverview();
  }

  onBatchStarted(): void {
    this.startPolling();
  }

  cancelBatch(): void {
    this.api.cancelBatch().subscribe({
      next: (res) => this.showToast(res)
    });
  }

  showToast(evt: { success: boolean; message: string }): void {
    this.toast = evt;
    if (this.toastTimer) clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.toast = null;
    }, 5500);
  }

  private syncPageFromHash(refresh = false): void {
    const raw = window.location.hash.replace(/^#\/?/, '').trim().toLowerCase() as NavPage;
    if (VALID_PAGES.includes(raw) && ((raw !== 'users' && raw !== 'admin-pdfs') || this.auth.isAdmin)) {
      this.activePage = raw;
    } else {
      this.activePage = 'overview';
    }
    if (refresh) {
      this.refreshActivePage();
    }
  }

  private refreshActivePage(): void {
    setTimeout(() => {
      if (this.activePage === 'overview') {
        this.refreshStats();
        this.overviewTab?.loadOverview();
      } else if (this.activePage === 'history') {
        this.logsTab?.loadLogs();
      } else if (this.activePage === 'contacts') {
        this.recruitersTab?.loadRecruiters();
        this.recruitersTab?.loadSharedPdfs();
      } else if (this.activePage === 'schedules') {
        this.schedulesTab?.loadSchedules();
      } else if (this.activePage === 'admin-pdfs') {
        this.adminPdfsTab?.loadPdfs();
      } else if (this.activePage === 'users') {
        this.adminUsersTab?.loadUsers();
      }
    });
  }

  private loadAuthenticatedDashboard(): void {
    this.refreshStats();
    this.loadSmtpMode();
    this.fetchProgress();
  }

  private fetchProgress(): void {
    if (!this.auth.isLoggedIn) return;
    this.api.getProgress().subscribe({
      next: (p) => {
        this.progress = p;
        if (p.running) {
          this.startPolling();
        }
      }
    });
  }

  private startPolling(): void {
    if (this.pollSub) return;
    this.pollSub = interval(1000).subscribe(() => {
      if (!this.auth.isLoggedIn) {
        this.stopPolling();
        return;
      }
      this.api.getProgress().subscribe({
        next: (p) => {
          this.progress = p;
          if (!p.running) {
            this.stopPolling();
            this.refreshStats();
            this.overviewTab?.loadOverview();
            this.recruitersTab?.loadRecruiters();
            this.logsTab?.loadLogs();
            this.schedulesTab?.loadSchedules();
            if (p.lastMessage) {
              this.showToast({ success: p.failedCount === 0, message: p.lastMessage });
            }
          }
        }
      });
    });
  }

  private stopPolling(): void {
    this.pollSub?.unsubscribe();
    this.pollSub = undefined;
  }
}
