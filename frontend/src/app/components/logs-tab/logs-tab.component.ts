import { Component, EventEmitter, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { EmailSendLog } from '../../models/email-system.models';
import { EmailApiService } from '../../services/email-api.service';
import { PaginationComponent, paginateList } from '../pagination/pagination.component';
import { downloadCsv } from '../../utils/csv-export';

@Component({
  selector: 'app-logs-tab',
  standalone: true,
  imports: [CommonModule, FormsModule, PaginationComponent],
  templateUrl: './logs-tab.component.html',
  styleUrl: './logs-tab.component.css'
})
export class LogsTabComponent implements OnInit {
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() dataChanged = new EventEmitter<void>();

  logs: EmailSendLog[] = [];
  selectedLog: EmailSendLog | null = null;
  loading = false;
  retryingId: number | null = null;

  searchQuery = '';
  statusFilter = '';
  currentPage = 1;
  pageSize = 50;

  constructor(private api: EmailApiService) {}

  ngOnInit(): void {
    this.loadLogs();
  }

  loadLogs(): void {
    this.loading = true;
    this.api.getLogs().subscribe({
      next: (list) => {
        this.logs = list;
        this.currentPage = paginateList(this.filteredLogs, this.currentPage, this.pageSize).page;
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.notify.emit({ success: false, message: 'Failed to load send logs.' });
      }
    });
  }

  get filteredLogs(): EmailSendLog[] {
    const q = this.searchQuery.trim().toLowerCase();
    return this.logs.filter((log) => {
      if (this.statusFilter && log.status !== this.statusFilter) {
        return false;
      }
      if (!q) return true;
      return (log.recipientEmail || '').toLowerCase().includes(q)
        || (log.recipientName || '').toLowerCase().includes(q)
        || (log.companyName || '').toLowerCase().includes(q)
        || (log.subject || '').toLowerCase().includes(q)
        || (log.status || '').toLowerCase().includes(q);
    });
  }

  get pagedLogs(): EmailSendLog[] {
    return paginateList(this.filteredLogs, this.currentPage, this.pageSize).items;
  }

  onFilterChange(): void {
    this.currentPage = 1;
  }

  retryLog(log: EmailSendLog): void {
    if (log.status !== 'FAILED' || this.retryingId !== null) {
      return;
    }
    this.retryingId = log.id;
    this.api.retryFailedLog(log.id).subscribe({
      next: (res) => {
        this.retryingId = null;
        this.notify.emit({ success: res.success, message: res.message });
        this.loadLogs();
        this.dataChanged.emit();
      },
      error: (err) => {
        this.retryingId = null;
        this.notify.emit({ success: false, message: err?.error?.message || 'Retry failed.' });
      }
    });
  }

  clearLogs(): void {
    if (!confirm('Clear all send history logs? This cannot be undone.')) {
      return;
    }
    this.api.clearLogs().subscribe({
      next: (res) => {
        this.logs = [];
        this.selectedLog = null;
        this.currentPage = 1;
        this.notify.emit({ success: res.success, message: res.message });
        this.dataChanged.emit();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to clear send logs.' });
      }
    });
  }

  exportCsv(): void {
    const rows = this.filteredLogs.map((l) => [
      l.sentAt,
      l.recipientEmail,
      l.recipientName,
      l.companyName,
      l.subject,
      l.attachmentName || '',
      l.status,
      l.errorMessage || ''
    ]);
    downloadCsv(
      `outreach-history-${new Date().toISOString().slice(0, 10)}.csv`,
      ['Sent At', 'Recipient Email', 'Name', 'Company', 'Subject', 'Attachment', 'Status', 'Error'],
      rows
    );
  }

  badgeClass(status: string): string {
    switch (status) {
      case 'SENT': return 'badge badge-sent';
      case 'SIMULATED': return 'badge badge-simulated';
      default: return 'badge badge-failed';
    }
  }
}
