export type ContactStatus = 'PENDING' | 'SENT' | 'FAILED' | 'SKIPPED' | 'REPLIED' | 'INTERVIEWING' | 'DO_NOT_CONTACT';

export interface RecruiterContact {
  id: number;
  email: string;
  firstName: string;
  companyName: string;
  location?: string;
  jobCategory?: string;
  experience?: string;
  datewiseimport?: string;
  status: ContactStatus;
  lastSentAt?: string;
  errorMessage?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface BulkImportResponse {
  totalDetected: number;
  newlyAdded: number;
  duplicatesSkipped: number;
  blockedSkipped: number;
  addedContacts: RecruiterContact[];
}

export interface PdfImportResponse {
  fileName: string;
  matchedSections: string[];
  sectionCounts: Record<string, number>;
  totalDetected: number;
  newlyAdded: number;
  duplicatesSkipped: number;
  blockedSkipped: number;
  addedContacts: RecruiterContact[];
}

export type PdfExtractMode = 'AUTO_DETECT' | 'CATEGORY' | 'ALL_EMAILS';

export interface SharedPdfInfo {
  fileName: string;
  sizeBytes: number;
  uploadedAt: string;
  scanStatus?: 'READY' | 'SCANNING' | 'PENDING';
  emailCount?: number;
  roleCount?: number;
  placeCount?: number;
  newForMeCount?: number;
}

export interface PdfPreviewItem {
  email: string;
  originalEmail: string;
  repaired: boolean;
  firstName: string;
  companyName: string;
  location: string;
  jobCategory: string;
  experience?: string;
  expMinYears?: number | null;
  expMaxYears?: number | null;
  suggestedEmail?: string | null;
  state: 'NEW' | 'DUPLICATE' | 'BLOCKED';
}

export interface PdfPreviewResponse {
  fileName: string;
  mode: PdfExtractMode;
  matchedSections: string[];
  sectionCounts: Record<string, number>;
  totalDetected: number;
  newCount: number;
  duplicateCount: number;
  blockedCount: number;
  repairedCount: number;
  items: PdfPreviewItem[];
}

export interface EmailTemplateConfig {
  id?: number;
  subjectTemplate: string;
  bodyTemplate: string;
  targetRole: string;
  yearsExperience: string;
  senderName: string;
  senderPhone: string;
  senderEmail: string;
  attachResume: boolean;
  autoRoleFromContact?: boolean;
  updatedAt?: string;
}

export interface PreviewRequest {
  recruiterId?: number;
  firstName?: string;
  companyName?: string;
  email?: string;
  subjectTemplate?: string;
  bodyTemplate?: string;
  targetRole?: string;
  yearsExperience?: string;
  senderName?: string;
  senderPhone?: string;
  senderEmail?: string;
  sampleJobCategory?: string;
  autoRoleFromContact?: boolean;
}

export interface PreviewResponse {
  recipientEmail: string;
  resolvedName: string;
  resolvedCompany: string;
  subject: string;
  body: string;
}

export interface ResumeInfoResponse {
  available: boolean;
  fileName?: string;
  sizeBytes: number;
  sourceLocation?: string;
}

export interface SmtpSettings {
  host: string;
  port: number;
  username: string;
  password: string;
  hasPassword: boolean;
  senderDisplayName: string;
  startTlsEnabled: boolean;
  sslEnabled: boolean;
  dryRunMode: boolean;
  delayBetweenEmailsMs: number;
  blockedDomains: string;
}

export interface SavedEmailTemplate {
  id?: number;
  templateName: string;
  subjectTemplate: string;
  bodyTemplate: string;
  targetRole: string;
  yearsExperience: string;
  senderName: string;
  senderPhone: string;
  senderEmail: string;
  attachResume: boolean;
  autoRoleFromContact?: boolean;
  default?: boolean;
  isDefault?: boolean;
  updatedAt?: string;
}

export interface SendBatchRequest {
  recruiterIds?: number[];
  sendAllPending: boolean;
  maxCount?: number | null;
  delayMs?: number | null;
  dryRunOverride?: boolean | null;
  templateId?: number | null;
}

export interface BatchProgressResponse {
  running: boolean;
  cancelRequested: boolean;
  dryRun: boolean;
  total: number;
  processed: number;
  sentCount: number;
  failedCount: number;
  currentRecipient: string;
  lastMessage: string;
  startedAt?: string;
  finishedAt?: string;
}

export interface DashboardStats {
  totalContacts: number;
  pendingContacts: number;
  sentContacts: number;
  failedContacts: number;
  skippedContacts: number;
  totalLogs: number;
  sentToday?: number;
  dailySendLimit?: number;
  followUpDueCount?: number;
}

export interface EmailSendLog {
  id: number;
  recipientEmail: string;
  recipientName: string;
  companyName: string;
  subject: string;
  renderedBody: string;
  attachmentName?: string;
  status: string;
  errorMessage?: string;
  sentAt: string;
}

export interface ActionStatusResponse {
  success: boolean;
  message: string;
}

export type UserRole = 'ADMIN' | 'USER';
export type AccountStatus = 'ACTIVE' | 'SUSPENDED';

export interface UserProfile {
  id: number;
  username: string;
  fullName: string;
  role: UserRole;
  status: AccountStatus;
  currentCompany?: string;
  currentCompanyDomain?: string;
  targetRoles?: string;
  preferredLocations?: string;
  yearsExperience?: number | null;
  smtpConfigured: boolean;
  smtpUsername?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface LoginResponse {
  token: string;
  user: UserProfile;
}

export interface AdminUserRequest {
  username?: string;
  password?: string;
  fullName?: string;
  role?: UserRole;
  status?: AccountStatus;
  currentCompany?: string;
  currentCompanyDomain?: string;
}

export type ScheduleType = 'ONE_TIME' | 'DAILY' | 'WEEKLY' | 'CRON';
export type ScheduleTargetMode = 'ALL_PENDING' | 'FILTERED_PENDING' | 'SELECTED_IDS';
export type ScheduleStatus = 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'RUNNING' | 'FAILED';

export interface MailSchedule {
  id: number;
  scheduleName: string;
  targetMode: ScheduleTargetMode;
  locationFilter?: string;
  jobCategoryFilter?: string;
  datewiseimportFilter?: string | null;
  selectedRecruiterIds: number[];
  maxCount?: number;
  delayMs?: number;
  scheduleType: ScheduleType;
  scheduledAt?: string;
  timeOfDay?: string;
  daysOfWeek?: string;
  cronExpression?: string;
  zoneId?: string;
  dryRunOverride?: boolean | null;
  enabled: boolean;
  status: ScheduleStatus;
  nextRunAt?: string;
  lastRunAt?: string;
  lastRunCompletedAt?: string;
  lastRunSummary?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface ScheduleRequestPayload {
  scheduleName: string;
  targetMode: ScheduleTargetMode;
  locationFilter?: string;
  jobCategoryFilter?: string;
  datewiseimportFilter?: string | null;
  selectedRecruiterIds?: number[];
  maxCount?: number | null;
  delayMs?: number | null;
  scheduleType: ScheduleType;
  scheduledAt?: string | null;
  timeOfDay?: string;
  daysOfWeek?: string;
  cronExpression?: string;
  zoneId?: string;
  dryRunOverride?: boolean | null;
  enabled?: boolean;
}
