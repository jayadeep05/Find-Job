import { Component, EventEmitter, OnDestroy, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { SharedPdfInfo } from '../../models/email-system.models';
import { EmailApiService } from '../../services/email-api.service';

@Component({
  selector: 'app-admin-pdfs-tab',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './admin-pdfs-tab.component.html',
  styleUrl: './admin-pdfs-tab.component.css'
})
export class AdminPdfsTabComponent implements OnInit, OnDestroy {
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() goToContacts = new EventEmitter<void>();

  pdfs: SharedPdfInfo[] = [];
  loading = false;
  uploading = false;
  deletingName: string | null = null;
  dragOver = false;
  private pollTimer?: ReturnType<typeof setInterval>;

  constructor(private api: EmailApiService) {}

  ngOnInit(): void {
    this.loadPdfs();
  }

  ngOnDestroy(): void {
    if (this.pollTimer) clearInterval(this.pollTimer);
  }

  loadPdfs(silent = false): void {
    if (!silent) this.loading = true;
    this.api.getSharedPdfs().subscribe({
      next: (list) => {
        this.pdfs = list;
        this.loading = false;
        const anyPending = list.some((p) => p.scanStatus === 'SCANNING' || p.scanStatus === 'PENDING');
        if (anyPending && !this.pollTimer) {
          this.pollTimer = setInterval(() => this.loadPdfs(true), 5000);
        } else if (!anyPending && this.pollTimer) {
          clearInterval(this.pollTimer);
          this.pollTimer = undefined;
        }
      },
      error: (err) => {
        this.loading = false;
        if (!silent) {
          this.notify.emit({ success: false, message: err?.error?.message || 'Failed to load admin PDF library.' });
        }
      }
    });
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    input.value = '';
    this.uploadFile(file);
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.dragOver = true;
  }

  onDragLeave(): void {
    this.dragOver = false;
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragOver = false;
    const file = event.dataTransfer?.files?.[0];
    if (!file) return;
    this.uploadFile(file);
  }

  private uploadFile(file: File): void {
    if (!file.name.toLowerCase().endsWith('.pdf')) {
      this.notify.emit({ success: false, message: 'Only .pdf files are supported.' });
      return;
    }
    this.uploading = true;
    this.api.uploadSharedPdf(file).subscribe({
      next: (info) => {
        this.uploading = false;
        this.loadPdfs();
        this.notify.emit({
          success: true,
          message: `Uploaded "${info.fileName}". All users can now extract contacts from it in Contacts.`
        });
      },
      error: (err) => {
        this.uploading = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Upload failed.' });
      }
    });
  }

  deletePdf(pdf: SharedPdfInfo): void {
    if (!confirm(`Delete "${pdf.fileName}" from the shared Admin PDF Library? Users will no longer be able to extract from it.`)) {
      return;
    }
    this.deletingName = pdf.fileName;
    this.api.deleteSharedPdf(pdf.fileName).subscribe({
      next: (res) => {
        this.deletingName = null;
        this.loadPdfs();
        this.notify.emit({ success: res.success, message: res.message });
      },
      error: (err) => {
        this.deletingName = null;
        this.notify.emit({ success: false, message: err?.error?.message || 'Delete failed.' });
      }
    });
  }

  get totalSizeLabel(): string {
    const total = this.pdfs.reduce((sum, p) => sum + (p.sizeBytes || 0), 0);
    return this.formatSize(total);
  }

  formatSize(bytes: number): string {
    if (!bytes || bytes < 1024) return `${bytes || 0} B`;
    if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }
}
