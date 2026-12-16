import { Component, EventEmitter, HostListener, Input, OnDestroy, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subject, Subscription } from 'rxjs';
import { debounceTime, distinctUntilChanged } from 'rxjs/operators';
import {
  BatchProgressResponse,
  ContactStatus,
  DashboardStats,
  PdfExtractMode,
  PdfImportResponse,
  PdfPreviewItem,
  PdfPreviewResponse,
  PreviewResponse,
  RecruiterContact,
  ResumeInfoResponse,
  SavedEmailTemplate,
  SharedPdfInfo
} from '../../models/email-system.models';
import { AuthService } from '../../services/auth.service';
import { EmailApiService } from '../../services/email-api.service';
import { PaginationComponent, paginateList } from '../pagination/pagination.component';
import { downloadCsv } from '../../utils/csv-export';

const GENERIC_PREFIX_RE = /^(hr|info|careers?|jobs?|recruitment|recruiter|hiring|resume|talent|admin|support|team|contact|hello|office)([._\-+].*)?@/i;

@Component({
  selector: 'app-recruiters-tab',
  standalone: true,
  imports: [CommonModule, FormsModule, PaginationComponent],
  templateUrl: './recruiters-tab.component.html',
  styleUrl: './recruiters-tab.component.css'
})
export class RecruitersTabComponent implements OnInit, OnDestroy {
  @Input() progress: BatchProgressResponse | null = null;
  @Input() dryRunMode = true;
  @Output() notify = new EventEmitter<{ success: boolean; message: string }>();
  @Output() dataChanged = new EventEmitter<void>();
  @Output() batchStarted = new EventEmitter<void>();

  recruiters: RecruiterContact[] = [];
  loading = false;
  stats: DashboardStats | null = null;
  resumeInfo: ResumeInfoResponse | null = null;
  savedTemplates: SavedEmailTemplate[] = [];
  selectedSendTemplateId: number | null = null;
  samplePreview: PreviewResponse | null = null;
  loadingSamplePreview = false;

  // Add Contacts Drawer
  addDrawerOpen = false;
  addDrawerTab: 'PDF' | 'PASTE' | 'FILE' = 'PDF';

  // Edit Contact Drawer
  editDrawerOpen = false;
  editingContact: RecruiterContact | null = null;
  editEmail = '';
  editFirstName = '';
  editCompanyName = '';
  editLocation = '';
  editJobCategory = '';
  editExperience = '';
  editDatewiseimport = '';
  editStatus: ContactStatus = 'PENDING';
  savingEdit = false;

  // Bulk Paste / File
  rawBulkText = '';
  importing = false;

  // Daily Job PDF & Shared Admin Library (read-only list here; Admin uploads via sidebar Admin PDFs page)
  sharedPdfs: SharedPdfInfo[] = [];
  private sharedPollTimer?: ReturnType<typeof setInterval>;
  pdfFolderFiles: string[] = [];
  selectedFolderPdf = '';
  pdfMode: PdfExtractMode = 'AUTO_DETECT';
  pdfImporting = false;
  lastPdfSummary: PdfImportResponse | null = null;

  pdfPreviewOpen = false;
  pdfPreview: PdfPreviewResponse | null = null;
  pdfPreviewSelectedEmails = new Set<string>();
  pdfPreviewSearch = '';
  pdfPreviewRoleFilter = '';
  pdfPreviewLocationFilter = '';
  pdfPreviewExpFilter = '';
  pdfPreviewExpExact: number | null = null;
  pdfPreviewStateFilter: '' | 'NEW' | 'REPAIRED' | 'TYPO' | 'DUPLICATE' | 'BLOCKED' = '';
  pdfHideDuplicates = true;
  pdfPreviewPage = 1;
  pdfPreviewPageSize = 50;
  pdfConfirming = false;

  // Filters & live debounced search
  filterStatus: ContactStatus | '' = '';
  filterLocation = '';
  filterExperience = '';
  filterDate = '';
  filterFollowUpDue = false;
  searchQuery = '';
  private readonly searchSubject = new Subject<string>();
  private searchSub?: Subscription;

  selectedIds = new Set<number>();

  batchLimit: number | null = 50;
  delaySeconds = 3;

  currentPage = 1;
  pageSize = 50;

  sendConfirmOpen = false;
  loadingSendPreview = false;
  sendConfirmTitle = '';
  popupRecipients: RecruiterContact[] = [];
  popupCheckedIds = new Set<number>();
  popupSearchQuery = '';
  popupPage = 1;
  popupPageSize = 25;

  blockedDomainsCsv = '';

  constructor(private api: EmailApiService, public auth: AuthService) {}

  ngOnInit(): void {
    this.searchSub = this.searchSubject
      .pipe(debounceTime(250), distinctUntilChanged())
      .subscribe(() => this.loadRecruiters(true));

    this.loadRecruiters();
    this.loadSharedPdfs();
    this.loadPdfFolderFiles();
    this.loadBlockedDomains();
    this.loadSupportMeta();
  }

