import { Component, ElementRef, EventEmitter, Input, OnDestroy, OnInit, Output, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subject, Subscription, of } from 'rxjs';
import { catchError, debounceTime, switchMap } from 'rxjs/operators';
import {
  EmailTemplateConfig,
  PreviewResponse,
  ResumeInfoResponse,
  SavedEmailTemplate
} from '../../models/email-system.models';
import { AuthService } from '../../services/auth.service';
import { EmailApiService } from '../../services/email-api.service';

@Component({
  selector: 'app-composer-tab',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './composer-tab.component.html',
  styleUrl: './composer-tab.component.css'
})
export class ComposerTabComponent implements OnInit, OnDestroy {
  @Input() dryRunMode = true;
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() openSettings = new EventEmitter<void>();
  @ViewChild('bodyTextarea') bodyTextareaRef?: ElementRef<HTMLTextAreaElement>;

  savedTemplates: SavedEmailTemplate[] = [];
  selectedTemplateId: number | null = null;
  templateName = 'Primary Outreach';
  creatingNew = false;

  template: EmailTemplateConfig = {
    subjectTemplate: '',
    bodyTemplate: '',
    targetRole: '',
    yearsExperience: '',
    senderName: '',
    senderPhone: '',
    senderEmail: '',
    attachResume: true,
    autoRoleFromContact: true
  };
  private savedSnapshot = '';

  resumeInfo: ResumeInfoResponse | null = null;
  preview: PreviewResponse | null = null;

  sampleFirstName = 'Hiring Manager';
  sampleCompanyName = 'Example Corp';
  sampleJobCategory = 'AI Engineer';
  testRecipientEmail = '';

  saving = false;
  sendingTest = false;
  uploadingResume = false;

  readonly placeholders = [
    '{{name}}',
    '{{company}}',
    '{{companyPhrase}}',
    '{{role}}',
    '{{experience}}',
    '{{senderName}}',
    '{{senderPhone}}',
    '{{senderEmail}}'
  ];

  private readonly previewTrigger$ = new Subject<void>();
  private previewSub?: Subscription;

  constructor(private api: EmailApiService, private auth: AuthService) {}

  ngOnInit(): void {
    const user = this.auth.currentUser;
    if (user?.smtpUsername?.includes('@')) {
      this.testRecipientEmail = user.smtpUsername;
    } else if (user?.username?.includes('@')) {
      this.testRecipientEmail = user.username;
    }

    this.previewSub = this.previewTrigger$.pipe(
      debounceTime(250),
      switchMap(() =>
        this.api.previewTemplate({
          firstName: this.sampleFirstName,
          companyName: this.sampleCompanyName,
          email: 'recruiter@example.com',
          subjectTemplate: this.template.subjectTemplate,
          bodyTemplate: this.template.bodyTemplate,
          targetRole: this.template.targetRole,
          yearsExperience: this.template.yearsExperience,
          senderName: this.template.senderName,
          senderPhone: this.template.senderPhone,
          senderEmail: this.template.senderEmail,
          sampleJobCategory: this.sampleJobCategory,
          autoRoleFromContact: this.template.autoRoleFromContact !== false
        }).pipe(catchError(() => of(null)))
      )
    ).subscribe((res) => {
      if (res) {
        this.preview = res;
      }
    });

    this.loadSavedTemplates();
    this.loadResumeInfo();
  }

  ngOnDestroy(): void {
    this.previewSub?.unsubscribe();
  }

  get hasUnsavedChanges(): boolean {
    return this.savedSnapshot !== '' && this.snapshotOf(this.template, this.templateName) !== this.savedSnapshot;
  }

  get activeSavedTemplate(): SavedEmailTemplate | undefined {
    return this.savedTemplates.find((t) => t.id === this.selectedTemplateId);
  }

  isDefault(t: SavedEmailTemplate): boolean {
    return !!(t.default || t.isDefault);
  }

