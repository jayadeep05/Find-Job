import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ActionStatusResponse,
  AdminUserRequest,
  BatchProgressResponse,
  BulkImportResponse,
  ContactStatus,
  DashboardStats,
  EmailSendLog,
  EmailTemplateConfig,
  MailSchedule,
  PdfExtractMode,
  PdfImportResponse,
  PdfPreviewItem,
  PdfPreviewResponse,
  PreviewRequest,
  PreviewResponse,
  RecruiterContact,
  ResumeInfoResponse,
  SavedEmailTemplate,
  ScheduleRequestPayload,
  SendBatchRequest,
  SharedPdfInfo,
  SmtpSettings,
  UserProfile
} from '../models/email-system.models';

@Injectable({
  providedIn: 'root'
})
export class EmailApiService {
  private readonly baseUrl = '/api';

  constructor(private http: HttpClient) {}

  // Recruiters
  getRecruiters(
    status?: ContactStatus | '',
    query?: string,
    location?: string,
    datewiseimport?: string,
    experience?: string,
    followUpDue?: boolean
  ): Observable<RecruiterContact[]> {
    let params = new HttpParams();
    if (status) params = params.set('status', status);
    if (location && location.trim()) params = params.set('location', location.trim());
    if (experience && experience.trim()) params = params.set('experience', experience.trim());
    if (datewiseimport && datewiseimport.trim()) params = params.set('datewiseimport', datewiseimport.trim());
    if (followUpDue) params = params.set('followUpDue', 'true');
    if (query && query.trim()) params = params.set('query', query.trim());
    return this.http.get<RecruiterContact[]>(`${this.baseUrl}/recruiters`, { params });
  }

  bulkImport(rawText: string): Observable<BulkImportResponse> {
    return this.http.post<BulkImportResponse>(`${this.baseUrl}/recruiters/bulk-import`, { rawText });
  }

  importSampleSheet(): Observable<BulkImportResponse> {
    return this.http.post<BulkImportResponse>(`${this.baseUrl}/recruiters/import-sample`, {});
  }

  updateRecruiter(id: number, patch: Partial<RecruiterContact>): Observable<RecruiterContact> {
    return this.http.put<RecruiterContact>(`${this.baseUrl}/recruiters/${id}`, patch);
  }