  ngOnDestroy(): void {
    this.searchSub?.unsubscribe();
    if (this.sharedPollTimer) clearInterval(this.sharedPollTimer);
  }

  private loadSupportMeta(): void {
    this.api.getStats().subscribe({ next: (s) => (this.stats = s), error: () => {} });
    this.api.getResumeInfo().subscribe({ next: (r) => (this.resumeInfo = r), error: () => {} });
    this.api.getSavedTemplates().subscribe({
      next: (list) => {
        this.savedTemplates = list;
        const def = list.find((t) => t.default || t.isDefault) || list[0];
        this.selectedSendTemplateId = def?.id ?? null;
      },
      error: () => {}
    });
  }

  onSearchInput(value: string): void {
    this.searchQuery = value;
    this.searchSubject.next(value);
  }

  openAddDrawer(tab: 'PDF' | 'PASTE' | 'FILE' = 'PDF'): void {
    this.addDrawerTab = tab;
    this.addDrawerOpen = true;
    if (tab === 'PDF') {
      this.loadSharedPdfs();
    }
  }

  closeAddDrawer(): void {
    this.addDrawerOpen = false;
  }

  loadBlockedDomains(): void {
    this.api.getSmtpSettings().subscribe({
      next: (s) => (this.blockedDomainsCsv = s.blockedDomains || ''),
      error: () => {}
    });
  }

  loadSharedPdfs(): void {
    this.api.getSharedPdfs().subscribe({
      next: (files) => {
        this.sharedPdfs = files;
        const anyScanning = files.some((p) => p.scanStatus === 'SCANNING' || p.scanStatus === 'PENDING');
        if (anyScanning && !this.sharedPollTimer) {
          this.sharedPollTimer = setInterval(() => this.loadSharedPdfs(), 5000);
        } else if (!anyScanning && this.sharedPollTimer) {
          clearInterval(this.sharedPollTimer);
          this.sharedPollTimer = undefined;
        }
      },
      error: () => {}
    });
  }

  onPreviewSharedPdf(fileName: string): void {
    this.pdfImporting = true;
    this.api.previewSharedPdf(fileName, this.pdfMode, []).subscribe({
      next: (res) => {
        this.pdfImporting = false;
        this.addDrawerOpen = false;
        this.openPdfPreviewModal(res);
      },
      error: (err) => {
        this.pdfImporting = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to extract from shared PDF.' });
      }
    });
  }

  formatFileSize(bytes: number): string {
    if (!bytes || bytes < 1024) return `${bytes || 0} B`;
    if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  loadPdfFolderFiles(): void {
    this.api.getPdfFolderFiles().subscribe({
      next: (files) => {
        this.pdfFolderFiles = files;
        if (files.length > 0 && !this.selectedFolderPdf) {
          this.selectedFolderPdf = files[0];
        }
      },
      error: () => {}
    });
  }

  onDailyPdfSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    this.pdfImporting = true;
    this.api.previewDailyPdf(file, [], this.pdfMode).subscribe({
      next: (res) => {
        this.pdfImporting = false;
        input.value = '';
        this.loadPdfFolderFiles();
        this.addDrawerOpen = false;
        this.openPdfPreviewModal(res);
      },
      error: (err) => {
        this.pdfImporting = false;
        input.value = '';
        this.notify.emit({ success: false, message: err?.error?.message || 'PDF extraction failed.' });
      }
    });
  }

  onImportFolderPdf(): void {
    if (!this.selectedFolderPdf) return;
    this.pdfImporting = true;
    this.api.previewPdfFromFolder(this.selectedFolderPdf, [], this.pdfMode).subscribe({
      next: (res) => {
        this.pdfImporting = false;
        this.addDrawerOpen = false;
        this.openPdfPreviewModal(res);
      },
      error: (err) => {
        this.pdfImporting = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Folder PDF preview failed.' });
      }
    });
  }

  openPdfPreviewModal(res: PdfPreviewResponse): void {
    this.pdfPreview = res;
    this.pdfPreviewSearch = '';
    this.pdfPreviewRoleFilter = '';
    this.pdfPreviewLocationFilter = '';
    this.pdfPreviewExpFilter = '';
    this.pdfPreviewExpExact = null;
    this.pdfPreviewStateFilter = '';
    this.pdfHideDuplicates = res.duplicateCount > 0 && res.newCount > 0;
    this.pdfPreviewPage = 1;
    this.pdfPreviewSelectedEmails = new Set(
      res.items.filter((i) => i.state === 'NEW').map((i) => i.email.toLowerCase())
    );
    this.pdfPreviewOpen = true;
  }

  closePdfPreviewModal(): void {
    this.pdfPreviewOpen = false;
    this.pdfPreviewSearch = '';
    this.pdfPreviewRoleFilter = '';
    this.pdfPreviewLocationFilter = '';
    this.pdfPreviewExpFilter = '';
    this.pdfPreviewExpExact = null;
  }

