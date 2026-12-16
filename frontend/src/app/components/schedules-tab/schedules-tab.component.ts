import { Component, EventEmitter, Input, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
  MailSchedule,
  ScheduleRequestPayload,
  ScheduleTargetMode,
  ScheduleType
} from '../../models/email-system.models';
import { EmailApiService } from '../../services/email-api.service';
import { PaginationComponent, paginateList } from '../pagination/pagination.component';

@Component({
  selector: 'app-schedules-tab',
  standalone: true,
  imports: [CommonModule, FormsModule, PaginationComponent],
  templateUrl: './schedules-tab.component.html',
  styleUrl: './schedules-tab.component.css'
})
export class SchedulesTabComponent implements OnInit {
  @Input() dryRunMode = true;
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() dataChanged = new EventEmitter<void>();
  @Output() batchStarted = new EventEmitter<void>();

  schedules: MailSchedule[] = [];
  loading = false;
  saving = false;
  editingId: number | null = null;
  editingSelectedIds: number[] = [];

  currentPage = 1;
  pageSize = 25;

  readonly commonTimezones = [
    'Asia/Kolkata',
    'UTC',
    'Asia/Dubai',
    'Asia/Singapore',
    'Europe/London',
    'America/New_York',
    'America/Chicago',
    'America/Los_Angeles'
  ];

  scheduleName = '';
  targetMode: ScheduleTargetMode = 'ALL_PENDING';
  locationFilter = '';
  jobCategoryFilter = '';
  datewiseimportFilter = '';
  maxCount = 50;
  delaySeconds = 3;
  scheduleType: ScheduleType = 'DAILY';
  oneTimeLocal = this.defaultDateTimeLocal();
  timeOfDay = '09:30';
  cronExpression = '0 30 9 * * MON-FRI';
  zoneId = 'Asia/Kolkata';
  dryRunChoice: 'INHERIT' | 'DRY_RUN' | 'LIVE' = 'INHERIT';
  enabled = true;

  readonly weekDays = [
    { key: 'MON', label: 'Mon', checked: true },
    { key: 'TUE', label: 'Tue', checked: true },
    { key: 'WED', label: 'Wed', checked: true },
    { key: 'THU', label: 'Thu', checked: true },
    { key: 'FRI', label: 'Fri', checked: true },
    { key: 'SAT', label: 'Sat', checked: false },
    { key: 'SUN', label: 'Sun', checked: false }
  ];

  constructor(private api: EmailApiService) {}

  ngOnInit(): void {
    this.loadSchedules();
  }

  loadSchedules(): void {
    this.loading = true;
    this.api.getSchedules().subscribe({
      next: (list) => {
        this.schedules = list;
        this.currentPage = paginateList(list, this.currentPage, this.pageSize).page;
        this.loading = false;
      },
      error: (err) => {
        this.loading = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to load mail schedules.' });
      }
    });
  }

  get pagedSchedules(): MailSchedule[] {
    return paginateList(this.schedules, this.currentPage, this.pageSize).items;
  }

  saveSchedule(): void {
    if (!this.scheduleName.trim()) {
      this.notify.emit({ success: false, message: 'Schedule name is required.' });
      return;
    }

    const selectedDays = this.weekDays.filter((d) => d.checked).map((d) => d.key);
    if (this.scheduleType === 'WEEKLY' && selectedDays.length === 0) {
      this.notify.emit({ success: false, message: 'Please select at least one day of the week.' });
      return;
    }

    let scheduledAtIso: string | null = null;
    if (this.scheduleType === 'ONE_TIME') {
      if (!this.oneTimeLocal) {
        this.notify.emit({ success: false, message: 'Please pick a date and time for a one-time schedule.' });
        return;
      }
      const parsed = new Date(this.oneTimeLocal);
      if (isNaN(parsed.getTime())) {
        this.notify.emit({ success: false, message: 'Invalid date & time value.' });
        return;
      }
      if (this.enabled && parsed.getTime() < Date.now() - 60_000) {
        this.notify.emit({ success: false, message: 'Scheduled date & time must be in the future.' });
        return;
      }
      scheduledAtIso = parsed.toISOString();
    }

    const safeMaxCount = Math.max(1, Math.min(500, Math.round(Number(this.maxCount) || 50)));
    const safeDelaySec = Math.max(1, Math.min(60, Math.round(Number(this.delaySeconds) || 3)));

    const dryRunOverride = this.dryRunChoice === 'INHERIT'
      ? null
      : this.dryRunChoice === 'DRY_RUN';

    const payload: ScheduleRequestPayload = {
      scheduleName: this.scheduleName.trim(),
      targetMode: this.targetMode,
      locationFilter: this.locationFilter.trim(),
      jobCategoryFilter: this.jobCategoryFilter.trim(),
      datewiseimportFilter: this.datewiseimportFilter ? this.datewiseimportFilter : null,
      selectedRecruiterIds: this.targetMode === 'SELECTED_IDS' ? this.editingSelectedIds : [],
      maxCount: safeMaxCount,
      delayMs: safeDelaySec * 1000,
      scheduleType: this.scheduleType,
      scheduledAt: scheduledAtIso,
      timeOfDay: this.timeOfDay,
      daysOfWeek: selectedDays.join(',') || 'MON,TUE,WED,THU,FRI',
      cronExpression: this.cronExpression.trim(),
      zoneId: this.zoneId.trim() || 'Asia/Kolkata',
      dryRunOverride,
      enabled: this.enabled
    };

    this.saving = true;
    const req$ = this.editingId
      ? this.api.updateSchedule(this.editingId, payload)
      : this.api.createSchedule(payload);

    req$.subscribe({
      next: (saved) => {
        this.saving = false;
        this.notify.emit({
          success: true,
          message: this.editingId
            ? `Updated schedule "${saved.scheduleName}".`
            : `Scheduled "${saved.scheduleName}".`
        });
        this.resetForm();
        this.loadSchedules();
      },
      error: (err) => {
        this.saving = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Could not save schedule.' });
      }
    });
  }