  loadSavedTemplates(selectId?: number): void {
    this.api.getSavedTemplates().subscribe({
      next: (list) => {
        this.savedTemplates = list;
        const target = (selectId ? list.find((t) => t.id === selectId) : undefined)
          || list.find((t) => this.isDefault(t))
          || list[0];
        if (target) {
          this.applySavedTemplate(target);
        }
      },
      error: () => this.loadTemplateFallback()
    });
  }

  private loadTemplateFallback(): void {
    this.api.getTemplate().subscribe({
      next: (cfg) => {
        this.template = cfg;
        this.savedSnapshot = this.snapshotOf(cfg, this.templateName);
        this.refreshPreview();
      },
      error: () => this.notify.emit({ success: false, message: 'Failed to load email template.' })
    });
  }

  selectTemplate(tpl: SavedEmailTemplate): void {
    if (this.hasUnsavedChanges && !confirm('Discard unsaved edits to the current template?')) {
      return;
    }
    this.creatingNew = false;
    this.applySavedTemplate(tpl);
  }

  startNewTemplate(): void {
    if (this.hasUnsavedChanges && !confirm('Discard unsaved edits before creating a new template?')) {
      return;
    }
    this.creatingNew = true;
    this.selectedTemplateId = null;
    this.templateName = 'New Template';
    this.template = {
      ...this.template,
      subjectTemplate: 'Application for {{role}} Position - {{senderName}}',
      bodyTemplate: this.template.bodyTemplate
    };
    this.savedSnapshot = this.snapshotOf(this.template, this.templateName);
    this.refreshPreview();
  }

  private applySavedTemplate(tpl: SavedEmailTemplate): void {
    this.selectedTemplateId = tpl.id ?? null;
    this.templateName = tpl.templateName;
    this.template = {
      subjectTemplate: tpl.subjectTemplate,
      bodyTemplate: tpl.bodyTemplate,
      targetRole: tpl.targetRole || '',
      yearsExperience: tpl.yearsExperience || '',
      senderName: tpl.senderName || '',
      senderPhone: tpl.senderPhone || '',
      senderEmail: tpl.senderEmail || '',
      attachResume: tpl.attachResume,
      autoRoleFromContact: tpl.autoRoleFromContact !== false
    };
    this.savedSnapshot = this.snapshotOf(this.template, this.templateName);
    if (!this.testRecipientEmail && tpl.senderEmail?.includes('@')) {
      this.testRecipientEmail = tpl.senderEmail;
    }
    this.refreshPreview();
  }

  setAsDefault(): void {
    if (!this.selectedTemplateId) return;
    this.api.setDefaultSavedTemplate(this.selectedTemplateId).subscribe({
      next: () => {
        this.loadSavedTemplates(this.selectedTemplateId || undefined);
        this.notify.emit({ success: true, message: `"${this.templateName}" is now your default template.` });
      },
      error: (err) => this.notify.emit({ success: false, message: err?.error?.message || 'Could not update default template.' })
    });
  }

  deleteActiveTemplate(): void {
    if (!this.selectedTemplateId) return;
    if (this.savedTemplates.length <= 1) {
      this.notify.emit({ success: false, message: 'Keep at least one template.' });
      return;
    }
    if (!confirm(`Delete template "${this.templateName}"?`)) {
      return;
    }
    this.api.deleteSavedTemplate(this.selectedTemplateId).subscribe({
      next: (res) => {
        this.notify.emit({ success: res.success, message: res.message });
        this.loadSavedTemplates();
      },
      error: (err) => this.notify.emit({ success: false, message: err?.error?.message || 'Delete failed.' })
    });
  }

  loadResumeInfo(): void {
    this.api.getResumeInfo().subscribe({
      next: (info) => (this.resumeInfo = info),
      error: () => this.notify.emit({ success: false, message: 'Failed to load resume details.' })
    });
  }

  refreshPreview(): void {
    this.previewTrigger$.next();
  }