  get hasSavedProfile(): boolean {
    const u = this.auth.currentUser;
    return !!(u?.targetRoles?.trim() || u?.preferredLocations?.trim() || (u?.yearsExperience !== null && u?.yearsExperience !== undefined));
  }

  applyMyProfileFilter(): void {
    const u = this.auth.currentUser;
    if (!u || !this.pdfPreview) return;
    const roleTerms = (u.targetRoles || '').split(/[,;|]+/).map((s) => s.trim().toLowerCase()).filter(Boolean);
    const locTerms = (u.preferredLocations || '').split(/[,;|]+/).map((s) => s.trim().toLowerCase()).filter(Boolean);
    const yrs = u.yearsExperience ?? null;

    this.pdfPreviewRoleFilter = '';
    this.pdfPreviewLocationFilter = '';
    this.pdfPreviewExpFilter = '';
    this.pdfPreviewExpExact = yrs !== null && yrs >= 0 ? yrs : null;

    const matched = this.pdfPreview.items.filter((item) => {
      if (item.state === 'BLOCKED') return false;
      if (this.pdfHideDuplicates && item.state === 'DUPLICATE') return false;
      if (roleTerms.length > 0) {
        const cats = (item.jobCategory || '').toLowerCase();
        if (!roleTerms.some((term) => cats.includes(term))) return false;
      }
      if (locTerms.length > 0) {
        const locs = (item.location || '').toLowerCase();
        if (!locTerms.some((term) => locs.includes(term))) return false;
      }
      if (yrs !== null && yrs >= 0 && !this.itemMatchesExperience(item, yrs, yrs, true)) {
        return false;
      }
      return true;
    });

    this.pdfPreviewSelectedEmails = new Set(matched.map((i) => i.email.toLowerCase()));
    this.pdfPreviewPage = 1;
    this.notify.emit({
      success: true,
      message: `Matched ${matched.length} email(s) to your saved profile (${u.targetRoles || 'any role'} · ${u.preferredLocations || 'any place'}${yrs !== null ? ' · ' + yrs + ' yrs' : ''}).`
    });
  }

  applyTypoFix(item: PdfPreviewItem): void {
    if (!item.suggestedEmail) return;
    const oldKey = item.email.toLowerCase();
    const nextEmail = item.suggestedEmail;
    item.originalEmail = item.email;
    item.email = nextEmail;
    item.repaired = true;
    item.suggestedEmail = null;
    if (this.pdfPreviewSelectedEmails.delete(oldKey)) {
      this.pdfPreviewSelectedEmails.add(nextEmail.toLowerCase());
    }
  }

  get pdfTypoCount(): number {
    return (this.pdfPreview?.items || []).filter((i) => !!i.suggestedEmail).length;
  }

  get pdfAvailableRoles(): { label: string; count: number }[] {
    if (!this.pdfPreview) return [];
    const counts = new Map<string, number>();
    for (const item of this.pdfPreview.items) {
      for (const token of (item.jobCategory || '').split(',')) {
        const clean = token.trim();
        if (clean) counts.set(clean, (counts.get(clean) || 0) + 1);
      }
    }
    return Array.from(counts.entries())
      .map(([label, count]) => ({ label, count }))
      .sort((a, b) => b.count - a.count || a.label.localeCompare(b.label));
  }

  get pdfAvailableLocations(): { label: string; count: number }[] {
    if (!this.pdfPreview) return [];
    const counts = new Map<string, number>();
    for (const item of this.pdfPreview.items) {
      for (const token of (item.location || '').split(',')) {
        const clean = token.trim();
        if (clean) counts.set(clean, (counts.get(clean) || 0) + 1);
      }
    }
    return Array.from(counts.entries())
      .map(([label, count]) => ({ label, count }))
      .sort((a, b) => b.count - a.count || a.label.localeCompare(b.label));
  }

  selectOnlyFilteredPdfNew(): void {
    this.pdfPreviewSelectedEmails = new Set(
      this.filteredPdfPreviewItems
        .filter((i) => i.state !== 'BLOCKED')
        .map((i) => i.email.toLowerCase())
    );
  }

  clearPdfPreviewSelection(): void {
    this.pdfPreviewSelectedEmails = new Set();
  }