  startEdit(s: MailSchedule): void {
    this.editingId = s.id;
    this.editingSelectedIds = s.selectedRecruiterIds ? [...s.selectedRecruiterIds] : [];
    this.scheduleName = s.scheduleName;
    this.targetMode = s.targetMode;
    this.locationFilter = s.locationFilter || '';
    this.jobCategoryFilter = s.jobCategoryFilter || '';
    this.datewiseimportFilter = s.datewiseimportFilter || '';
    this.maxCount = s.maxCount || 50;
    this.delaySeconds = Math.max(1, Math.round((s.delayMs || 3000) / 1000));
    this.scheduleType = s.scheduleType;
    this.timeOfDay = s.timeOfDay || '09:30';
    this.cronExpression = s.cronExpression || '0 30 9 * * MON-FRI';
    this.zoneId = s.zoneId || 'Asia/Kolkata';
    this.enabled = s.enabled;
    this.dryRunChoice = s.dryRunOverride === null || s.dryRunOverride === undefined
      ? 'INHERIT'
      : (s.dryRunOverride ? 'DRY_RUN' : 'LIVE');
    if (s.scheduledAt) {
      this.oneTimeLocal = this.toLocalDateTimeInput(s.scheduledAt);
    }
    const daySet = new Set(
      (s.daysOfWeek || '')
        .split(/[\s,]+/)
        .map((d) => d.trim().toUpperCase().slice(0, 3))
        .filter(Boolean)
    );
    this.weekDays.forEach((d) => (d.checked = daySet.has(d.key)));
  }

  resetForm(): void {
    this.editingId = null;
    this.editingSelectedIds = [];
    this.scheduleName = '';
    this.targetMode = 'ALL_PENDING';
    this.locationFilter = '';
    this.jobCategoryFilter = '';
    this.datewiseimportFilter = '';
    this.maxCount = 50;
    this.delaySeconds = 3;
    this.scheduleType = 'DAILY';
    this.oneTimeLocal = this.defaultDateTimeLocal();
    this.timeOfDay = '09:30';
    this.cronExpression = '0 30 9 * * MON-FRI';
    this.zoneId = 'Asia/Kolkata';
    this.dryRunChoice = 'INHERIT';
    this.enabled = true;
    this.weekDays.forEach((d) => (d.checked = !['SAT', 'SUN'].includes(d.key)));
  }

  toggleEnabled(s: MailSchedule): void {
    this.api.toggleSchedule(s.id, !s.enabled).subscribe({
      next: (updated) => {
        this.notify.emit({
          success: true,
          message: `${updated.scheduleName}: ${updated.enabled ? 'Activated' : 'Paused'}.`
        });
        this.loadSchedules();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to update schedule.' });
      }
    });
  }

  runNow(s: MailSchedule): void {
    this.api.runScheduleNow(s.id).subscribe({
      next: (res) => {
        this.notify.emit(res);
        if (res.success) {
          this.batchStarted.emit();
        }
        this.loadSchedules();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Could not trigger schedule.' });
      }
    });
  }

  deleteSchedule(s: MailSchedule): void {
    this.api.deleteSchedule(s.id).subscribe({
      next: (res) => {
        this.notify.emit(res);
        if (this.editingId === s.id) this.resetForm();
        this.loadSchedules();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Delete failed.' });
      }
    });
  }

  readonly cronPresets = [
    { label: 'Weekdays 9:30 AM', expr: '0 30 9 * * MON-FRI' },
    { label: 'Daily 10:00 AM', expr: '0 0 10 * * *' },
    { label: 'Mon & Thu 9:00 AM', expr: '0 0 9 * * MON,THU' },
    { label: 'Tue–Fri 11:00 AM', expr: '0 0 11 * * TUE-FRI' }
  ];

