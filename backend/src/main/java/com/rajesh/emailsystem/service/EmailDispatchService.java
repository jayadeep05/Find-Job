package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.*;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.AppUserRepository;
import com.rajesh.emailsystem.repository.EmailSendLogRepository;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.repository.SavedEmailTemplateRepository;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class EmailDispatchService {

    private final RecruiterContactRepository contactRepo;
    private final EmailSendLogRepository logRepo;
    private final AppUserRepository userRepo;
    private final TemplateService templateService;
    private final SmtpSettingsService smtpSettingsService;
    private final DynamicMailSenderFactory senderFactory;
    private final ResumeStorageService resumeStorageService;
    private final EmailParserService emailParserService;
    private SavedEmailTemplateRepository savedTemplateRepo;

    @Autowired(required = false)
    public void setSavedTemplateRepo(SavedEmailTemplateRepository savedTemplateRepo) {
        this.savedTemplateRepo = savedTemplateRepo;
    }

    private final ConcurrentHashMap<Long, AtomicBoolean> runningByUser = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, AtomicBoolean> cancelByUser = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, AtomicReference<BatchProgressResponse>> progressByUser = new ConcurrentHashMap<>();

    @Value("${app.mail.daily-send-limit:50}")
    private int dailySendLimit = 50;

    @Value("${app.mail.daily-limit-zone:Asia/Kolkata}")
    private String dailyLimitZone = "Asia/Kolkata";

    public int getDailySendLimit() {
        return Math.max(0, dailySendLimit);
    }

    public void setDailySendLimit(int dailySendLimit) {
        this.dailySendLimit = Math.max(0, dailySendLimit);
    }

    public long getSentTodayCount(Long userId) {
        if (userId == null) {
            return 0L;
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(dailyLimitZone != null && !dailyLimitZone.isBlank() ? dailyLimitZone : "Asia/Kolkata");
        } catch (Exception ex) {
            zone = ZoneId.of("Asia/Kolkata");
        }
        Instant startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        return logRepo.countByUserIdAndStatusAndSentAtGreaterThanEqual(userId, "SENT", startOfDay);
    }

    public EmailDispatchService(
            RecruiterContactRepository contactRepo,
            EmailSendLogRepository logRepo,
            AppUserRepository userRepo,
            TemplateService templateService,
            SmtpSettingsService smtpSettingsService,
            DynamicMailSenderFactory senderFactory,
            ResumeStorageService resumeStorageService,
            EmailParserService emailParserService) {
        this.contactRepo = contactRepo;
        this.logRepo = logRepo;
        this.userRepo = userRepo;
        this.templateService = templateService;
        this.smtpSettingsService = smtpSettingsService;
        this.senderFactory = senderFactory;
        this.resumeStorageService = resumeStorageService;
        this.emailParserService = emailParserService;
    }

    private AtomicBoolean runningFlag(Long userId) {
        return runningByUser.computeIfAbsent(userId, k -> new AtomicBoolean(false));
    }

    private AtomicBoolean cancelFlag(Long userId) {
        return cancelByUser.computeIfAbsent(userId, k -> new AtomicBoolean(false));
    }

    private AtomicReference<BatchProgressResponse> progressRef(Long userId) {
        return progressByUser.computeIfAbsent(userId, k -> new AtomicReference<>(
                new BatchProgressResponse(false, false, true, 0, 0, 0, 0, "", "Idle", null, null)
        ));
    }

    public BatchProgressResponse getProgress(Long userId) {
        return progressRef(userId).get();
    }

    public ActionStatusResponse requestCancel(Long userId) {
        if (!runningFlag(userId).get()) {
            return new ActionStatusResponse(false, "No active batch is currently running.");
        }
        cancelFlag(userId).set(true);
        AtomicReference<BatchProgressResponse> ref = progressRef(userId);
        BatchProgressResponse curr = ref.get();
        ref.set(new BatchProgressResponse(
                curr.running(), true, curr.dryRun(), curr.total(), curr.processed(),
                curr.sentCount(), curr.failedCount(), curr.currentRecipient(),
                "Cancellation requested...", curr.startedAt(), curr.finishedAt()
        ));
        return new ActionStatusResponse(true, "Cancellation requested.");
    }

    public List<RecruiterContact> resolveBatchTargets(AppUser user, SendBatchRequest request) {
        List<RecruiterContact> targets;
        if (request.sendAllPending()) {
            targets = contactRepo.findByUserIdAndStatusOrderByIdAsc(user.getId(), ContactStatus.PENDING);
        } else if (request.recruiterIds() != null && !request.recruiterIds().isEmpty()) {
            targets = contactRepo.findByUserIdAndIdIn(user.getId(), request.recruiterIds());
        } else {
            targets = List.of();
        }

        if (request.maxCount() != null && request.maxCount() > 0 && targets.size() > request.maxCount()) {
            return targets.subList(0, request.maxCount());
        }
        return targets;
    }

    public boolean tryLockBatch(Long userId) {
        return runningFlag(userId).compareAndSet(false, true);
    }

    public void releaseBatchLock(Long userId) {
        runningFlag(userId).set(false);
    }

    @Async("emailTaskExecutor")
    public void executeBatchAsync(AppUser user, List<RecruiterContact> targets, Integer delayMsOverride, Boolean dryRunOverride) {
        executeBatchSync(user, targets, delayMsOverride, dryRunOverride, null);
    }

    @Async("emailTaskExecutor")
    public void executeBatchAsync(AppUser user, List<RecruiterContact> targets, Integer delayMsOverride, Boolean dryRunOverride, Long templateIdOverride) {
        executeBatchSync(user, targets, delayMsOverride, dryRunOverride, templateIdOverride);
    }

    public BatchRunSummary executeBatchSync(
            AppUser user,
            List<RecruiterContact> targets,
            Integer delayMsOverride,
            Boolean dryRunOverride) {
        return executeBatchSync(user, targets, delayMsOverride, dryRunOverride, null);
    }

    public BatchRunSummary executeBatchSync(
            AppUser user,
            List<RecruiterContact> targets,
            Integer delayMsOverride,
            Boolean dryRunOverride,
            Long templateIdOverride) {

        Long userId = user.getId();
        AtomicBoolean cancelRequested = cancelFlag(userId);
        AtomicReference<BatchProgressResponse> pRef = progressRef(userId);

        cancelRequested.set(false);
        Instant startedAt = Instant.now();

        AppUser freshUser = userRepo.findById(userId).orElse(user);
        if (freshUser.getStatus() == AccountStatus.SUSPENDED) {
            releaseBatchLock(userId);
            pRef.set(new BatchProgressResponse(false, false, true, targets.size(), 0, 0, targets.size(),
                    "", "Aborted: Account is suspended.", startedAt, Instant.now()));
            return new BatchRunSummary(targets.size(), 0, 0, targets.size(), "Aborted: Account is suspended.");
        }

        SmtpSettings settings = smtpSettingsService.getOrCreateEntity(freshUser);
        boolean dryRun = dryRunOverride != null ? dryRunOverride : settings.isDryRunMode();
        int rawDelayMs = delayMsOverride != null && delayMsOverride >= 0
                ? delayMsOverride
                : settings.getDelayBetweenEmailsMs();
        int delayMs = Math.max(0, Math.min(rawDelayMs, 60000));

        EmailTemplateConfig template = resolveTemplate(freshUser, templateIdOverride);
        Optional<FileSystemResource> resumeOpt = template.isAttachResume()
                ? resumeStorageService.getResumeResource(userId)
                : Optional.empty();
        String attachmentName = resumeOpt.map(FileSystemResource::getFilename).orElse(null);

        JavaMailSenderImpl mailSender = dryRun ? null : senderFactory.createMailSender(settings);

        int total = targets.size();
        int processed = 0;
        int sentCount = 0;
        int failedCount = 0;
        int skippedCount = 0;
        int effectiveDailyLimit = getDailySendLimit();
        long sentToday = (!dryRun && effectiveDailyLimit > 0) ? getSentTodayCount(userId) : 0L;

        pRef.set(new BatchProgressResponse(
                true, false, dryRun, total, 0, 0, 0, "", "Starting batch...", startedAt, null
        ));

        try {
            if (!dryRun && (settings.getUsername() == null || settings.getUsername().isBlank()
                    || settings.getPassword() == null || settings.getPassword().isBlank())) {
                String msg = "Aborted: SMTP username or App Password is not configured.";
                pRef.set(new BatchProgressResponse(
                        false, false, false, total, 0, 0, total, "", msg, startedAt, Instant.now()
                ));
                return new BatchRunSummary(total, 0, total, 0, msg);
            }

            for (RecruiterContact target : targets) {
                if (cancelRequested.get()) {
                    String msg = "Batch cancelled by user.";
                    pRef.set(new BatchProgressResponse(
                            false, true, dryRun, total, processed, sentCount, failedCount, "",
                            msg, startedAt, Instant.now()
                    ));
                    return new BatchRunSummary(total, sentCount, failedCount, skippedCount, msg);
                }

                if (!dryRun && effectiveDailyLimit > 0 && sentToday >= effectiveDailyLimit) {
                    int remaining = total - processed;
                    String msg = "Daily send limit reached (" + effectiveDailyLimit + "/day). Sent: "
                            + sentCount + ", Remaining left PENDING: " + remaining;
                    pRef.set(new BatchProgressResponse(
                            false, false, false, total, processed, sentCount, failedCount, "",
                            msg, startedAt, Instant.now()
                    ));
                    return new BatchRunSummary(total, sentCount, failedCount, skippedCount + remaining, msg);
                }

                RecruiterContact contact = target;
                if (target.getId() != null) {
                    Optional<RecruiterContact> freshOpt = contactRepo.findById(target.getId());
                    if (freshOpt.isEmpty()) {
                        processed++;
                        skippedCount++;
                        pRef.set(new BatchProgressResponse(
                                true, cancelRequested.get(), dryRun, total, processed, sentCount, failedCount,
                                target.getEmail(), "Skipped deleted contact: " + target.getEmail(),
                                startedAt, null
                        ));
                        continue;
                    }
                    contact = freshOpt.get();
                }

                pRef.set(new BatchProgressResponse(
                        true, false, dryRun, total, processed, sentCount, failedCount,
                        contact.getEmail(), "Processing " + contact.getEmail(), startedAt, null
                ));

                if (contact.getStatus() == ContactStatus.DO_NOT_CONTACT) {
                    processed++;
                    skippedCount++;
                    pRef.set(new BatchProgressResponse(
                            true, cancelRequested.get(), dryRun, total, processed, sentCount, failedCount,
                            contact.getEmail(), "Skipped Do-Not-Contact: " + contact.getEmail(),
                            startedAt, null
                    ));
                    continue;
                }

                if (emailParserService.isBlockedEmail(contact.getEmail(), settings.getBlockedDomains(), freshUser)) {
                    contact.setStatus(ContactStatus.SKIPPED);
                    contact.setErrorMessage("Blocked: excluded/current company domain after @");
                    contactRepo.save(contact);
                    processed++;
                    skippedCount++;
                    pRef.set(new BatchProgressResponse(
                            true, cancelRequested.get(), dryRun, total, processed, sentCount, failedCount,
                            contact.getEmail(), "Skipped blocked address: " + contact.getEmail(),
                            startedAt, null
                    ));
                    continue;
                }

                contact.setUser(freshUser);
                PreviewResponse rendered = templateService.renderForContact(contact, template);
                boolean ok = sendSingleInternal(
                        freshUser, contact, rendered, attachmentName, resumeOpt.orElse(null),
                        dryRun, settings, mailSender
                );

                processed++;
                if (ok) {
                    sentCount++;
                    if (!dryRun) {
                        sentToday++;
                    }
                } else {
                    failedCount++;
                }

                pRef.set(new BatchProgressResponse(
                        true, cancelRequested.get(), dryRun, total, processed, sentCount, failedCount,
                        contact.getEmail(),
                        (ok ? (dryRun ? "Simulated: " : "Sent: ") : "Failed: ") + contact.getEmail(),
                        startedAt, null
                ));

                if (processed < total && delayMs > 0 && !cancelRequested.get()) {
                    Thread.sleep(dryRun ? Math.min(delayMs, 300) : delayMs);
                }
            }

            String summary = (dryRun ? "Simulated: " : "Sent: ") + sentCount
                    + ", Failed: " + failedCount
                    + (skippedCount > 0 ? ", Skipped: " + skippedCount : "");
            pRef.set(new BatchProgressResponse(
                    false, cancelRequested.get(), dryRun, total, processed, sentCount, failedCount,
                    "", "Batch finished. " + summary, startedAt, Instant.now()
            ));
            return new BatchRunSummary(total, sentCount, failedCount, skippedCount, summary);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            pRef.set(new BatchProgressResponse(
                    false, true, dryRun, total, processed, sentCount, failedCount,
                    "", "Batch interrupted.", startedAt, Instant.now()
            ));
            return new BatchRunSummary(total, sentCount, failedCount, skippedCount, "Batch interrupted.");
        } finally {
            releaseBatchLock(userId);
        }
    }

    private EmailTemplateConfig resolveTemplate(AppUser user, Long templateIdOverride) {
        if (templateIdOverride != null && savedTemplateRepo != null && user != null && user.getId() != null) {
            return savedTemplateRepo.findByIdAndUserId(templateIdOverride, user.getId())
                    .map(SavedEmailTemplate::toTemplateConfig)
                    .orElseGet(() -> templateService.getOrCreateTemplate(user));
        }
        return templateService.getOrCreateTemplate(user);
    }

    public ActionStatusResponse sendTestEmail(AppUser user, SendTestEmailRequest request) {
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            return new ActionStatusResponse(false, "Account is suspended. Cannot send test email.");
        }
        SmtpSettings settings = smtpSettingsService.getOrCreateEntity(user);
        if (emailParserService.isBlockedEmail(request.testRecipientEmail(), settings.getBlockedDomains(), user)) {
            return new ActionStatusResponse(false,
                    "Blocked: Sending test mail to " + request.testRecipientEmail()
                            + " is disabled (current company / excluded domain).");
        }
        EmailTemplateConfig template = templateService.getOrCreateTemplate(user);

        RecruiterContact sample = new RecruiterContact();
        sample.setEmail(request.testRecipientEmail().trim());
        sample.setFirstName(request.sampleFirstName() != null && !request.sampleFirstName().isBlank()
                ? request.sampleFirstName().trim() : "Hiring Team");
        sample.setCompanyName(request.sampleCompanyName() != null && !request.sampleCompanyName().isBlank()
                ? request.sampleCompanyName().trim() : "");

        PreviewResponse rendered = templateService.renderForContact(sample, template);
        Optional<FileSystemResource> resumeOpt = template.isAttachResume()
                ? resumeStorageService.getResumeResource(user.getId())
                : Optional.empty();
        String attachmentName = resumeOpt.map(FileSystemResource::getFilename).orElse(null);

        if (settings.isDryRunMode()) {
            saveLog(user, rendered, attachmentName, "SIMULATED", null);
            return new ActionStatusResponse(true,
                    "Dry-Run Mode is ON: Test email logged as SIMULATED for " + sample.getEmail()
                            + (attachmentName != null ? " (attachment: " + attachmentName + ")" : ""));
        }

        if (settings.getUsername() == null || settings.getUsername().isBlank()
                || settings.getPassword() == null || settings.getPassword().isBlank()) {
            return new ActionStatusResponse(false, "Please configure your SMTP username and App Password first.");
        }

        try {
            JavaMailSenderImpl mailSender = senderFactory.createMailSender(settings);
            dispatchMimeMessage(user, mailSender, settings, rendered, resumeOpt.orElse(null));
            saveLog(user, rendered, attachmentName, "SENT", null);
            return new ActionStatusResponse(true, "Test email sent successfully to " + sample.getEmail());
        } catch (Exception ex) {
            saveLog(user, rendered, attachmentName, "FAILED", ex.getMessage());
            return new ActionStatusResponse(false, "Failed to send test email: " + ex.getMessage());
        }
    }

    public ActionStatusResponse retryFailedLog(AppUser user, Long logId) {
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            return new ActionStatusResponse(false, "Account is suspended. Cannot retry email.");
        }
        Optional<EmailSendLog> logOpt = logRepo.findByIdAndUserId(logId, user.getId());
        if (logOpt.isEmpty()) {
            return new ActionStatusResponse(false, "Send log not found.");
        }
        EmailSendLog failedLog = logOpt.get();
        if (!"FAILED".equalsIgnoreCase(failedLog.getStatus())) {
            return new ActionStatusResponse(false, "Only FAILED sends can be retried.");
        }
        SmtpSettings settings = smtpSettingsService.getOrCreateEntity(user);
        if (emailParserService.isBlockedEmail(failedLog.getRecipientEmail(), settings.getBlockedDomains(), user)) {
            return new ActionStatusResponse(false,
                    "Blocked: " + failedLog.getRecipientEmail() + " matches your blocklist.");
        }
        boolean dryRun = settings.isDryRunMode();
        if (!dryRun) {
            int limit = getDailySendLimit();
            if (limit > 0 && getSentTodayCount(user.getId()) >= limit) {
                return new ActionStatusResponse(false,
                        "Daily send limit reached (" + limit + "/day). Try again tomorrow.");
            }
            if (settings.getUsername() == null || settings.getUsername().isBlank()
                    || settings.getPassword() == null || settings.getPassword().isBlank()) {
                return new ActionStatusResponse(false, "Please configure your SMTP username and App Password first.");
            }
        }
        EmailTemplateConfig template = templateService.getOrCreateTemplate(user);
        Optional<RecruiterContact> existingOpt = contactRepo.findByUserIdAndEmailIgnoreCase(
                user.getId(), failedLog.getRecipientEmail());
        RecruiterContact contact = existingOpt.orElseGet(() -> {
            RecruiterContact temp = new RecruiterContact();
            temp.setEmail(failedLog.getRecipientEmail());
            temp.setFirstName(failedLog.getRecipientName() != null ? failedLog.getRecipientName() : "Hiring Team");
            temp.setCompanyName("your organization".equalsIgnoreCase(failedLog.getCompanyName())
                    ? "" : (failedLog.getCompanyName() != null ? failedLog.getCompanyName() : ""));
            return temp;
        });
        contact.setUser(user);
        PreviewResponse rendered = templateService.renderForContact(contact, template);
        Optional<FileSystemResource> resumeOpt = template.isAttachResume()
                ? resumeStorageService.getResumeResource(user.getId())
                : Optional.empty();
        String attachmentName = resumeOpt.map(FileSystemResource::getFilename).orElse(null);

        if (dryRun) {
            saveLog(user, rendered, attachmentName, "SIMULATED", null);
            return new ActionStatusResponse(true,
                    "Simulation Mode is ON: Retry logged as SIMULATED for " + contact.getEmail());
        }
        try {
            JavaMailSenderImpl mailSender = senderFactory.createMailSender(settings);
            dispatchMimeMessage(user, mailSender, settings, rendered, resumeOpt.orElse(null));
            if (existingOpt.isPresent()) {
                contact.setStatus(ContactStatus.SENT);
                contact.setLastSentAt(Instant.now());
                contact.setErrorMessage(null);
                contactRepo.save(contact);
            }
            saveLog(user, rendered, attachmentName, "SENT", null);
            return new ActionStatusResponse(true, "Retry sent successfully to " + contact.getEmail());
        } catch (Exception ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (msg.length() > 950) {
                msg = msg.substring(0, 950);
            }
            if (existingOpt.isPresent()) {
                contact.setStatus(ContactStatus.FAILED);
                contact.setErrorMessage(msg);
                contactRepo.save(contact);
            }
            saveLog(user, rendered, attachmentName, "FAILED", msg);
            return new ActionStatusResponse(false, "Retry failed: " + msg);
        }
    }

    private boolean sendSingleInternal(
            AppUser user,
            RecruiterContact contact,
            PreviewResponse rendered,
            String attachmentName,
            FileSystemResource resumeResource,
            boolean dryRun,
            SmtpSettings settings,
            JavaMailSenderImpl mailSender) {

        if (emailParserService.isBlockedEmail(contact.getEmail(), settings.getBlockedDomains(), user)) {
            contact.setStatus(ContactStatus.SKIPPED);
            contact.setErrorMessage("Blocked: excluded/current company domain after @");
            contactRepo.save(contact);
            return false;
        }

        if (dryRun) {
            // Do not mark contact SENT during simulation so real sends still include it.
            contact.setErrorMessage("Simulated in dry-run mode (not actually sent)");
            contactRepo.save(contact);
            saveLog(user, rendered, attachmentName, "SIMULATED", null);
            return true;
        }

        try {
            dispatchMimeMessage(user, mailSender, settings, rendered, resumeResource);
            contact.setStatus(ContactStatus.SENT);
            contact.setLastSentAt(Instant.now());
            contact.setErrorMessage(null);
            contactRepo.save(contact);
            saveLog(user, rendered, attachmentName, "SENT", null);
            return true;
        } catch (Exception ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (msg.length() > 950) {
                msg = msg.substring(0, 950);
            }
            contact.setStatus(ContactStatus.FAILED);
            contact.setErrorMessage(msg);
            contactRepo.save(contact);
            saveLog(user, rendered, attachmentName, "FAILED", msg);
            return false;
        }
    }

    private void dispatchMimeMessage(
            AppUser user,
            JavaMailSenderImpl mailSender,
            SmtpSettings settings,
            PreviewResponse rendered,
            FileSystemResource resumeResource) throws Exception {

        if (emailParserService.isBlockedEmail(rendered.recipientEmail(), settings.getBlockedDomains(), user)) {
            throw new IllegalStateException("Skipped blocked/current-company domain for recipient: " + rendered.recipientEmail());
        }

        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(
                message, resumeResource != null, StandardCharsets.UTF_8.name());

        String defaultName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : (user.getUsername() != null && !user.getUsername().isBlank() ? user.getUsername() : "Sender");
        String displayName = (settings.getSenderDisplayName() != null && !settings.getSenderDisplayName().isBlank())
                ? settings.getSenderDisplayName()
                : defaultName;

        InternetAddress fromAddress = new InternetAddress(
                settings.getUsername(), displayName, StandardCharsets.UTF_8.name());
        helper.setFrom(fromAddress);
        helper.setReplyTo(fromAddress);
        helper.setTo(rendered.recipientEmail());
        helper.setSubject(rendered.subject());
        helper.setText(rendered.body(), false);

        if (resumeResource != null && resumeResource.exists()) {
            String fileName = resumeResource.getFilename() != null ? resumeResource.getFilename() : "Resume.pdf";
            helper.addAttachment(fileName, resumeResource);
        }

        mailSender.send(message);
    }

    private void saveLog(AppUser user, PreviewResponse rendered, String attachmentName, String status, String error) {
        EmailSendLog log = new EmailSendLog();
        log.setUser(user);
        log.setRecipientEmail(rendered.recipientEmail());
        log.setRecipientName(rendered.resolvedName());
        log.setCompanyName(rendered.resolvedCompany());
        log.setSubject(rendered.subject());
        log.setRenderedBody(rendered.body());
        log.setAttachmentName(attachmentName);
        log.setStatus(status);
        log.setErrorMessage(error);
        log.setSentAt(Instant.now());
        logRepo.save(log);
    }

    public record BatchRunSummary(int total, int sent, int failed, int skipped, String summaryMessage) {
    }
}
