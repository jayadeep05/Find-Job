import { Component, EventEmitter, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { SmtpSettings } from '../../models/email-system.models';
import { AuthService } from '../../services/auth.service';
import { EmailApiService } from '../../services/email-api.service';

@Component({
  selector: 'app-settings-tab',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './settings-tab.component.html',
  styleUrl: './settings-tab.component.css'
})
export class SettingsTabComponent implements OnInit {
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() settingsUpdated = new EventEmitter<SmtpSettings>();

  settings: SmtpSettings = {
    host: 'smtp.gmail.com',
    port: 587,
    username: '',
    password: '',
    hasPassword: false,
    senderDisplayName: '',
    startTlsEnabled: true,
    sslEnabled: false,
    dryRunMode: true,
    delayBetweenEmailsMs: 3000,
    blockedDomains: ''
  };

  delaySeconds = 3;
  showAdvanced = false;
  sentToday = 0;
  dailySendLimit = 50;

  fullName = '';
  currentCompany = '';
  currentCompanyDomain = '';
  targetRoles = '';
  preferredLocations = '';
  yearsExperience: number | null = null;
  newPassword = '';
  savingProfile = false;

  saving = false;
  testing = false;

  constructor(private api: EmailApiService, public auth: AuthService) {}

  ngOnInit(): void {
    this.loadSettings();
    this.api.getStats().subscribe({
      next: (st) => {
        this.sentToday = st.sentToday ?? 0;
        this.dailySendLimit = st.dailySendLimit ?? 50;
      },
      error: () => {}
    });
    const u = this.auth.currentUser;
    if (u) {
      this.fullName = u.fullName || '';
      this.currentCompany = u.currentCompany || '';
      this.currentCompanyDomain = u.currentCompanyDomain || '';
      this.targetRoles = u.targetRoles || '';
      this.preferredLocations = u.preferredLocations || '';
      this.yearsExperience = u.yearsExperience ?? null;
    }
  }

  saveProfile(): void {
    this.savingProfile = true;
    this.auth.updateOwnProfile({
      fullName: this.fullName,
      currentCompany: this.currentCompany,
      currentCompanyDomain: this.currentCompanyDomain,
      targetRoles: this.targetRoles,
      preferredLocations: this.preferredLocations,
      yearsExperience: this.yearsExperience !== null && String(this.yearsExperience) !== '' ? Number(this.yearsExperience) : -1,
      newPassword: this.newPassword || undefined
    }).subscribe({
      next: () => {
        this.savingProfile = false;
        this.newPassword = '';
        this.loadSettings();
        this.notify.emit({ success: true, message: 'Account & current company protection saved.' });
      },
      error: (err) => {
        this.savingProfile = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to save profile.' });
      }
    });
  }

  loadSettings(): void {
    this.api.getSmtpSettings().subscribe({
      next: (s) => {
        this.settings = s;
        this.delaySeconds = Math.max(0.5, Math.min(60, Math.round(((s.delayBetweenEmailsMs || 3000) / 1000) * 10) / 10));
      },
      error: () => this.notify.emit({ success: false, message: 'Failed to load SMTP settings.' })
    });
  }

  save(): void {
    const port = Number(this.settings.port);
    if (!Number.isInteger(port) || port < 1 || port > 65535) {
      this.notify.emit({ success: false, message: 'SMTP port must be between 1 and 65535.' });
      return;
    }
    if (this.settings.startTlsEnabled && this.settings.sslEnabled) {
      this.notify.emit({ success: false, message: 'Choose either STARTTLS (port 587) or SSL (port 465), not both.' });
      return;
    }
    const clampedSec = Math.max(0.5, Math.min(60, Number(this.delaySeconds) || 3));
    this.delaySeconds = clampedSec;
    this.settings.port = port;
    this.settings.delayBetweenEmailsMs = Math.round(clampedSec * 1000);
    this.saving = true;
    this.api.saveSmtpSettings(this.settings).subscribe({
      next: (saved) => {
        this.settings = saved;
        this.delaySeconds = Math.max(0.5, Math.min(60, Math.round(((saved.delayBetweenEmailsMs || 3000) / 1000) * 10) / 10));
        this.saving = false;
        this.settingsUpdated.emit(saved);
        this.notify.emit({ success: true, message: 'SMTP settings saved.' });
      },
      error: (err) => {
        this.saving = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to save settings.' });
      }
    });
  }

  onStartTlsToggle(checked: boolean): void {
    this.settings.startTlsEnabled = checked;
    if (checked) {
      this.settings.sslEnabled = false;
      if (this.settings.port === 465) {
        this.settings.port = 587;
      }
    }
  }

  onSslToggle(checked: boolean): void {
    this.settings.sslEnabled = checked;
    if (checked) {
      this.settings.startTlsEnabled = false;
      if (this.settings.port === 587) {
        this.settings.port = 465;
      }
    }
  }

  testConnection(): void {
    this.testing = true;
    this.api.testSmtpConnection().subscribe({
      next: (res) => {
        this.testing = false;
        this.notify.emit({ success: res.success, message: res.message });
      },
      error: (err) => {
        this.testing = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Connection test failed.' });
      }
    });
  }

  applyGmailPreset(): void {
    this.settings.host = 'smtp.gmail.com';
    this.settings.port = 587;
    this.settings.startTlsEnabled = true;
    this.settings.sslEnabled = false;
  }

  applyOutlookPreset(): void {
    this.settings.host = 'smtp.office365.com';
    this.settings.port = 587;
    this.settings.startTlsEnabled = true;
    this.settings.sslEnabled = false;
  }

  get activePreset(): 'gmail' | 'outlook' | 'custom' {
    const h = (this.settings.host || '').toLowerCase();
    if (h === 'smtp.gmail.com' && this.settings.port === 587 && this.settings.startTlsEnabled) {
      return 'gmail';
    }
    if (h === 'smtp.office365.com' && this.settings.port === 587 && this.settings.startTlsEnabled) {
      return 'outlook';
    }
    return 'custom';
  }

  get delaySecondsLabel(): string {
    return `${this.delaySeconds}s`;
  }

  get smtpReady(): boolean {
    return !!(this.settings.username?.trim() && this.settings.hasPassword);
  }

  get blockedCount(): number {
    const combined = `${this.settings.blockedDomains || ''},${this.currentCompanyDomain || ''}`;
    const items = combined.split(/[,;\s]+/).map((s) => s.trim().toLowerCase()).filter(Boolean);
    return new Set(items).size;
  }
}