  applyCronPreset(expr: string): void {
    this.scheduleType = 'CRON';
    this.cronExpression = expr;
  }

  get formScheduleSummary(): string {
    return this.describeSchedule({
      scheduleType: this.scheduleType,
      scheduledAt: this.oneTimeLocal,
      timeOfDay: this.timeOfDay,
      daysOfWeek: this.weekDays.filter((d) => d.checked).map((d) => d.key).join(','),
      cronExpression: this.cronExpression,
      zoneId: this.zoneId
    });
  }

  describeSchedule(s: {
    scheduleType: ScheduleType;
    scheduledAt?: string;
    timeOfDay?: string;
    daysOfWeek?: string;
    cronExpression?: string;
    zoneId?: string;
  }): string {
    const tz = this.shortZone(s.zoneId);
    if (s.scheduleType === 'ONE_TIME') {
      if (!s.scheduledAt) return 'One-time run';
      return `Once on ${new Date(s.scheduledAt).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })}`;
    }
    const timeLabel = this.formatTime12h(s.timeOfDay || '09:30');
    if (s.scheduleType === 'DAILY') {
      return `Every day at ${timeLabel} ${tz}`;
    }
    if (s.scheduleType === 'WEEKLY') {
      const days = this.formatDaysLabel(s.daysOfWeek || '');
      return `${days} at ${timeLabel} ${tz}`;
    }
    return `${this.describeCron(s.cronExpression || '')} ${tz}`.trim();
  }

  private describeCron(expr: string): string {
    const clean = expr.trim().toUpperCase();
    if (clean === '0 30 9 * * MON-FRI') return 'Every weekday at 9:30 AM';
    if (clean === '0 0 10 * * *') return 'Every day at 10:00 AM';
    if (clean === '0 0 9 * * MON,THU') return 'Mon & Thu at 9:00 AM';
    if (clean === '0 0 11 * * TUE-FRI') return 'Tue–Fri at 11:00 AM';
    const parts = clean.split(/\s+/);
    if (parts.length === 6 && /^\d+$/.test(parts[1]) && /^\d+$/.test(parts[2])) {
      const t = this.formatTime12h(`${parts[2].padStart(2, '0')}:${parts[1].padStart(2, '0')}`);
      if (parts[5] === '*' || parts[5] === '?') return `Every day at ${t}`;
      if (parts[5] === 'MON-FRI') return `Every weekday at ${t}`;
      return `${parts[5]} at ${t}`;
    }
    return clean || 'Custom cron';
  }

  private formatDaysLabel(raw: string): string {
    const list = raw.split(/[\s,]+/).map((d) => d.trim().toUpperCase().slice(0, 3)).filter(Boolean);
    if (list.length === 7) return 'Every day';
    const joined = list.join(',');
    if (joined === 'MON,TUE,WED,THU,FRI') return 'Every weekday';
    if (joined === 'SAT,SUN') return 'Every weekend';
    const map: Record<string, string> = {
      MON: 'Mon', TUE: 'Tue', WED: 'Wed', THU: 'Thu', FRI: 'Fri', SAT: 'Sat', SUN: 'Sun'
    };
    return list.map((d) => map[d] || d).join(', ') || 'Weekly';
  }

  private formatTime12h(hhmm: string): string {
    const [hStr, mStr] = (hhmm || '09:30').split(':');
    const h = Number(hStr);
    const m = Number(mStr);
    if (isNaN(h) || isNaN(m)) return hhmm;
    const suffix = h >= 12 ? 'PM' : 'AM';
    const h12 = h % 12 === 0 ? 12 : h % 12;
    return `${h12}:${String(m).padStart(2, '0')} ${suffix}`;
  }

  private shortZone(zoneId?: string): string {
    if (!zoneId) return '';
    if (zoneId === 'Asia/Kolkata') return 'IST';
    if (zoneId === 'UTC') return 'UTC';
    if (zoneId === 'Europe/London') return 'UK';
    if (zoneId === 'America/New_York') return 'ET';
    if (zoneId === 'America/Chicago') return 'CT';
    if (zoneId === 'America/Los_Angeles') return 'PT';
    return zoneId;
  }

  statusBadge(status: string): string {
    switch (status) {
      case 'ACTIVE': return 'badge badge-sent';
      case 'COMPLETED': return 'badge badge-simulated';
      case 'FAILED': return 'badge badge-failed';
      case 'RUNNING': return 'badge badge-pending';
      default: return 'badge badge-skipped';
    }
  }

  private defaultDateTimeLocal(): string {
    const d = new Date(Date.now() + 15 * 60 * 1000);
    return this.toLocalDateTimeInput(d.toISOString());
  }

  private toLocalDateTimeInput(iso: string): string {
    const d = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }
}