  get filteredPdfPreviewItems(): PdfPreviewItem[] {
    if (!this.pdfPreview) return [];
    const q = this.pdfPreviewSearch.trim().toLowerCase();
    const roleFilter = this.pdfPreviewRoleFilter.trim().toLowerCase();
    const locFilter = this.pdfPreviewLocationFilter.trim().toLowerCase();
    const expFilter = this.pdfPreviewExpFilter;
    const exactYrs = this.pdfPreviewExpExact !== null && this.pdfPreviewExpExact !== undefined && String(this.pdfPreviewExpExact) !== ''
      ? Number(this.pdfPreviewExpExact)
      : null;

    return this.pdfPreview.items.filter((i) => {
      if (this.pdfHideDuplicates && this.pdfPreviewStateFilter !== 'DUPLICATE' && i.state === 'DUPLICATE') return false;
      if (this.pdfPreviewStateFilter === 'REPAIRED' && !i.repaired) return false;
      if (this.pdfPreviewStateFilter === 'TYPO' && !i.suggestedEmail) return false;
      if (this.pdfPreviewStateFilter && !['REPAIRED', 'TYPO'].includes(this.pdfPreviewStateFilter) && i.state !== this.pdfPreviewStateFilter) return false;
      if (roleFilter) {
        const roles = (i.jobCategory || '').split(',').map((t) => t.trim().toLowerCase());
        if (!roles.includes(roleFilter)) return false;
      }
      if (locFilter) {
        const locs = (i.location || '').split(',').map((t) => t.trim().toLowerCase());
        if (!locs.includes(locFilter)) return false;
      }
      if (exactYrs !== null && !isNaN(exactYrs)) {
        if (!this.itemMatchesExperience(i, exactYrs, exactYrs, true)) return false;
      } else if (expFilter) {
        if (expFilter === 'NONE') {
          if (i.experience && i.experience.trim()) return false;
        } else if (expFilter === '12+') {
          if (!this.itemMatchesExperience(i, 12, 40, false)) return false;
        } else {
          const [lo, hi] = expFilter.split('-').map(Number);
          if (!this.itemMatchesExperience(i, lo, hi, false)) return false;
        }
      }
      if (!q) return true;
      return i.email.toLowerCase().includes(q)
        || (i.firstName || '').toLowerCase().includes(q)
        || (i.companyName || '').toLowerCase().includes(q)
        || (i.location || '').toLowerCase().includes(q)
        || (i.jobCategory || '').toLowerCase().includes(q)
        || (i.experience || '').toLowerCase().includes(q);
    });
  }

  private itemMatchesExperience(item: PdfPreviewItem, qMin: number, qMax: number, exactYear: boolean): boolean {
    const raw = (item.experience || '').toLowerCase().trim();
    if (!raw) return false;
    if (raw.includes('fresher')) {
      return qMin <= 1 && qMax >= 0;
    }

    const segments: { lo: number; hi: number; isPlus?: boolean }[] = [];
    const rangeRegex = /(\d{1,2})\s*[-–—]\s*(\d{1,2})/g;
    let m: RegExpExecArray | null;
    while ((m = rangeRegex.exec(raw)) !== null) {
      const a = Number(m[1]);
      const b = Number(m[2]);
      segments.push({ lo: Math.min(a, b), hi: Math.max(a, b) });
    }
    const withoutRanges = raw.replace(/\d{1,2}\s*[-–—]\s*\d{1,2}/g, ' ');
    const plusRegex = /(\d{1,2})\s*\+/g;
    while ((m = plusRegex.exec(withoutRanges)) !== null) {
      const lo = Number(m[1]);
      segments.push({ lo, hi: 40, isPlus: true });
    }
    const withoutPlus = withoutRanges.replace(/\d{1,2}\s*\+/g, ' ');
    const singleRegex = /\b(\d{1,2})\b/g;
    while ((m = singleRegex.exec(withoutPlus)) !== null) {
      const v = Number(m[1]);
      segments.push({ lo: v, hi: v });
    }

    if (segments.length === 0) {
      if (item.expMinYears !== null && item.expMinYears !== undefined && item.expMaxYears !== null && item.expMaxYears !== undefined) {
        return exactYear
          ? item.expMinYears <= qMax && item.expMaxYears >= qMin
          : item.expMinYears >= qMin && item.expMaxYears <= qMax;
      }
      return false;
    }

    if (exactYear) {
      return segments.some((s) => s.lo <= qMax && s.hi >= qMin);
    }

    const overallMin = Math.min(...segments.map((s) => s.lo));
    const overallMax = Math.max(...segments.map((s) => s.hi));
    return overallMin >= qMin && overallMax <= qMax;
  }

  get pagedPdfPreviewItems(): PdfPreviewItem[] {
    return paginateList(this.filteredPdfPreviewItems, this.pdfPreviewPage, this.pdfPreviewPageSize).items;
  }

  get selectedPdfPreviewItems(): PdfPreviewItem[] {
    if (!this.pdfPreview) return [];
    return this.pdfPreview.items.filter(
      (i) => i.state !== 'BLOCKED' && this.pdfPreviewSelectedEmails.has(i.email.toLowerCase())
    );
  }

  get allFilteredPdfChecked(): boolean {
    const selectable = this.filteredPdfPreviewItems.filter((i) => i.state !== 'BLOCKED');
    return selectable.length > 0 && selectable.every((i) => this.pdfPreviewSelectedEmails.has(i.email.toLowerCase()));
  }

  togglePdfPreviewItem(item: PdfPreviewItem): void {
    if (item.state === 'BLOCKED') return;
    const key = item.email.toLowerCase();
    if (this.pdfPreviewSelectedEmails.has(key)) {
      this.pdfPreviewSelectedEmails.delete(key);
    } else {
      this.pdfPreviewSelectedEmails.add(key);
    }
  }

