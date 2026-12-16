package com.rajesh.emailsystem;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.dto.PreviewResponse;
import com.rajesh.emailsystem.dto.SendTestEmailRequest;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.AppUserRepository;
import com.rajesh.emailsystem.repository.EmailSendLogRepository;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.service.*;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.List;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailDispatchServiceTest {

    @Test
    void skipsAlwaysBlockedAndUsersCurrentCompanyInBothBatchAndTestMail() {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService("blocked.example");

        AppUser user = new AppUser();
        user.setId(2L);
        user.setUsername("alex@example.com");
        user.setFullName("Alex");
        user.setRole(UserRole.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setCurrentCompany("Acme Corp");
        user.setCurrentCompanyDomain("acmecorp.com");
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));

        SmtpSettings settings = new SmtpSettings();
        settings.setId(2L);
        settings.setUser(user);
        settings.setHost("smtp.example.com");
        settings.setPort(587);
        settings.setUsername("alex@example.com");
        settings.setPassword("secret");
        settings.setDryRunMode(false);
        settings.setBlockedDomains("blocked.example");
        when(smtpSettingsService.getOrCreateEntity(user)).thenReturn(settings);

        EmailTemplateConfig template = new EmailTemplateConfig();
        template.setAttachResume(false);
        when(templateService.getOrCreateTemplate(user)).thenReturn(template);
        when(resumeStorageService.getResumeResource(2L)).thenReturn(Optional.empty());

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        when(senderFactory.createMailSender(settings)).thenReturn(mockSender);

        RecruiterContact blockedGlobal = new RecruiterContact();
        blockedGlobal.setEmail("hr@blocked.example");
        blockedGlobal.setStatus(ContactStatus.PENDING);

        RecruiterContact blockedCurrentCompany = new RecruiterContact();
        blockedCurrentCompany.setEmail("talent@acmecorp.com");
        blockedCurrentCompany.setStatus(ContactStatus.PENDING);

        RecruiterContact allowed = new RecruiterContact();
        allowed.setEmail("hr@othercompany.org");
        allowed.setFirstName("Priya");
        allowed.setCompanyName("Othercompany");
        allowed.setStatus(ContactStatus.PENDING);

        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subj", "Body");
                });

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);

        dispatchService.executeBatchSync(user, List.of(blockedGlobal, blockedCurrentCompany, allowed), 0, false);

        assertEquals(ContactStatus.SKIPPED, blockedGlobal.getStatus());
        assertEquals(ContactStatus.SKIPPED, blockedCurrentCompany.getStatus());
        assertEquals(ContactStatus.SENT, allowed.getStatus());
        verify(mockSender, times(1)).send(any(MimeMessage.class));
        verify(logRepo, times(1)).save(any());

        ActionStatusResponse testGlobal = dispatchService.sendTestEmail(
                user, new SendTestEmailRequest("jobs@sub.blocked.example", "HR", "Blocked Example"));
        assertFalse(testGlobal.success());
        assertTrue(testGlobal.message().contains("Blocked"));

        ActionStatusResponse testOwnCompany = dispatchService.sendTestEmail(
                user, new SendTestEmailRequest("hr@acmecorp.com", "HR", "Acme Corp"));
        assertFalse(testOwnCompany.success());
        assertTrue(testOwnCompany.message().contains("Blocked"));

        verify(mockSender, times(1)).send(any(MimeMessage.class));
    }

    @Test
    void dryRunLogsSimulatedWithoutMarkingPendingContactAsSent() {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user = new AppUser();
        user.setId(4L);
        user.setUsername("sim@example.com");
        user.setStatus(AccountStatus.ACTIVE);
        when(userRepo.findById(4L)).thenReturn(Optional.of(user));

        SmtpSettings settings = new SmtpSettings();
        settings.setDryRunMode(true);
        settings.setBlockedDomains("");
        when(smtpSettingsService.getOrCreateEntity(user)).thenReturn(settings);

        EmailTemplateConfig tpl = new EmailTemplateConfig();
        tpl.setAttachResume(false);
        when(templateService.getOrCreateTemplate(user)).thenReturn(tpl);
        when(resumeStorageService.getResumeResource(4L)).thenReturn(Optional.empty());
        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subj", "Body");
                });

        RecruiterContact contact = new RecruiterContact();
        contact.setEmail("hr@targetco.org");
        contact.setStatus(ContactStatus.PENDING);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);

        dispatchService.executeBatchSync(user, List.of(contact), 0, true);

        assertEquals(ContactStatus.PENDING, contact.getStatus());
        assertNull(contact.getLastSentAt());
        verify(logRepo, times(1)).save(argThat(l -> "SIMULATED".equals(l.getStatus())));
        verify(senderFactory, never()).createMailSender(any());
    }

    @Test
    void enforcesDailySendLimitAndLeavesRemainingContactsPending() {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user = new AppUser();
        user.setId(7L);
        user.setUsername("cap@example.com");
        user.setStatus(AccountStatus.ACTIVE);
        when(userRepo.findById(7L)).thenReturn(Optional.of(user));
        when(logRepo.countByUserIdAndStatusAndSentAtGreaterThanEqual(eq(7L), eq("SENT"), any())).thenReturn(1L);

        SmtpSettings settings = new SmtpSettings();
        settings.setHost("smtp.example.com");
        settings.setPort(587);
        settings.setUsername("cap@example.com");
        settings.setPassword("secret");
        settings.setDryRunMode(false);
        settings.setBlockedDomains("");
        when(smtpSettingsService.getOrCreateEntity(user)).thenReturn(settings);

        EmailTemplateConfig tpl = new EmailTemplateConfig();
        tpl.setAttachResume(false);
        when(templateService.getOrCreateTemplate(user)).thenReturn(tpl);
        when(resumeStorageService.getResumeResource(7L)).thenReturn(Optional.empty());
        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subj", "Body");
                });

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        when(senderFactory.createMailSender(settings)).thenReturn(mockSender);

        RecruiterContact first = new RecruiterContact();
        first.setEmail("a@targetco.org");
        first.setStatus(ContactStatus.PENDING);

        RecruiterContact second = new RecruiterContact();
        second.setEmail("b@targetco.org");
        second.setStatus(ContactStatus.PENDING);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);
        dispatchService.setDailySendLimit(2);

        EmailDispatchService.BatchRunSummary summary = dispatchService.executeBatchSync(
                user, List.of(first, second), 0, false);

        assertEquals(ContactStatus.SENT, first.getStatus());
        assertEquals(ContactStatus.PENDING, second.getStatus());
        assertEquals(1, summary.sent());
        assertTrue(summary.summaryMessage().contains("Daily send limit reached (2/day)"));
        verify(mockSender, times(1)).send(any(MimeMessage.class));
    }

    @Test
    void retriesFailedLogRespectingSimulationAndUpdatesContactOnLiveSend() {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user = new AppUser();
        user.setId(8L);
        user.setUsername("retry@example.com");
        user.setStatus(AccountStatus.ACTIVE);

        SmtpSettings settings = new SmtpSettings();
        settings.setHost("smtp.example.com");
        settings.setPort(587);
        settings.setUsername("retry@example.com");
        settings.setPassword("secret");
        settings.setDryRunMode(false);
        settings.setBlockedDomains("");
        when(smtpSettingsService.getOrCreateEntity(user)).thenReturn(settings);

        EmailTemplateConfig tpl = new EmailTemplateConfig();
        tpl.setAttachResume(false);
        when(templateService.getOrCreateTemplate(user)).thenReturn(tpl);
        when(resumeStorageService.getResumeResource(8L)).thenReturn(Optional.empty());
        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subj", "Body");
                });

        EmailSendLog failedLog = new EmailSendLog();
        failedLog.setId(99L);
        failedLog.setUser(user);
        failedLog.setRecipientEmail("hr@retryco.org");
        failedLog.setRecipientName("Priya");
        failedLog.setCompanyName("RetryCo");
        failedLog.setStatus("FAILED");
        when(logRepo.findByIdAndUserId(99L, 8L)).thenReturn(Optional.of(failedLog));

        RecruiterContact contact = new RecruiterContact();
        contact.setEmail("hr@retryco.org");
        contact.setStatus(ContactStatus.FAILED);
        when(contactRepo.findByUserIdAndEmailIgnoreCase(8L, "hr@retryco.org")).thenReturn(Optional.of(contact));

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        when(senderFactory.createMailSender(settings)).thenReturn(mockSender);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);

        ActionStatusResponse res = dispatchService.retryFailedLog(user, 99L);
        assertTrue(res.success());
        assertEquals(ContactStatus.SENT, contact.getStatus());
        verify(mockSender, times(1)).send(any(MimeMessage.class));
        verify(logRepo, times(1)).save(argThat(l -> "SENT".equals(l.getStatus())));
    }

    @Test
    void skipsDoNotContactAndAppliesSavedTemplateOverride() {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        com.rajesh.emailsystem.repository.SavedEmailTemplateRepository savedTplRepo =
                Mockito.mock(com.rajesh.emailsystem.repository.SavedEmailTemplateRepository.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user = new AppUser();
        user.setId(9L);
        user.setUsername("multi@example.com");
        user.setStatus(AccountStatus.ACTIVE);
        when(userRepo.findById(9L)).thenReturn(Optional.of(user));

        SmtpSettings settings = new SmtpSettings();
        settings.setHost("smtp.example.com");
        settings.setPort(587);
        settings.setUsername("multi@example.com");
        settings.setPassword("secret");
        settings.setDryRunMode(false);
        settings.setBlockedDomains("");
        when(smtpSettingsService.getOrCreateEntity(user)).thenReturn(settings);

        SavedEmailTemplate followUp = new SavedEmailTemplate();
        followUp.setId(55L);
        followUp.setTemplateName("Follow-Up");
        followUp.setSubjectTemplate("Follow up {{name}}");
        followUp.setBodyTemplate("Checking in");
        followUp.setAttachResume(false);
        when(savedTplRepo.findByIdAndUserId(55L, 9L)).thenReturn(Optional.of(followUp));

        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    EmailTemplateConfig cfg = inv.getArgument(1);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), cfg.getSubjectTemplate(), cfg.getBodyTemplate());
                });

        RecruiterContact dnc = new RecruiterContact();
        dnc.setEmail("stop@example.org");
        dnc.setStatus(ContactStatus.DO_NOT_CONTACT);

        RecruiterContact target = new RecruiterContact();
        target.setEmail("hr@target.org");
        target.setFirstName("Rina");
        target.setStatus(ContactStatus.SENT);

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        when(senderFactory.createMailSender(settings)).thenReturn(mockSender);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);
        dispatchService.setSavedTemplateRepo(savedTplRepo);

        EmailDispatchService.BatchRunSummary summary = dispatchService.executeBatchSync(
                user, List.of(dnc, target), 0, false, 55L);

        assertEquals(ContactStatus.DO_NOT_CONTACT, dnc.getStatus());
        assertEquals(1, summary.sent());
        assertEquals(1, summary.skipped());
        verify(logRepo).save(argThat(l -> "Follow up {{name}}".equals(l.getSubject())));
    }
}
