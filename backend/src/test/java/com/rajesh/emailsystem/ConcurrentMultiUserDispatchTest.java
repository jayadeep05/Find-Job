package com.rajesh.emailsystem;

import com.rajesh.emailsystem.config.AsyncConfig;
import com.rajesh.emailsystem.dto.PreviewResponse;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.AppUserRepository;
import com.rajesh.emailsystem.repository.EmailSendLogRepository;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.repository.ScheduledCampaignRepository;
import com.rajesh.emailsystem.service.*;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConcurrentMultiUserDispatchTest {

    private AppUser makeUser(Long id, String username) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setUsername(username);
        u.setFullName(username);
        u.setRole(UserRole.USER);
        u.setStatus(AccountStatus.ACTIVE);
        return u;
    }

    private SmtpSettings makeSmtp(AppUser user) {
        SmtpSettings s = new SmtpSettings();
        s.setId(user.getId());
        s.setUser(user);
        s.setHost("smtp.example.com");
        s.setPort(587);
        s.setUsername(user.getUsername());
        s.setPassword("secret");
        s.setDryRunMode(false);
        s.setBlockedDomains("blocked.example");
        return s;
    }

    private RecruiterContact makeContact(AppUser user, String email) {
        RecruiterContact c = new RecruiterContact();
        c.setUser(user);
        c.setEmail(email);
        c.setFirstName("Recruiter");
        c.setCompanyName("OtherCo");
        c.setStatus(ContactStatus.PENDING);
        return c;
    }

    @Test
    void multiUserManualBatchesRunTrulyInParallelWhileSameUserLockStaysExclusive() throws Exception {
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user1 = makeUser(10L, "user1@example.com");
        AppUser user2 = makeUser(20L, "user2@example.com");
        when(userRepo.findById(10L)).thenReturn(Optional.of(user1));
        when(userRepo.findById(20L)).thenReturn(Optional.of(user2));

        SmtpSettings smtp1 = makeSmtp(user1);
        SmtpSettings smtp2 = makeSmtp(user2);
        when(smtpSettingsService.getOrCreateEntity(user1)).thenReturn(smtp1);
        when(smtpSettingsService.getOrCreateEntity(user2)).thenReturn(smtp2);

        EmailTemplateConfig tpl = new EmailTemplateConfig();
        tpl.setAttachResume(false);
        when(templateService.getOrCreateTemplate(any(AppUser.class))).thenReturn(tpl);
        when(resumeStorageService.getResumeResource(anyLong())).thenReturn(Optional.empty());
        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subject", "Body");
                });

        CyclicBarrier parallelSendBarrier = new CyclicBarrier(2);
        Set<String> workerThreads = ConcurrentHashMap.newKeySet();
        AtomicInteger sentCount = new AtomicInteger();

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        doAnswer(inv -> {
            workerThreads.add(Thread.currentThread().getName());
            // Will time out unless both users enter send() concurrently on separate threads.
            parallelSendBarrier.await(5, TimeUnit.SECONDS);
            sentCount.incrementAndGet();
            return null;
        }).when(mockSender).send(any(MimeMessage.class));
        when(senderFactory.createMailSender(any(SmtpSettings.class))).thenReturn(mockSender);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);

        AsyncConfig asyncConfig = new AsyncConfig();
        ThreadPoolTaskExecutor emailExecutor = (ThreadPoolTaskExecutor) asyncConfig.emailTaskExecutor();
        try {
            assertTrue(dispatchService.tryLockBatch(10L));
            assertFalse(dispatchService.tryLockBatch(10L), "Same user must not start a second concurrent batch");
            assertTrue(dispatchService.tryLockBatch(20L), "Different user must acquire independent lock");

            CountDownLatch doneLatch = new CountDownLatch(2);
            emailExecutor.execute(() -> {
                try {
                    dispatchService.executeBatchSync(user1, List.of(makeContact(user1, "hr1@co.org")), 0, false);
                } finally {
                    doneLatch.countDown();
                }
            });
            emailExecutor.execute(() -> {
                try {
                    dispatchService.executeBatchSync(user2, List.of(makeContact(user2, "hr2@co.org")), 0, false);
                } finally {
                    doneLatch.countDown();
                }
            });

            assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "Both concurrent user batches should complete");
            assertEquals(2, sentCount.get());
            assertEquals(2, workerThreads.size(), "Two users must execute on two distinct threads");
            assertTrue(dispatchService.tryLockBatch(10L), "Lock should be released once User 1 batch completes");
            dispatchService.releaseBatchLock(10L);
        } finally {
            emailExecutor.shutdown();
        }
    }

    @Test
    void multiUserScheduledRunsExecuteInParallelPreventDoubleTriggerAndRecoverStaleRuns() throws Exception {
        ScheduledCampaignRepository scheduleRepo = Mockito.mock(ScheduledCampaignRepository.class);
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        SmtpSettingsService smtpSettingsService = Mockito.mock(SmtpSettingsService.class);
        DynamicMailSenderFactory senderFactory = Mockito.mock(DynamicMailSenderFactory.class);
        ResumeStorageService resumeStorageService = Mockito.mock(ResumeStorageService.class);
        EmailParserService emailParserService = new EmailParserService();

        AppUser user1 = makeUser(101L, "sched1@example.com");
        AppUser user2 = makeUser(202L, "sched2@example.com");
        when(userRepo.findById(101L)).thenReturn(Optional.of(user1));
        when(userRepo.findById(202L)).thenReturn(Optional.of(user2));

        SmtpSettings smtp1 = makeSmtp(user1);
        SmtpSettings smtp2 = makeSmtp(user2);
        when(smtpSettingsService.getOrCreateEntity(user1)).thenReturn(smtp1);
        when(smtpSettingsService.getOrCreateEntity(user2)).thenReturn(smtp2);

        EmailTemplateConfig tpl = new EmailTemplateConfig();
        tpl.setAttachResume(false);
        when(templateService.getOrCreateTemplate(any(AppUser.class))).thenReturn(tpl);
        when(resumeStorageService.getResumeResource(anyLong())).thenReturn(Optional.empty());
        when(templateService.renderForContact(any(RecruiterContact.class), any(EmailTemplateConfig.class)))
                .thenAnswer(inv -> {
                    RecruiterContact c = inv.getArgument(0);
                    return new PreviewResponse(c.getEmail(), c.getFirstName(), c.getCompanyName(), "Subject", "Body");
                });

        CyclicBarrier scheduleBarrier = new CyclicBarrier(2);
        Set<String> scheduleThreads = ConcurrentHashMap.newKeySet();
        CountDownLatch finishedLatch = new CountDownLatch(2);

        JavaMailSenderImpl mockSender = Mockito.mock(JavaMailSenderImpl.class);
        when(mockSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        doAnswer(inv -> {
            scheduleThreads.add(Thread.currentThread().getName());
            scheduleBarrier.await(5, TimeUnit.SECONDS);
            return null;
        }).when(mockSender).send(any(MimeMessage.class));
        when(senderFactory.createMailSender(any(SmtpSettings.class))).thenReturn(mockSender);

        EmailDispatchService dispatchService = new EmailDispatchService(
                contactRepo, logRepo, userRepo, templateService, smtpSettingsService,
                senderFactory, resumeStorageService, emailParserService);

        ScheduledCampaign s1 = new ScheduledCampaign();
        s1.setId(1L);
        s1.setUser(user1);
        s1.setScheduleName("U1 OneTime");
        s1.setScheduleType(ScheduleType.ONE_TIME);
        s1.setTimeOfDay("09:00");
        s1.setZoneId("Asia/Kolkata");
        s1.setDelayMs(0);
        s1.setEnabled(true);
        s1.setStatus(ScheduleStatus.ACTIVE);
        s1.setNextRunAt(Instant.now().minusSeconds(30));

        ScheduledCampaign s2 = new ScheduledCampaign();
        s2.setId(2L);
        s2.setUser(user2);
        s2.setScheduleName("U2 OneTime");
        s2.setScheduleType(ScheduleType.ONE_TIME);
        s2.setTimeOfDay("09:00");
        s2.setZoneId("Asia/Kolkata");
        s2.setDelayMs(0);
        s2.setEnabled(true);
        s2.setStatus(ScheduleStatus.ACTIVE);
        s2.setNextRunAt(Instant.now().minusSeconds(30));

        List<ScheduledCampaign> allSchedules = List.of(s1, s2);
        when(scheduleRepo.findById(1L)).thenReturn(Optional.of(s1));
        when(scheduleRepo.findById(2L)).thenReturn(Optional.of(s2));
        when(scheduleRepo.findByEnabledTrueAndNextRunAtLessThanEqual(any(Instant.class)))
                .thenAnswer(inv -> {
                    Instant cutoff = inv.getArgument(0);
                    return allSchedules.stream()
                            .filter(s -> s.isEnabled() && s.getNextRunAt() != null && !s.getNextRunAt().isAfter(cutoff))
                            .toList();
                });

        when(scheduleRepo.save(any(ScheduledCampaign.class))).thenAnswer(inv -> {
            ScheduledCampaign saved = inv.getArgument(0);
            if (saved.getStatus() == ScheduleStatus.COMPLETED || saved.getStatus() == ScheduleStatus.FAILED) {
                finishedLatch.countDown();
            }
            return saved;
        });

        when(contactRepo.findByUserIdAndStatusOrderByIdAsc(101L, ContactStatus.PENDING))
                .thenReturn(List.of(makeContact(user1, "hr1@alpha.org")));
        when(contactRepo.findByUserIdAndStatusOrderByIdAsc(202L, ContactStatus.PENDING))
                .thenReturn(List.of(makeContact(user2, "hr2@beta.org")));

        AsyncConfig asyncConfig = new AsyncConfig();
        ThreadPoolTaskExecutor scheduleExecutor = (ThreadPoolTaskExecutor) asyncConfig.scheduleTaskExecutor();
        try {
            MailSchedulerService schedulerService = new MailSchedulerService(
                    scheduleRepo, contactRepo, dispatchService, scheduleExecutor);

            schedulerService.processDueSchedules();
            // Simulate an immediate overlapping scheduler tick while both runs are in flight.
            schedulerService.processDueSchedules();

            assertTrue(finishedLatch.await(10, TimeUnit.SECONDS), "Both scheduled runs should complete in parallel");
            assertEquals(2, scheduleThreads.size(), "Two due user schedules must run on distinct executor threads");
            assertEquals(ScheduleStatus.COMPLETED, s1.getStatus());
            assertEquals(ScheduleStatus.COMPLETED, s2.getStatus());
            verify(mockSender, times(2)).send(any(MimeMessage.class));

            // Test crash recovery of stale RUNNING schedules
            ScheduledCampaign staleDaily = new ScheduledCampaign();
            staleDaily.setId(3L);
            staleDaily.setUser(user1);
            staleDaily.setScheduleName("Stale Daily");
            staleDaily.setScheduleType(ScheduleType.DAILY);
            staleDaily.setTimeOfDay("10:00");
            staleDaily.setZoneId("Asia/Kolkata");
            staleDaily.setEnabled(true);
            staleDaily.setStatus(ScheduleStatus.RUNNING);
            when(scheduleRepo.findByStatus(ScheduleStatus.RUNNING)).thenReturn(List.of(staleDaily));

            schedulerService.recoverStaleRunningSchedules();
            assertEquals(ScheduleStatus.ACTIVE, staleDaily.getStatus());
            assertNotNull(staleDaily.getNextRunAt());
        } finally {
            scheduleExecutor.shutdown();
        }
    }
}
