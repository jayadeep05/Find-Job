import { Component, EventEmitter, Input, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import {
  DashboardStats,
  MailSchedule,
  ResumeInfoResponse,
  SmtpSettings
} from '../../models/email-system.models';
import { AuthService } from '../../services/auth.service';
import { EmailApiService } from '../../services/email-api.service';

export type NavPage = 'overview' | 'contacts' | 'template' | 'schedules' | 'history' | 'settings' | 'admin-pdfs' | 'users';

interface ChecklistStep {
  title: string;
  description: string;
  done: boolean;
  actionLabel: string;
  target: NavPage;
}

@Component({
  selector: 'app-overview-tab',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './overview-tab.component.html',
  styleUrl: './overview-tab.component.css'
})
export class OverviewTabComponent implements OnInit {
  @Input() stats: DashboardStats = {
    totalContacts: 0,
    pendingContacts: 0,
    sentContacts: 0,
    failedContacts: 0,
    skippedContacts: 0,
    totalLogs: 0
  };
  @Input() dryRunMode = true;
  @Output() navigate = new EventEmitter<NavPage>();

  loading = true;
  smtp: SmtpSettings | null = null;
  resume: ResumeInfoResponse | null = null;
  schedules: MailSchedule[] = [];

  constructor(private api: EmailApiService, public auth: AuthService) {}

  ngOnInit(): void {
    this.loadOverview();
  }

  loadOverview(): void {
    this.loading = true;
    forkJoin({
      smtp: this.api.getSmtpSettings().pipe(catchError(() => of(null))),
      resume: this.api.getResumeInfo().pipe(catchError(() => of(null))),
      schedules: this.api.getSchedules().pipe(catchError(() => of([] as MailSchedule[])))
    }).subscribe(({ smtp, resume, schedules }) => {
      this.smtp = smtp;
      this.resume = resume;
      this.schedules = schedules;
      this.loading = false;
    });
  }

  get displayName(): string {
    const raw = this.auth.currentUser?.fullName || this.auth.currentUser?.username || 'there';
    return raw.split(/[\s@]/)[0];
  }

  get smtpReady(): boolean {
    return !!(this.smtp?.username?.trim() && this.smtp?.hasPassword);
  }

  get blocklistReady(): boolean {
    const domain = this.auth.currentUser?.currentCompanyDomain?.trim();
    const blocked = this.smtp?.blockedDomains?.trim();
    return !!(domain || blocked);
  }

  get delaySeconds(): string {
    const ms = this.smtp?.delayBetweenEmailsMs ?? 3000;
    const sec = Math.round((ms / 1000) * 10) / 10;
    return `${sec}s`;
  }

  get activeSchedules(): MailSchedule[] {
    return this.schedules.filter((s) => s.enabled && s.status !== 'COMPLETED');
  }

  get nextScheduled(): MailSchedule | null {
    const upcoming = this.activeSchedules
      .filter((s) => !!s.nextRunAt)
      .sort((a, b) => new Date(a.nextRunAt!).getTime() - new Date(b.nextRunAt!).getTime());
    return upcoming[0] || null;
  }

  get steps(): ChecklistStep[] {
    return [
      {
        title: 'Connect your email account',
        description: this.smtpReady
          ? `Connected as ${this.smtp?.username}`
          : 'Add your Gmail address and 16-character App Password so outreach can be sent.',
        done: this.smtpReady,
        actionLabel: this.smtpReady ? 'Review SMTP' : 'Connect Email',
        target: 'settings'
      },
      {
        title: 'Protect your current employer',
        description: this.blocklistReady
          ? `Blocking: ${this.blockedSummary}`
          : 'List your current company domain so we never email or test your employer.',
        done: this.blocklistReady,
        actionLabel: 'Edit Blocklist',
        target: 'settings'
      },
      {
        title: 'Check your template & resume',
        description: this.resume?.available
          ? `Resume attached: ${this.resume.fileName}`
          : 'Upload your latest PDF or DOCX resume and review the email wording.',
        done: !!this.resume?.available,
        actionLabel: this.resume?.available ? 'Edit Template' : 'Upload Resume',
        target: 'template'
      },
      {
        title: 'Add recruiter contacts',
        description: this.stats.totalContacts > 0
          ? `${this.stats.totalContacts} contact(s) loaded (${this.stats.pendingContacts} ready to send)`
          : 'Import from a daily job PDF, paste a list of emails, or upload a CSV file.',
        done: this.stats.totalContacts > 0,
        actionLabel: this.stats.totalContacts > 0 ? 'View Contacts' : 'Import Contacts',
        target: 'contacts'
      },
      {
        title: 'Send a safe test email',
        description: this.stats.totalLogs > 0
          ? `${this.stats.totalLogs} email attempt(s) logged in history`
          : 'Preview the finished email and send one test message before launching a batch.',
        done: this.stats.totalLogs > 0,
        actionLabel: 'Open Composer',
        target: 'template'
      }
    ];
  }

  get completedCount(): number {
    return this.steps.filter((s) => s.done).length;
  }

  get allReady(): boolean {
    return this.completedCount === this.steps.length;
  }

  get progressPercent(): number {
    return Math.round((this.completedCount / this.steps.length) * 100);
  }

  get blockedSummary(): string {
    const raw = (this.smtp?.blockedDomains || this.auth.currentUser?.currentCompanyDomain || '').trim();
    if (!raw) return 'None configured';
    const items = raw.split(/[,;\s]+/).filter(Boolean);
    if (items.length <= 2) return items.join(', ');
    return `${items.slice(0, 2).join(', ')} +${items.length - 2} more`;
  }

  get primaryAction(): { label: string; target: NavPage } {
    const firstIncomplete = this.steps.find((s) => !s.done);
    if (firstIncomplete) {
      return { label: firstIncomplete.actionLabel, target: firstIncomplete.target };
    }
    if (this.stats.pendingContacts > 0) {
      return { label: `Review & Send (${this.stats.pendingContacts} pending)`, target: 'contacts' };
    }
    return { label: 'Import More Contacts', target: 'contacts' };
  }

  go(target: NavPage): void {
    this.navigate.emit(target);
  }
}