  resetStatus(fromStatus: ContactStatus): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/recruiters/reset-status`, null, {
      params: new HttpParams().set('fromStatus', fromStatus)
    });
  }

  deleteRecruiter(id: number): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/recruiters/${id}`);
  }

  deleteSelected(ids: number[]): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/recruiters/delete-selected`, ids);
  }

  refreshCompanies(): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/recruiters/refresh-companies`, {});
  }

  // Daily Jobs PDF Import
  getPdfFolderFiles(): Observable<string[]> {
    return this.http.get<string[]>(`${this.baseUrl}/pdf-import/folder-files`);
  }

  // Shared Admin PDF Library (Admin uploads/deletes; all authenticated users can list & extract)
  getSharedPdfs(): Observable<SharedPdfInfo[]> {
    return this.http.get<SharedPdfInfo[]>(`${this.baseUrl}/pdf-import/shared-files`);
  }

  uploadSharedPdf(file: File): Observable<SharedPdfInfo> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<SharedPdfInfo>(`${this.baseUrl}/pdf-import/shared-upload`, formData);
  }

  deleteSharedPdf(fileName: string): Observable<ActionStatusResponse> {
    return this.http.delete<ActionStatusResponse>(`${this.baseUrl}/pdf-import/shared-files/${encodeURIComponent(fileName)}`);
  }

  previewSharedPdf(fileName: string, mode: PdfExtractMode = 'AUTO_DETECT', categories: string[] = []): Observable<PdfPreviewResponse> {
    return this.http.post<PdfPreviewResponse>(`${this.baseUrl}/pdf-import/preview-shared`, {
      fileName,
      mode,
      categories
    });
  }

  uploadDailyPdf(file: File, categories: string[], mode: PdfExtractMode = 'AUTO_DETECT'): Observable<PdfImportResponse> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('mode', mode);
    categories.forEach((c) => formData.append('categories', c));
    return this.http.post<PdfImportResponse>(`${this.baseUrl}/pdf-import/upload`, formData);
  }

  importPdfFromFolder(fileName: string, categories: string[], mode: PdfExtractMode = 'AUTO_DETECT'): Observable<PdfImportResponse> {
    return this.http.post<PdfImportResponse>(`${this.baseUrl}/pdf-import/from-folder`, {
      fileName,
      mode,
      categories
    });
  }

  previewDailyPdf(file: File, categories: string[], mode: PdfExtractMode = 'AUTO_DETECT'): Observable<PdfPreviewResponse> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('mode', mode);
    categories.forEach((c) => formData.append('categories', c));
    return this.http.post<PdfPreviewResponse>(`${this.baseUrl}/pdf-import/preview`, formData);
  }

  previewPdfFromFolder(fileName: string, categories: string[], mode: PdfExtractMode = 'AUTO_DETECT'): Observable<PdfPreviewResponse> {
    return this.http.post<PdfPreviewResponse>(`${this.baseUrl}/pdf-import/preview-folder`, {
      fileName,
      mode,
      categories
    });
  }

  confirmPdfImport(fileName: string, items: PdfPreviewItem[]): Observable<PdfImportResponse> {
    return this.http.post<PdfImportResponse>(`${this.baseUrl}/pdf-import/confirm`, {
      fileName,
      items: items.map((i) => ({
        email: i.email,
        firstName: i.firstName,
        companyName: i.companyName,
        location: i.location,
        jobCategory: i.jobCategory,
        experience: i.experience || ''
      }))
    });
  }

  // Template
  getTemplate(): Observable<EmailTemplateConfig> {
    return this.http.get<EmailTemplateConfig>(`${this.baseUrl}/template`);
  }

  saveTemplate(config: EmailTemplateConfig): Observable<EmailTemplateConfig> {
    return this.http.put<EmailTemplateConfig>(`${this.baseUrl}/template`, config);
  }

  resetTemplate(): Observable<EmailTemplateConfig> {
    return this.http.post<EmailTemplateConfig>(`${this.baseUrl}/template/reset`, {});
  }

  previewTemplate(req: PreviewRequest): Observable<PreviewResponse> {
    return this.http.post<PreviewResponse>(`${this.baseUrl}/template/preview`, req);
  }

  // Named Templates Library
  getSavedTemplates(): Observable<SavedEmailTemplate[]> {
    return this.http.get<SavedEmailTemplate[]>(`${this.baseUrl}/templates`);
  }

  createSavedTemplate(tpl: SavedEmailTemplate): Observable<SavedEmailTemplate> {
    return this.http.post<SavedEmailTemplate>(`${this.baseUrl}/templates`, tpl);
  }

  updateSavedTemplate(id: number, tpl: SavedEmailTemplate): Observable<SavedEmailTemplate> {
    return this.http.put<SavedEmailTemplate>(`${this.baseUrl}/templates/${id}`, tpl);
  }

  setDefaultSavedTemplate(id: number): Observable<SavedEmailTemplate> {
    return this.http.post<SavedEmailTemplate>(`${this.baseUrl}/templates/${id}/default`, {});
  }

  deleteSavedTemplate(id: number): Observable<ActionStatusResponse> {
    return this.http.delete<ActionStatusResponse>(`${this.baseUrl}/templates/${id}`);
  }

  // Resume
  getResumeInfo(): Observable<ResumeInfoResponse> {
    return this.http.get<ResumeInfoResponse>(`${this.baseUrl}/resume`);
  }

  uploadResume(file: File): Observable<ResumeInfoResponse> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<ResumeInfoResponse>(`${this.baseUrl}/resume/upload`, formData);
  }

  // SMTP
  getSmtpSettings(): Observable<SmtpSettings> {
    return this.http.get<SmtpSettings>(`${this.baseUrl}/smtp`);
  }

  saveSmtpSettings(settings: SmtpSettings): Observable<SmtpSettings> {
    return this.http.put<SmtpSettings>(`${this.baseUrl}/smtp`, settings);
  }

  testSmtpConnection(): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/smtp/test-connection`, {});
  }

  // Campaign & Logs
  getStats(): Observable<DashboardStats> {
    return this.http.get<DashboardStats>(`${this.baseUrl}/campaign/stats`);
  }

  sendBatch(req: SendBatchRequest): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/campaign/send-batch`, req);
  }

  sendTestEmail(testRecipientEmail: string, sampleFirstName: string, sampleCompanyName: string): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/campaign/send-test`, {
      testRecipientEmail,
      sampleFirstName,
      sampleCompanyName
    });
  }

  getProgress(): Observable<BatchProgressResponse> {
    return this.http.get<BatchProgressResponse>(`${this.baseUrl}/campaign/progress`);
  }

  cancelBatch(): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/campaign/cancel`, {});
  }

  getLogs(): Observable<EmailSendLog[]> {
    return this.http.get<EmailSendLog[]>(`${this.baseUrl}/campaign/logs`);
  }

  clearLogs(): Observable<ActionStatusResponse> {
    return this.http.delete<ActionStatusResponse>(`${this.baseUrl}/campaign/logs`);
  }

  retryFailedLog(logId: number): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/campaign/logs/${logId}/retry`, {});
  }

  // Mail Schedules
  getSchedules(): Observable<MailSchedule[]> {
    return this.http.get<MailSchedule[]>(`${this.baseUrl}/schedules`);
  }

  createSchedule(payload: ScheduleRequestPayload): Observable<MailSchedule> {
    return this.http.post<MailSchedule>(`${this.baseUrl}/schedules`, payload);
  }

  updateSchedule(id: number, payload: ScheduleRequestPayload): Observable<MailSchedule> {
    return this.http.put<MailSchedule>(`${this.baseUrl}/schedules/${id}`, payload);
  }

  toggleSchedule(id: number, enabled: boolean): Observable<MailSchedule> {
    return this.http.post<MailSchedule>(`${this.baseUrl}/schedules/${id}/toggle`, null, {
      params: new HttpParams().set('enabled', String(enabled))
    });
  }

  runScheduleNow(id: number): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(`${this.baseUrl}/schedules/${id}/run-now`, {});
  }

  deleteSchedule(id: number): Observable<ActionStatusResponse> {
    return this.http.delete<ActionStatusResponse>(`${this.baseUrl}/schedules/${id}`);
  }

  // Admin User Management
  getAdminUsers(): Observable<UserProfile[]> {
    return this.http.get<UserProfile[]>(`${this.baseUrl}/admin/users`);
  }

  createAdminUser(payload: AdminUserRequest): Observable<UserProfile> {
    return this.http.post<UserProfile>(`${this.baseUrl}/admin/users`, payload);
  }

  updateAdminUser(id: number, payload: AdminUserRequest): Observable<UserProfile> {
    return this.http.put<UserProfile>(`${this.baseUrl}/admin/users/${id}`, payload);
  }

  suspendAdminUser(id: number): Observable<UserProfile> {
    return this.http.post<UserProfile>(`${this.baseUrl}/admin/users/${id}/suspend`, {});
  }

  activateAdminUser(id: number): Observable<UserProfile> {
    return this.http.post<UserProfile>(`${this.baseUrl}/admin/users/${id}/activate`, {});
  }

  deleteAdminUser(id: number): Observable<ActionStatusResponse> {
    return this.http.delete<ActionStatusResponse>(`${this.baseUrl}/admin/users/${id}`);
  }
}
