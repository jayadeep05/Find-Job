package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.*;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.ContactStatus;
import com.rajesh.emailsystem.model.EmailSendLog;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.EmailSendLogRepository;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.EmailDispatchService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/campaign")
public class CampaignController {

    private final EmailDispatchService dispatchService;
    private final RecruiterContactRepository contactRepo;
    private final EmailSendLogRepository logRepo;
    private final CurrentUserService currentUserService;

    public CampaignController(
            EmailDispatchService dispatchService,
            RecruiterContactRepository contactRepo,
            EmailSendLogRepository logRepo,
            CurrentUserService currentUserService) {
        this.dispatchService = dispatchService;
        this.contactRepo = contactRepo;
        this.logRepo = logRepo;
        this.currentUserService = currentUserService;
    }

    @GetMapping("/stats")
    public DashboardStatsResponse getStats() {
        AppUser user = currentUserService.requireCurrentUser();
        Long uid = user.getId();
        java.time.Instant followUpCutoff = java.time.Instant.now().minus(java.time.Duration.ofDays(5));
        return new DashboardStatsResponse(
                contactRepo.countByUserId(uid),
                contactRepo.countByUserIdAndStatus(uid, ContactStatus.PENDING),
                contactRepo.countByUserIdAndStatus(uid, ContactStatus.SENT),
                contactRepo.countByUserIdAndStatus(uid, ContactStatus.FAILED),
                contactRepo.countByUserIdAndStatus(uid, ContactStatus.SKIPPED),
                logRepo.countByUserId(uid),
                dispatchService.getSentTodayCount(uid),
                dispatchService.getDailySendLimit(),
                contactRepo.countByUserIdAndStatusAndLastSentAtLessThanEqual(uid, ContactStatus.SENT, followUpCutoff)
        );
    }

    @PostMapping("/send-batch")
    public ResponseEntity<ActionStatusResponse> sendBatch(@RequestBody SendBatchRequest request) {
        AppUser user = currentUserService.requireCurrentUser();
        List<RecruiterContact> targets = dispatchService.resolveBatchTargets(user, request);
        if (targets.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(new ActionStatusResponse(false, "No matching recruiter contacts to send."));
        }
        if (!dispatchService.tryLockBatch(user.getId())) {
            return ResponseEntity.status(409)
                    .body(new ActionStatusResponse(false, "Another email batch is currently running for your account."));
        }
        try {
            dispatchService.executeBatchAsync(user, targets, request.delayMs(), request.dryRunOverride(), request.templateId());
        } catch (Exception ex) {
            dispatchService.releaseBatchLock(user.getId());
            throw ex;
        }
        return ResponseEntity.accepted()
                .body(new ActionStatusResponse(true, "Started batch sending for " + targets.size() + " contacts."));
    }

    @PostMapping("/send-test")
    public ActionStatusResponse sendTestEmail(@Valid @RequestBody SendTestEmailRequest request) {
        AppUser user = currentUserService.requireCurrentUser();
        return dispatchService.sendTestEmail(user, request);
    }

    @GetMapping("/progress")
    public BatchProgressResponse getProgress() {
        AppUser user = currentUserService.requireCurrentUser();
        return dispatchService.getProgress(user.getId());
    }

    @PostMapping("/cancel")
    public ActionStatusResponse cancelBatch() {
        AppUser user = currentUserService.requireCurrentUser();
        return dispatchService.requestCancel(user.getId());
    }

    @GetMapping("/logs")
    public List<EmailSendLog> getLogs() {
        AppUser user = currentUserService.requireCurrentUser();
        return logRepo.findTop500ByUserIdOrderBySentAtDesc(user.getId());
    }

    @DeleteMapping("/logs")
    @Transactional
    public ActionStatusResponse clearLogs() {
        AppUser user = currentUserService.requireCurrentUser();
        logRepo.deleteByUserId(user.getId());
        return new ActionStatusResponse(true, "Cleared your send logs.");
    }

    @PostMapping("/logs/{id}/retry")
    public ActionStatusResponse retryFailedLog(@PathVariable Long id) {
        AppUser user = currentUserService.requireCurrentUser();
        return dispatchService.retryFailedLog(user, id);
    }
}