  toggleSelectAllFilteredPdf(checked: boolean): void {
    for (const item of this.filteredPdfPreviewItems) {
      if (item.state === 'BLOCKED') continue;
      const key = item.email.toLowerCase();
      if (checked) {
        this.pdfPreviewSelectedEmails.add(key);
      } else {
        this.pdfPreviewSelectedEmails.delete(key);
      }
    }
  }

  confirmPdfImportSelection(): void {
    if (!this.pdfPreview) return;
    const chosen = this.selectedPdfPreviewItems;
    if (chosen.length === 0) return;
    this.pdfConfirming = true;
    this.api.confirmPdfImport(this.pdfPreview.fileName, chosen).subscribe({
      next: (res) => {
        this.pdfConfirming = false;
        this.pdfPreviewOpen = false;
        this.lastPdfSummary = res;
        this.notify.emit({
          success: true,
          message: `Imported "${res.fileName}": ${res.newlyAdded} added, ${res.duplicatesSkipped} updated/duplicates, ${res.blockedSkipped} blocked.`
        });
        this.loadRecruiters();
        this.loadSharedPdfs();
        this.dataChanged.emit();
      },
      error: (err) => {
        this.pdfConfirming = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'PDF import confirmation failed.' });
      }
    });
  }

  refreshCompanies(): void {
    this.api.refreshCompanies().subscribe({
      next: (res) => {
        this.notify.emit({ success: res.success, message: res.message });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to refresh company names.' });
      }
    });
  }

  loadRecruiters(resetPage = false): void {
    if (resetPage) {
      this.currentPage = 1;
    }
    this.loading = true;
    this.api.getRecruiters(
      this.filterStatus,
      this.searchQuery,
      this.filterLocation,
      this.filterDate,
      this.filterExperience,
      this.filterFollowUpDue
    ).subscribe({
      next: (list) => {
        this.recruiters = list;
        this.currentPage = paginateList(list, this.currentPage, this.pageSize).page;
        const validIds = new Set(list.map((r) => r.id));
        this.selectedIds.forEach((id) => {
          if (!validIds.has(id)) this.selectedIds.delete(id);
        });
        this.loading = false;
      },
      error: (err) => {
        this.loading = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to load recruiters.' });
      }
    });
  }

  toggleFollowUpDue(): void {
    this.filterFollowUpDue = !this.filterFollowUpDue;
    if (this.filterFollowUpDue) {
      this.filterStatus = '';
    }
    this.loadRecruiters(true);
  }

  openFollowUpBatch(): void {
    this.api.getRecruiters('', '', '', '', '', true).subscribe({
      next: (dueList) => {
        if (dueList.length === 0) {
          this.notify.emit({ success: false, message: 'No contacts sent 5+ days ago are due for follow-up.' });
          return;
        }
        const followTpl = this.savedTemplates.find((t) => t.templateName.toLowerCase().includes('follow'));
        if (followTpl?.id) {
          this.selectedSendTemplateId = followTpl.id;
        }
        this.openSendConfirmPopup('Follow-Up Batch (5+ days ago)', dueList);
      },
      error: () => this.notify.emit({ success: false, message: 'Failed to load follow-up contacts.' })
    });
  }

  exportContactsCsv(): void {
    const rows = this.recruiters.map((r) => [
      r.email,
      r.firstName,
      r.companyName,
      r.location || '',
      r.jobCategory || '',
      r.experience || '',
      r.datewiseimport || '',
      r.status,
      r.lastSentAt || '',
      r.errorMessage || ''
    ]);
    downloadCsv(
      `outreach-contacts-${new Date().toISOString().slice(0, 10)}.csv`,
      ['Email', 'Greeting Name', 'Company', 'Location', 'Role', 'Experience', 'Import Date', 'Status', 'Last Sent At', 'Note'],
      rows
    );
  }

  get pagedRecruiters(): RecruiterContact[] {
    return paginateList(this.recruiters, this.currentPage, this.pageSize).items;
  }

  onBulkImport(): void {
    if (!this.rawBulkText.trim()) return;
    this.importing = true;
    this.api.bulkImport(this.rawBulkText).subscribe({
      next: (res) => {
        this.importing = false;
        this.rawBulkText = '';
        this.addDrawerOpen = false;
        this.notify.emit({
          success: true,
          message: `Detected ${res.totalDetected} emails: added ${res.newlyAdded}, skipped ${res.duplicatesSkipped} duplicates, ${res.blockedSkipped || 0} blocked.`
        });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: (err) => {
        this.importing = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Import failed.' });
      }
    });
  }

  onFileUpload(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) {
      input.value = '';
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      this.notify.emit({ success: false, message: 'Please choose a .txt or .csv file smaller than 5 MB.' });
      input.value = '';
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      this.rawBulkText = String(reader.result || '');
      this.addDrawerTab = 'PASTE';
      input.value = '';
    };
    reader.onerror = () => {
      this.notify.emit({ success: false, message: 'Failed to read the selected file.' });
      input.value = '';
    };
    reader.readAsText(file);
  }

  onLoadSampleSheet(): void {
    this.importing = true;
    this.api.importSampleSheet().subscribe({
      next: (res) => {
        this.importing = false;
        this.addDrawerOpen = false;
        this.notify.emit({
          success: true,
          message: `Sample sheet: ${res.totalDetected} detected, ${res.newlyAdded} added, ${res.duplicatesSkipped} already existed.`
        });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: () => {
        this.importing = false;
        this.notify.emit({ success: false, message: 'Failed to import sample list.' });
      }
    });
  }

  toggleSelection(id: number): void {
    if (this.selectedIds.has(id)) {
      this.selectedIds.delete(id);
    } else {
      this.selectedIds.add(id);
    }
  }

  toggleSelectAllVisible(checked: boolean): void {
    for (const r of this.pagedRecruiters) {
      if (checked) {
        this.selectedIds.add(r.id);
      } else {
        this.selectedIds.delete(r.id);
      }
    }
  }

  clearSelection(): void {
    this.selectedIds.clear();
  }

  get allVisibleSelected(): boolean {
    const visible = this.pagedRecruiters;
    return visible.length > 0 && visible.every((r) => this.selectedIds.has(r.id));
  }

  // Edit Contact Drawer
  startEdit(r: RecruiterContact): void {
    this.editingContact = r;
    this.editEmail = r.email || '';
    this.editFirstName = r.firstName || '';
    this.editCompanyName = r.companyName || '';
    this.editLocation = r.location || '';
    this.editJobCategory = r.jobCategory || '';
    this.editExperience = r.experience || '';
    this.editDatewiseimport = r.datewiseimport || '';
    this.editStatus = r.status;
    this.editDrawerOpen = true;
  }

  closeEditDrawer(): void {
    this.editDrawerOpen = false;
    this.editingContact = null;
  }

  saveEdit(): void {
    if (!this.editingContact) return;
    const contact = this.editingContact;
    this.savingEdit = true;
    this.api.updateRecruiter(contact.id, {
      email: this.editEmail,
      firstName: this.editFirstName,
      companyName: this.editCompanyName,
      location: this.editLocation,
      jobCategory: this.editJobCategory,
      experience: this.editExperience,
      datewiseimport: this.editDatewiseimport || undefined,
      status: this.editStatus
    }).subscribe({
      next: (updated) => {
        this.savingEdit = false;
        const idx = this.recruiters.findIndex((item) => item.id === updated.id);
        if (idx >= 0) this.recruiters[idx] = updated;
        this.closeEditDrawer();
        this.notify.emit({ success: true, message: `Updated ${updated.email}` });
        this.dataChanged.emit();
      },
      error: (err) => {
        this.savingEdit = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Update failed.' });
      }
    });
  }

  deleteOne(r: RecruiterContact): void {
    if (!confirm(`Delete contact "${r.email}"?`)) return;
    this.api.deleteRecruiter(r.id).subscribe({
      next: () => {
        this.selectedIds.delete(r.id);
        if (this.editingContact?.id === r.id) this.closeEditDrawer();
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: () => this.notify.emit({ success: false, message: 'Delete failed.' })
    });
  }

  deleteSelected(): void {
    if (this.selectedIds.size === 0) return;
    if (!confirm(`Delete ${this.selectedIds.size} selected contact(s)? This cannot be undone.`)) return;
    const ids = Array.from(this.selectedIds);
    this.api.deleteSelected(ids).subscribe({
      next: (res) => {
        this.selectedIds.clear();
        if (this.editingContact && ids.includes(this.editingContact.id)) this.closeEditDrawer();
        this.notify.emit({ success: res.success, message: res.message });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: () => this.notify.emit({ success: false, message: 'Bulk delete failed.' })
    });
  }

  resetFailedToPending(): void {
    this.api.resetStatus('FAILED').subscribe({
      next: (res) => {
        this.notify.emit({ success: res.success, message: res.message });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: (err) => this.notify.emit({ success: false, message: err?.error?.message || 'Failed to reset failed contacts.' })
    });
  }

  resetSentToPending(): void {
    if (!confirm('Reset ALL SENT contacts back to PENDING? Only do this if you intend to email them again.')) return;
    this.api.resetStatus('SENT').subscribe({
      next: (res) => {
        this.notify.emit({ success: res.success, message: res.message });
        this.loadRecruiters();
        this.dataChanged.emit();
      },
      error: (err) => this.notify.emit({ success: false, message: err?.error?.message || 'Failed to reset sent contacts.' })
    });
  }

  @HostListener('document:keydown.escape')
  onEscapeKey(): void {
    if (this.sendConfirmOpen) this.closeSendConfirmPopup();
    else if (this.pdfPreviewOpen) this.closePdfPreviewModal();
    else if (this.editDrawerOpen) this.closeEditDrawer();
    else if (this.addDrawerOpen) this.closeAddDrawer();
  }

  sendSelected(): void {
    if (this.selectedIds.size === 0) return;
    const selected = this.recruiters.filter((r) => this.selectedIds.has(r.id));
    if (selected.length === 0) return;
    this.openSendConfirmPopup('Send Selected Contacts', selected);
  }

  get filteredPendingIds(): number[] {
    return this.recruiters.filter((r) => r.status === 'PENDING').map((r) => r.id);
  }

  get hasActiveFilters(): boolean {
    return !!(this.searchQuery.trim() || this.filterLocation || this.filterExperience || this.filterStatus || this.filterDate || this.filterFollowUpDue);
  }

  sendBatchPrimary(): void {
    if (this.hasActiveFilters) {
      this.sendFilteredPending();
    } else {
      this.sendAllPending();
    }
  }

  sendFilteredPending(): void {
    const pending = this.recruiters.filter((r) => r.status === 'PENDING');
    if (pending.length === 0) return;
    const limit = this.batchLimit && Number(this.batchLimit) > 0
      ? Math.max(1, Math.min(500, Math.round(Number(this.batchLimit))))
      : 0;
    const capped = limit > 0 ? pending.slice(0, limit) : pending;
    const label = this.filterLocation ? `Send ${this.filterLocation} Pending` : 'Send Filtered Pending';
    this.openSendConfirmPopup(label, capped);
  }

  sendAllPending(): void {
    this.loadingSendPreview = true;
    this.api.getRecruiters('PENDING').subscribe({
      next: (list) => {
        this.loadingSendPreview = false;
        const ordered = [...list].sort((a, b) => a.id - b.id);
        const limit = this.batchLimit && Number(this.batchLimit) > 0
          ? Math.max(1, Math.min(500, Math.round(Number(this.batchLimit))))
          : 0;
        const capped = limit > 0 ? ordered.slice(0, limit) : ordered;
        if (capped.length === 0) {
          this.notify.emit({ success: false, message: 'No pending recruiter contacts to send.' });
          return;
        }
        this.openSendConfirmPopup('Send Pending Batch', capped);
      },
      error: (err) => {
        this.loadingSendPreview = false;
        this.notify.emit({ success: false, message: err?.error?.message || 'Failed to load pending email list.' });
      }
    });
  }

  openSendConfirmPopup(title: string, list: RecruiterContact[]): void {
    this.loadSupportMeta();
    this.sendConfirmTitle = title;
    this.popupRecipients = list;
    this.popupSearchQuery = '';
    this.popupPage = 1;
    this.samplePreview = null;
    this.popupCheckedIds = new Set(
      list.filter((r) => !this.isBlockedEmail(r.email) && r.status !== 'DO_NOT_CONTACT').map((r) => r.id)
    );
    this.sendConfirmOpen = true;
  }

  get remainingDailyQuota(): number | null {
    if (!this.stats || !this.stats.dailySendLimit || this.stats.dailySendLimit <= 0) return null;
    return Math.max(0, this.stats.dailySendLimit - (this.stats.sentToday || 0));
  }

  uncheckGenericInboxes(): void {
    let removed = 0;
    for (const r of this.popupRecipients) {
      if (GENERIC_PREFIX_RE.test(r.email) && this.popupCheckedIds.delete(r.id)) {
        removed++;
      }
    }
    this.notify.emit({ success: true, message: `Unchecked ${removed} generic inbox(es) (hr@, info@, careers@, etc.).` });
  }

  toggleSamplePreview(): void {
    if (this.samplePreview) {
      this.samplePreview = null;
      return;
    }
    const first = this.popupRecipients.find((r) => this.popupCheckedIds.has(r.id)) || this.popupRecipients[0];
    if (!first) return;
    this.previewPopupRecipient(first);
  }

  previewPopupRecipient(r: RecruiterContact): void {
    const tpl = this.savedTemplates.find((t) => t.id === this.selectedSendTemplateId);
    this.loadingSamplePreview = true;
    this.api.previewTemplate({
      recruiterId: r.id,
      firstName: r.firstName,
      companyName: r.companyName,
      email: r.email,
      subjectTemplate: tpl?.subjectTemplate,
      bodyTemplate: tpl?.bodyTemplate,
      targetRole: tpl?.targetRole,
      yearsExperience: tpl?.yearsExperience,
      senderName: tpl?.senderName,
      senderPhone: tpl?.senderPhone,
      senderEmail: tpl?.senderEmail,
      sampleJobCategory: r.jobCategory || '',
      autoRoleFromContact: tpl ? tpl.autoRoleFromContact !== false : undefined
    }).subscribe({
      next: (res) => {
        this.loadingSamplePreview = false;
        this.samplePreview = res;
      },
      error: () => {
        this.loadingSamplePreview = false;
      }
    });
  }

  onSendTemplateChanged(): void {
    if (!this.samplePreview) return;
    const match = this.popupRecipients.find(
      (r) => r.email.toLowerCase() === this.samplePreview?.recipientEmail.toLowerCase()
    );
    if (match) {
      this.previewPopupRecipient(match);
    }
  }

  onPopupSearchChange(): void {
    this.popupPage = 1;
  }

  get pagedPopupRecipients(): RecruiterContact[] {
    return paginateList(this.filteredPopupRecipients, this.popupPage, this.popupPageSize).items;
  }

  get popupRowOffset(): number {
    return paginateList(this.filteredPopupRecipients, this.popupPage, this.popupPageSize).offset;
  }

  closeSendConfirmPopup(): void {
    this.sendConfirmOpen = false;
    this.popupSearchQuery = '';
    this.samplePreview = null;
  }

  isBlockedEmail(email: string | null | undefined): boolean {
    if (!email) return true;
    const lower = email.trim().toLowerCase();
    const atIndex = lower.lastIndexOf('@');
    if (atIndex < 0 || atIndex === lower.length - 1) return true;
    const domainPart = lower.substring(atIndex + 1);
    const combinedRules = `${this.blockedDomainsCsv || ''},${this.auth.currentUser?.currentCompanyDomain || ''}`;
    for (const rawRule of combinedRules.split(/[,;\s]+/)) {
      const rule = rawRule.trim().toLowerCase();
      if (!rule) continue;
      if (rule.includes('@') && !rule.startsWith('@')) {
        if (lower === rule) return true;
      } else {
        const cleanDomain = rule.startsWith('@') ? rule.substring(1) : rule;
        if (cleanDomain && (domainPart === cleanDomain || domainPart.endsWith('.' + cleanDomain))) {
          return true;
        }
      }
    }
    return false;
  }

  get filteredPopupRecipients(): RecruiterContact[] {
    const q = this.popupSearchQuery.trim().toLowerCase();
    if (!q) return this.popupRecipients;
    return this.popupRecipients.filter((r) =>
      (r.email || '').toLowerCase().includes(q)
      || (r.firstName || '').toLowerCase().includes(q)
      || (r.companyName || '').toLowerCase().includes(q)
      || (r.location || '').toLowerCase().includes(q)
      || (r.jobCategory || '').toLowerCase().includes(q)
      || (r.datewiseimport || '').toLowerCase().includes(q)
      || (r.status || '').toLowerCase().includes(q)
    );
  }

  get activePopupSendIds(): number[] {
    return this.popupRecipients
      .filter((r) => this.popupCheckedIds.has(r.id) && !this.isBlockedEmail(r.email) && r.status !== 'DO_NOT_CONTACT')
      .map((r) => r.id);
  }

  get blockedPopupCount(): number {
    return this.popupRecipients.filter((r) => this.isBlockedEmail(r.email) || r.status === 'DO_NOT_CONTACT').length;
  }

  get allFilteredPopupChecked(): boolean {
    const selectable = this.filteredPopupRecipients.filter((r) => !this.isBlockedEmail(r.email) && r.status !== 'DO_NOT_CONTACT');
    return selectable.length > 0 && selectable.every((r) => this.popupCheckedIds.has(r.id));
  }

  togglePopupRecipient(r: RecruiterContact): void {
    if (this.isBlockedEmail(r.email) || r.status === 'DO_NOT_CONTACT') return;
    if (this.popupCheckedIds.has(r.id)) {
      this.popupCheckedIds.delete(r.id);
    } else {
      this.popupCheckedIds.add(r.id);
    }
  }

  toggleSelectAllFilteredPopup(checked: boolean): void {
    for (const r of this.filteredPopupRecipients) {
      if (this.isBlockedEmail(r.email) || r.status === 'DO_NOT_CONTACT') continue;
      if (checked) {
        this.popupCheckedIds.add(r.id);
      } else {
        this.popupCheckedIds.delete(r.id);
      }
    }
  }

  confirmAndSendBatch(): void {
    const ids = this.activePopupSendIds;
    if (ids.length === 0) return;
    const safeDelaySec = Math.max(1, Math.min(60, Math.round(Number(this.delaySeconds) || 3)));
    this.sendConfirmOpen = false;
    this.popupSearchQuery = '';
    this.samplePreview = null;
    this.triggerBatch({
      recruiterIds: ids,
      sendAllPending: false,
      delayMs: safeDelaySec * 1000,
      templateId: this.selectedSendTemplateId
    });
  }

  private triggerBatch(req: {
    recruiterIds?: number[];
    sendAllPending: boolean;
    maxCount?: number | null;
    delayMs?: number | null;
    templateId?: number | null;
  }): void {
    this.api.sendBatch(req).subscribe({
      next: (res) => {
        this.notify.emit({ success: res.success, message: res.message });
        this.batchStarted.emit();
      },
      error: (err) => {
        this.notify.emit({ success: false, message: err?.error?.message || 'Could not start batch.' });
      }
    });
  }

  badgeClass(status: ContactStatus): string {
    switch (status) {
      case 'SENT':
      case 'REPLIED':
      case 'INTERVIEWING':
        return 'badge badge-sent';
      case 'FAILED':
      case 'DO_NOT_CONTACT':
        return 'badge badge-failed';
      case 'SKIPPED':
        return 'badge badge-skipped';
      default:
        return 'badge badge-pending';
    }
  }
}