  insertPlaceholder(token: string): void {
    const el = this.bodyTextareaRef?.nativeElement;
    const current = this.template.bodyTemplate || '';
    if (el && typeof el.selectionStart === 'number' && typeof el.selectionEnd === 'number') {
      const start = el.selectionStart;
      const end = el.selectionEnd;
      this.template.bodyTemplate = current.slice(0, start) + token + current.slice(end);
      setTimeout(() => {
        el.focus();
        const nextPos = start + token.length;
        el.setSelectionRange(nextPos, nextPos);
      });
    } else {
      this.template.bodyTemplate = current + token;
    }
    this.refreshPreview();
  }

  saveTemplate(): void {
    const cleanName = (this.templateName || '').trim() || 'Untitled Template';
    const payload: SavedEmailTemplate = {
      templateName: cleanName,
      subjectTemplate: this.template.subjectTemplate,
      bodyTemplate: this.template.bodyTemplate,
      targetRole: this.template.targetRole,
      yearsExperience: this.template.yearsExperience,
      senderName: this.template.senderName,
      senderPhone: this.template.senderPhone,
      senderEmail: this.template.senderEmail,
      attachResume: this.template.attachResume,
      autoRoleFromContact: this.template.autoRoleFromContact !== false
    };
    this.saving = true;
    const req$ = (!this.creatingNew && this.selectedTemplateId)
      ? this.api.updateSavedTemplate(this.selectedTemplateId, payload)
      : this.api.createSavedTemplate(payload);

    req$.subscribe({
      next: (saved) => {
        this.saving = false;
        this.creatingNew = false;
        this.loadSavedTemplates(saved.id);
        this.refreshPreview();
        this.notify.emit({ success: true, message: `Saved template "${saved.templateName}".` });
      },
      error: (err) => {
        this.saving = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to save template.' });
      }
    });
  }

  resetToDefault(): void {
    if (!confirm('Reset subject, body, and profile fields back to the default starter template?')) {
      return;
    }
    this.api.resetTemplate().subscribe({
      next: (cfg) => {
        this.template = cfg;
        this.refreshPreview();
        this.notify.emit({ success: true, message: 'Loaded default format. Click Save Template to persist.' });
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to reset template.' });
      }
    });
  }

  onResumeSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    this.uploadingResume = true;
    this.api.uploadResume(file).subscribe({
      next: (info) => {
        this.resumeInfo = info;
        this.uploadingResume = false;
        input.value = '';
        this.notify.emit({ success: true, message: `Resume uploaded: ${info.fileName}` });
      },
      error: (err) => {
        this.uploadingResume = false;
        input.value = '';
        this.notify.emit({ success: false, message: err?.error?.message || 'Resume upload failed.' });
      }
    });
  }

  sendTestEmail(): void {
    if (!this.testRecipientEmail.trim()) return;
    if (this.hasUnsavedChanges) {
      const proceed = confirm('You have unsaved template changes. Save template first so the test email matches your preview?');
      if (proceed) {
        this.saveTemplate();
        return;
      }
    }
    this.sendingTest = true;
    this.api.sendTestEmail(
      this.testRecipientEmail.trim(),
      this.sampleFirstName,
      this.sampleCompanyName
    ).subscribe({
      next: (res) => {
        this.sendingTest = false;
        this.notify.emit({ success: res.success, message: res.message });
      },
      error: (err) => {
        this.sendingTest = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to send test email.' });
      }
    });
  }

  formatBytes(bytes: number): string {
    if (!bytes) return '0 B';
    if (bytes < 1024) return `${bytes} B`;
    return `${(bytes / 1024).toFixed(1)} KB`;
  }

  private snapshotOf(cfg: EmailTemplateConfig, name: string): string {
    return JSON.stringify({
      name: name || '',
      subjectTemplate: cfg.subjectTemplate || '',
      bodyTemplate: cfg.bodyTemplate || '',
      targetRole: cfg.targetRole || '',
      yearsExperience: cfg.yearsExperience || '',
      senderName: cfg.senderName || '',
      senderPhone: cfg.senderPhone || '',
      senderEmail: cfg.senderEmail || '',
      attachResume: !!cfg.attachResume,
      autoRoleFromContact: cfg.autoRoleFromContact !== false
    });
  }
}
