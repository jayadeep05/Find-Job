package com.rajesh.emailsystem;

import com.rajesh.emailsystem.dto.*;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.*;
import com.rajesh.emailsystem.security.TokenService;
import com.rajesh.emailsystem.service.*;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthAndSchedulerServiceTest {

    @Test
    void supportsAdminLoginUserManagementSuspendAndTokenValidation() {
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        SmtpSettingsRepository smtpRepo = Mockito.mock(SmtpSettingsRepository.class);
        EmailTemplateConfigRepository templateRepo = Mockito.mock(EmailTemplateConfigRepository.class);
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        ScheduledCampaignRepository scheduleRepo = Mockito.mock(ScheduledCampaignRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        ResumeStorageService resumeService = Mockito.mock(ResumeStorageService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        TokenService tokenService = new TokenService("test-secret-key-for-unit-tests-123456", 24);

        AppUser admin = new AppUser();
        admin.setId(1L);
        admin.setUsername("admin@demo#");
        admin.setPasswordHash(encoder.encode("test-admin-pass-123"));
        admin.setRole(UserRole.ADMIN);
        admin.setStatus(AccountStatus.ACTIVE);

        when(userRepo.findByUsernameIgnoreCase("admin@demo#")).thenReturn(Optional.of(admin));
        when(smtpRepo.findByUserId(1L)).thenReturn(Optional.empty());

        AuthService authService = new AuthService(
                userRepo, smtpRepo, templateRepo, contactRepo, logRepo, scheduleRepo,
                smtpService, templateService, resumeService, encoder, tokenService);

        LoginResponse login = authService.login(new LoginRequest("admin@demo#", "test-admin-pass-123"));
        assertNotNull(login.token());
        assertEquals(UserRole.ADMIN, login.user().role());
        assertTrue(tokenService.verifyToken(login.token()).isPresent());

        // Create user
        when(userRepo.existsByUsernameIgnoreCase("alice")).thenReturn(false);
        when(userRepo.save(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            if (u.getId() == null) u.setId(2L);
            return u;
        });

        UserProfileDto created = authService.createUser(new AdminUserCreateRequest(
                "alice", "pass1234", "Alice Dev", UserRole.USER, AccountStatus.ACTIVE,
                "Example Inc", "example.com"));
        assertEquals("alice", created.username());
        assertEquals("example.com", created.currentCompanyDomain());
        verify(smtpService, times(2)).getOrCreateEntity(any(AppUser.class));
        verify(templateService, times(2)).getOrCreateTemplate(any(AppUser.class));

        // Suspend blocks login
        AppUser alice = new AppUser();
        alice.setId(2L);
        alice.setUsername("alice");
        alice.setPasswordHash(encoder.encode("pass1234"));
        alice.setRole(UserRole.USER);
        alice.setStatus(AccountStatus.ACTIVE);
        when(userRepo.findById(2L)).thenReturn(Optional.of(alice));
        when(userRepo.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(alice));

        UserProfileDto suspended = authService.setUserStatus(2L, AccountStatus.SUSPENDED, admin);
        assertEquals(AccountStatus.SUSPENDED, suspended.status());
        assertThrows(IllegalStateException.class,
                () -> authService.login(new LoginRequest("alice", "pass1234")));

        // Delete removes owned data
        ActionStatusResponse deleted = authService.deleteUser(2L, admin);
        assertTrue(deleted.success());
        verify(scheduleRepo).deleteByUserId(2L);
        verify(logRepo).deleteByUserId(2L);
        verify(contactRepo).deleteByUserId(2L);
        verify(userRepo).delete(alice);
    }

    @Test
    void createsAndRunsScheduledCampaignsAndSkipsSuspendedOwner() {
        ScheduledCampaignRepository scheduleRepo = Mockito.mock(ScheduledCampaignRepository.class);
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailDispatchService dispatchService = Mockito.mock(EmailDispatchService.class);

        MailSchedulerService scheduler = new MailSchedulerService(scheduleRepo, contactRepo, dispatchService);
        when(scheduleRepo.save(any(ScheduledCampaign.class))).thenAnswer(inv -> {
            ScheduledCampaign s = inv.getArgument(0);
            if (s.getId() == null) s.setId(10L);
            return s;
        });

        AppUser activeUser = new AppUser();
        activeUser.setId(2L);
        activeUser.setUsername("user2");
        activeUser.setStatus(AccountStatus.ACTIVE);

        Instant future = Instant.now().plusSeconds(3600);
        LocalDate importDate = LocalDate.of(2026, 12, 7);
        ScheduleResponse created = scheduler.createSchedule(activeUser, new ScheduleRequest(
                "Morning Batch",
                ScheduleTargetMode.FILTERED_PENDING,
                "Delhi NCR",
                "",
                importDate,
                List.of(),
                25,
                2000,
                ScheduleType.ONE_TIME,
                future,
                null,
                null,
                null,
                "Asia/Kolkata",
                true,
                true
        ));
        assertEquals("Morning Batch", created.scheduleName());
        assertEquals(future, created.nextRunAt());
        assertEquals(importDate, created.datewiseimportFilter());
        assertEquals(ScheduleStatus.ACTIVE, created.status());

        // Verify datewiseimport filter limits runNow targets to matching date
        RecruiterContact matchDate = new RecruiterContact();
        matchDate.setId(101L);
        matchDate.setEmail("hr@match.com");
        matchDate.setLocation("Delhi NCR");
        matchDate.setStatus(ContactStatus.PENDING);
        matchDate.setDatewiseimport(importDate);

        RecruiterContact wrongDate = new RecruiterContact();
        wrongDate.setId(102L);
        wrongDate.setEmail("hr@old.com");
        wrongDate.setLocation("Delhi NCR");
        wrongDate.setStatus(ContactStatus.PENDING);
        wrongDate.setDatewiseimport(LocalDate.of(2026, 12, 4));

        ScheduledCampaign savedSchedule = new ScheduledCampaign();
        savedSchedule.setId(10L);
        savedSchedule.setUser(activeUser);
        savedSchedule.setScheduleName("Morning Batch");
        savedSchedule.setTargetMode(ScheduleTargetMode.FILTERED_PENDING);
        savedSchedule.setLocationFilter("Delhi NCR");
        savedSchedule.setDatewiseimportFilter(importDate);
        savedSchedule.setMaxCount(25);
        savedSchedule.setDelayMs(2000);
        savedSchedule.setDryRunOverride(true);

        when(scheduleRepo.findByIdAndUserId(10L, 2L)).thenReturn(Optional.of(savedSchedule));
        when(scheduleRepo.findById(10L)).thenReturn(Optional.of(savedSchedule));
        when(contactRepo.findByUserIdAndStatusOrderByIdAsc(2L, ContactStatus.PENDING))
                .thenReturn(List.of(matchDate, wrongDate));
        when(dispatchService.tryLockBatch(2L)).thenReturn(true);
        when(dispatchService.executeBatchSync(eq(activeUser), eq(List.of(matchDate)), eq(2000), eq(true)))
                .thenReturn(new EmailDispatchService.BatchRunSummary(1, 1, 0, 0, "Batch finished: 1 sent, 0 failed, 0 skipped."));

        ActionStatusResponse runRes = scheduler.runNow(activeUser, 10L);
        assertTrue(runRes.success());
        verify(dispatchService).executeBatchSync(eq(activeUser), eq(List.of(matchDate)), eq(2000), eq(true));
        assertNotNull(savedSchedule.getLastRunAt());
        assertNotNull(savedSchedule.getLastRunCompletedAt());

        // Suspended owner schedule gets paused instead of dispatching
        AppUser suspendedUser = new AppUser();
        suspendedUser.setId(3L);
        suspendedUser.setUsername("user3");
        suspendedUser.setStatus(AccountStatus.SUSPENDED);

        ScheduledCampaign due = new ScheduledCampaign();
        due.setId(11L);
        due.setUser(suspendedUser);
        due.setScheduleName("Suspended Job");
        due.setScheduleType(ScheduleType.DAILY);
        due.setEnabled(true);
        due.setNextRunAt(Instant.now().minusSeconds(30));

        when(scheduleRepo.findByEnabledTrueAndNextRunAtLessThanEqual(any(Instant.class)))
                .thenReturn(List.of(due));

        scheduler.processDueSchedules();

        assertFalse(due.isEnabled());
        assertEquals(ScheduleStatus.PAUSED, due.getStatus());
        verify(dispatchService, never()).executeBatchSync(eq(suspendedUser), any(), any(), any());
    }

    @Test
    void enforcesSchedulerEdgeCasesAndProtectsRunningSchedules() {
        ScheduledCampaignRepository scheduleRepo = Mockito.mock(ScheduledCampaignRepository.class);
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailDispatchService dispatchService = Mockito.mock(EmailDispatchService.class);
        MailSchedulerService scheduler = new MailSchedulerService(scheduleRepo, contactRepo, dispatchService);

        when(scheduleRepo.save(any(ScheduledCampaign.class))).thenAnswer(inv -> {
            ScheduledCampaign s = inv.getArgument(0);
            if (s.getId() == null) s.setId(20L);
            return s;
        });

        AppUser user = new AppUser();
        user.setId(5L);
        user.setUsername("scheduser");
        user.setStatus(AccountStatus.ACTIVE);

        // Reject past ONE_TIME schedule
        ScheduleRequest pastOneTime = new ScheduleRequest(
                "Past Job", ScheduleTargetMode.ALL_PENDING, "", "", null, List.of(),
                50, 3000, ScheduleType.ONE_TIME, Instant.now().minusSeconds(3600),
                null, null, null, "Asia/Kolkata", true, true);
        assertThrows(IllegalArgumentException.class, () -> scheduler.createSchedule(user, pastOneTime));

        // Reject invalid timezone
        ScheduleRequest badZone = new ScheduleRequest(
                "Bad Zone", ScheduleTargetMode.ALL_PENDING, "", "", null, List.of(),
                50, 3000, ScheduleType.DAILY, null, "09:30", null, null, "Invalid/Zone", true, true);
        assertThrows(IllegalArgumentException.class, () -> scheduler.createSchedule(user, badZone));

        // Clamp maxCount to 500
        ScheduleResponse clamped = scheduler.createSchedule(user, new ScheduleRequest(
                "Big Batch", ScheduleTargetMode.ALL_PENDING, "", "", null, List.of(),
                5000, 3000, ScheduleType.DAILY, null, "09:30", null, null, "Asia/Kolkata", true, true));
        assertEquals(500, clamped.maxCount());

        // Block edit/toggle/delete while RUNNING
        ScheduledCampaign running = new ScheduledCampaign();
        running.setId(30L);
        running.setUser(user);
        running.setScheduleName("In Flight");
        running.setStatus(ScheduleStatus.RUNNING);
        running.setEnabled(true);
        running.setScheduleType(ScheduleType.DAILY);
        when(scheduleRepo.findByIdAndUserId(30L, 5L)).thenReturn(Optional.of(running));

        ScheduleRequest validReq = new ScheduleRequest(
                "In Flight", ScheduleTargetMode.ALL_PENDING, "", "", null, List.of(),
                50, 3000, ScheduleType.DAILY, null, "09:30", null, null, "Asia/Kolkata", true, true);
        assertThrows(IllegalStateException.class, () -> scheduler.updateSchedule(user, 30L, validReq));
        assertThrows(IllegalStateException.class, () -> scheduler.toggleSchedule(user, 30L, false));
        assertThrows(IllegalStateException.class, () -> scheduler.deleteSchedule(user, 30L));

        // Safe parsing of malformed selectedRecruiterIds
        ScheduledCampaign corrupt = new ScheduledCampaign();
        corrupt.setId(31L);
        corrupt.setSelectedRecruiterIds("10, bad, 20, ");
        assertEquals(List.of(10L, 20L), ScheduleResponse.fromEntity(corrupt).selectedRecruiterIds());

        // Manual run on COMPLETED schedule preserves COMPLETED status on success
        ScheduledCampaign completed = new ScheduledCampaign();
        completed.setId(32L);
        completed.setUser(user);
        completed.setScheduleName("Done Once");
        completed.setScheduleType(ScheduleType.ONE_TIME);
        completed.setEnabled(false);
        completed.setStatus(ScheduleStatus.COMPLETED);
        completed.setTargetMode(ScheduleTargetMode.ALL_PENDING);
        completed.setScheduledAt(Instant.now().minusSeconds(600));
        when(scheduleRepo.findByIdAndUserId(32L, 5L)).thenReturn(Optional.of(completed));
        when(scheduleRepo.findById(32L)).thenReturn(Optional.of(completed));
        RecruiterContact pending = new RecruiterContact();
        pending.setId(99L);
        pending.setEmail("hr@example.org");
        pending.setStatus(ContactStatus.PENDING);
        when(contactRepo.findByUserIdAndStatusOrderByIdAsc(5L, ContactStatus.PENDING)).thenReturn(List.of(pending));
        when(dispatchService.tryLockBatch(5L)).thenReturn(true);
        when(dispatchService.executeBatchSync(eq(user), eq(List.of(pending)), any(), any()))
                .thenReturn(new EmailDispatchService.BatchRunSummary(1, 1, 0, 0, "Sent: 1, Failed: 0"));
        scheduler.runNow(user, 32L);
        assertEquals(ScheduleStatus.COMPLETED, completed.getStatus());

        // Aborted scheduled run marks FAILED instead of COMPLETED
        ScheduledCampaign abortedDue = new ScheduledCampaign();
        abortedDue.setId(33L);
        abortedDue.setUser(user);
        abortedDue.setScheduleName("No SMTP");
        abortedDue.setScheduleType(ScheduleType.ONE_TIME);
        abortedDue.setEnabled(true);
        abortedDue.setStatus(ScheduleStatus.ACTIVE);
        abortedDue.setNextRunAt(Instant.now().minusSeconds(10));
        when(scheduleRepo.findByEnabledTrueAndNextRunAtLessThanEqual(any(Instant.class)))
                .thenReturn(List.of(abortedDue));
        when(scheduleRepo.findById(33L)).thenReturn(Optional.of(abortedDue));
        when(dispatchService.executeBatchSync(eq(user), eq(List.of(pending)), any(), any()))
                .thenReturn(new EmailDispatchService.BatchRunSummary(1, 0, 1, 0, "Aborted: SMTP username or App Password is not configured."));
        scheduler.processDueSchedules();
        assertEquals(ScheduleStatus.FAILED, abortedDue.getStatus());
        assertFalse(abortedDue.isEnabled());
        assertNull(abortedDue.getNextRunAt());
    }

    @Test
    void revokesTokenAfterPasswordChangeAndSyncsExactBlockedDomainTokens() {
        TokenService tokenService = new TokenService("test-secret-key-for-unit-tests-123456", 24);
        AppUser user = new AppUser();
        user.setId(9L);
        user.setUsername("bob");
        user.setPasswordHash("$2a$10$oldhashvalue0000000000000000000000000000000000");

        String token = tokenService.issueToken(user);
        TokenService.TokenClaims claims = tokenService.verifyToken(token).orElseThrow();
        assertTrue(tokenService.matchesPasswordVersion(claims, user));

        user.setPasswordHash("$2a$10$newhashvalue0000000000000000000000000000000000");
        assertFalse(tokenService.matchesPasswordVersion(claims, user));

        // Exact token sync: "myacme.com" must not block adding "acme.com"
        AppUserRepository userRepo = Mockito.mock(AppUserRepository.class);
        SmtpSettingsRepository smtpRepo = Mockito.mock(SmtpSettingsRepository.class);
        EmailTemplateConfigRepository templateRepo = Mockito.mock(EmailTemplateConfigRepository.class);
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        EmailSendLogRepository logRepo = Mockito.mock(EmailSendLogRepository.class);
        ScheduledCampaignRepository scheduleRepo = Mockito.mock(ScheduledCampaignRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        TemplateService templateService = Mockito.mock(TemplateService.class);
        ResumeStorageService resumeService = Mockito.mock(ResumeStorageService.class);

        SmtpSettings existingSmtp = new SmtpSettings();
        existingSmtp.setBlockedDomains("myacme.com");
        user.setCurrentCompanyDomain("acme.com");
        when(userRepo.save(user)).thenReturn(user);
        when(smtpService.getOrCreateEntity(user)).thenReturn(existingSmtp);

        AuthService authService = new AuthService(
                userRepo, smtpRepo, templateRepo, contactRepo, logRepo, scheduleRepo,
                smtpService, templateService, resumeService, new BCryptPasswordEncoder(), tokenService);
        authService.updateOwnProfile(user, new UserSelfProfileUpdateRequest(null, null, "acme.com", null, "Python, Java", "Bengaluru", 4));
        assertEquals("myacme.com, acme.com", existingSmtp.getBlockedDomains());
        assertEquals("Python, Java", user.getTargetRoles());
        assertEquals("Bengaluru", user.getPreferredLocations());
        assertEquals(4, user.getYearsExperience());
    }
}
