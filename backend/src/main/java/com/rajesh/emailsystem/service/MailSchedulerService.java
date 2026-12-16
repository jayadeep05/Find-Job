package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.dto.ScheduleRequest;
import com.rajesh.emailsystem.dto.ScheduleResponse;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.repository.ScheduledCampaignRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executor;

@Service
public class MailSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(MailSchedulerService.class);
    private static final String DEFAULT_ZONE = "Asia/Kolkata";
    private static final int MIN_MAX_COUNT = 1;
    private static final int MAX_MAX_COUNT = 500;
    private static final long ONE_TIME_PAST_GRACE_SECONDS = 60;
    private static final DateTimeFormatter LOG_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");

    private final ScheduledCampaignRepository scheduleRepo;
    private final RecruiterContactRepository contactRepo;
    private final EmailDispatchService dispatchService;
    private final Executor scheduleTaskExecutor;

    public MailSchedulerService(
            ScheduledCampaignRepository scheduleRepo,
            RecruiterContactRepository contactRepo,
            EmailDispatchService dispatchService) {
        this(scheduleRepo, contactRepo, dispatchService, Runnable::run);
    }

    @Autowired
    public MailSchedulerService(
            ScheduledCampaignRepository scheduleRepo,
            RecruiterContactRepository contactRepo,
            EmailDispatchService dispatchService,
            @Qualifier("scheduleTaskExecutor") Executor scheduleTaskExecutor) {
        this.scheduleRepo = scheduleRepo;
        this.contactRepo = contactRepo;
        this.dispatchService = dispatchService;
        this.scheduleTaskExecutor = scheduleTaskExecutor;
    }

    public List<ScheduleResponse> listUserSchedules(AppUser user) {
        return scheduleRepo.findByUserIdOrderByIdDesc(user.getId()).stream()
                .map(ScheduleResponse::fromEntity)
                .toList();
    }

    public ScheduleResponse createSchedule(AppUser user, ScheduleRequest req) {
        ScheduledCampaign schedule = new ScheduledCampaign();
        schedule.setUser(user);
        Instant now = Instant.now();
        applyRequest(schedule, req);
        recomputeNextRun(schedule, now, true);
        return ScheduleResponse.fromEntity(scheduleRepo.save(schedule));
    }

    public ScheduleResponse updateSchedule(AppUser user, Long id, ScheduleRequest req) {
        ScheduledCampaign schedule = scheduleRepo.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule not found."));
        if (schedule.getStatus() == ScheduleStatus.RUNNING) {
            throw new IllegalStateException("Cannot edit a schedule while it is currently running. Stop the batch first.");
        }
        Instant now = Instant.now();
        applyRequest(schedule, req);
        recomputeNextRun(schedule, now, true);
        return ScheduleResponse.fromEntity(scheduleRepo.save(schedule));
    }

    public ScheduleResponse toggleSchedule(AppUser user, Long id, boolean enabled) {
        ScheduledCampaign schedule = scheduleRepo.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule not found."));
        if (schedule.getStatus() == ScheduleStatus.RUNNING) {
            throw new IllegalStateException("Cannot pause or resume a schedule while it is currently running.");
        }
        schedule.setEnabled(enabled);
        if (enabled) {
            schedule.setStatus(ScheduleStatus.ACTIVE);
            recomputeNextRun(schedule, Instant.now(), true);
        } else {
            schedule.setStatus(ScheduleStatus.PAUSED);
            schedule.setNextRunAt(null);
        }
        return ScheduleResponse.fromEntity(scheduleRepo.save(schedule));
    }

    public ActionStatusResponse runNow(AppUser user, Long id) {
        ScheduledCampaign schedule = scheduleRepo.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule not found."));
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            return new ActionStatusResponse(false, "Account is suspended. Cannot run schedule.");
        }
        if (schedule.getStatus() == ScheduleStatus.RUNNING) {
            return new ActionStatusResponse(false, "This schedule is already running.");
        }
        List<RecruiterContact> targets = resolveTargets(user, schedule);
        if (targets.isEmpty()) {
            Instant now = Instant.now();
            schedule.setLastRunAt(now);
            schedule.setLastRunCompletedAt(now);
            schedule.setLastRunSummary("0 matching pending contacts.");
            scheduleRepo.save(schedule);
            log.info("[Scheduler] COMPLETE (Manual) | schedule='{}' (id={}) | user='{}' (id={}) | startTime={} | endTime={} | duration=0s | summary=0 matching pending contacts.",
                    schedule.getScheduleName(), schedule.getId(), user.getUsername(), user.getId(),
                    formatLogTime(now, schedule), formatLogTime(now, schedule));
            return new ActionStatusResponse(false, "No matching pending contacts for schedule '" + schedule.getScheduleName() + "'.");
        }
        if (!dispatchService.tryLockBatch(user.getId())) {
            return new ActionStatusResponse(false, "Another email batch is currently running for your account.");
        }
        Instant startTime = Instant.now();
        ScheduleStatus previousStatus = schedule.getStatus();
        schedule.setStatus(ScheduleStatus.RUNNING);
        schedule.setLastRunAt(startTime);
        schedule.setLastRunCompletedAt(null);
        schedule.setLastRunSummary("Running manual run for " + targets.size() + " contact(s)...");
        scheduleRepo.save(schedule);
        log.info("[Scheduler] START (Manual) | schedule='{}' (id={}) | user='{}' (id={}) | targets={} | startTime={}",
                schedule.getScheduleName(), schedule.getId(), user.getUsername(), user.getId(),
                targets.size(), formatLogTime(startTime, schedule));
        try {
            Long scheduleId = schedule.getId();
            Integer delayMs = schedule.getDelayMs();
            Boolean dryRunOverride = schedule.getDryRunOverride();
            scheduleTaskExecutor.execute(() -> runManualScheduleAsync(scheduleId, user, targets, startTime, previousStatus, delayMs, dryRunOverride));
        } catch (Exception ex) {
            dispatchService.releaseBatchLock(user.getId());
            Instant endTime = Instant.now();
            schedule.setStatus(previousStatus != null ? previousStatus : (schedule.isEnabled() ? ScheduleStatus.ACTIVE : ScheduleStatus.PAUSED));
            schedule.setLastRunCompletedAt(endTime);
            schedule.setLastRunSummary("Failed to queue manual run: " + ex.getMessage());
            scheduleRepo.save(schedule);
            log.error("[Scheduler] FAILED (Manual) | schedule='{}' (id={}) | user='{}' (id={}) | startTime={} | endTime={} | error={}",
                    schedule.getScheduleName(), schedule.getId(), user.getUsername(), user.getId(),
                    formatLogTime(startTime, schedule), formatLogTime(endTime, schedule), ex.getMessage(), ex);
            throw ex;
        }
        return new ActionStatusResponse(true,
                "Triggered schedule '" + schedule.getScheduleName() + "' for " + targets.size() + " contact(s).");
    }

    public ActionStatusResponse deleteSchedule(AppUser user, Long id) {
        ScheduledCampaign schedule = scheduleRepo.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule not found."));
        if (schedule.getStatus() == ScheduleStatus.RUNNING) {
            throw new IllegalStateException("Cannot delete a schedule while it is currently running. Stop the batch first.");
        }
        scheduleRepo.delete(schedule);
        return new ActionStatusResponse(true, "Deleted schedule '" + schedule.getScheduleName() + "'.");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverStaleRunningSchedules() {
        List<ScheduledCampaign> stale = scheduleRepo.findByStatus(ScheduleStatus.RUNNING);
        Instant now = Instant.now();
        for (ScheduledCampaign schedule : stale) {
            schedule.setLastRunSummary("Interrupted by application restart.");
            schedule.setLastRunCompletedAt(now);
            if (schedule.getScheduleType() == ScheduleType.ONE_TIME || !schedule.isEnabled()) {
                schedule.setEnabled(false);
                schedule.setStatus(ScheduleStatus.FAILED);
                schedule.setNextRunAt(null);
            } else {
                schedule.setStatus(ScheduleStatus.ACTIVE);
                recomputeNextRun(schedule, now, false);
            }
            scheduleRepo.save(schedule);
        }
    }

    @Scheduled(fixedDelay = 15000)
    public void processDueSchedules() {
        Instant now = Instant.now();
        List<ScheduledCampaign> dueList = scheduleRepo.findByEnabledTrueAndNextRunAtLessThanEqual(now);
        for (ScheduledCampaign schedule : dueList) {
            executeDueSchedule(schedule, now);
        }
    }

    private void executeDueSchedule(ScheduledCampaign schedule, Instant now) {
        if (!schedule.isEnabled() || schedule.getStatus() == ScheduleStatus.RUNNING) {
            return;
        }
        AppUser owner = schedule.getUser();
        if (owner == null || owner.getStatus() == AccountStatus.SUSPENDED) {
            schedule.setEnabled(false);
            schedule.setStatus(ScheduleStatus.PAUSED);
            schedule.setNextRunAt(null);
            schedule.setLastRunAt(now);
            schedule.setLastRunCompletedAt(now);
            schedule.setLastRunSummary("Paused: user account is suspended.");
            scheduleRepo.save(schedule);
            return;
        }

        if (!dispatchService.tryLockBatch(owner.getId())) {
            String delayedMsg = "Delayed: another batch is running for this user.";
            if (!delayedMsg.equals(schedule.getLastRunSummary())) {
                schedule.setLastRunSummary(delayedMsg);
                scheduleRepo.save(schedule);
            }
            return;
        }

        Instant startTime = Instant.now();
        try {
            // Clear nextRunAt and mark RUNNING synchronously so overlapping scheduler ticks cannot double-trigger.
            schedule.setStatus(ScheduleStatus.RUNNING);
            schedule.setLastRunAt(startTime);
            schedule.setLastRunCompletedAt(null);
            schedule.setLastRunSummary("Running scheduled batch...");
            schedule.setNextRunAt(null);
            scheduleRepo.save(schedule);

            log.info("[Scheduler] START | schedule='{}' (id={}) | user='{}' (id={}) | startTime={}",
                    schedule.getScheduleName(), schedule.getId(), owner.getUsername(), owner.getId(),
                    formatLogTime(startTime, schedule));

            Long scheduleId = schedule.getId();
            scheduleTaskExecutor.execute(() -> runDueScheduleAsync(scheduleId, owner, startTime));
        } catch (Exception ex) {
            handleScheduleFailure(schedule, owner, startTime, false, null, ex);
        }
    }

    private void runDueScheduleAsync(Long scheduleId, AppUser owner, Instant startTime) {
        ScheduledCampaign schedule = scheduleRepo.findById(scheduleId).orElse(null);
        if (schedule == null) {
            dispatchService.releaseBatchLock(owner.getId());
            return;
        }
        try {
            List<RecruiterContact> targets = resolveTargets(owner, schedule);
            EmailDispatchService.BatchRunSummary summary;
            if (targets.isEmpty()) {
                dispatchService.releaseBatchLock(owner.getId());
                summary = new EmailDispatchService.BatchRunSummary(0, 0, 0, 0, "0 matching pending contacts.");
            } else {
                summary = dispatchService.executeBatchSync(
                        owner, targets, schedule.getDelayMs(), schedule.getDryRunOverride());
            }

            Instant endTime = Instant.now();
            ScheduledCampaign latest = scheduleRepo.findById(scheduleId).orElse(null);
            if (latest == null) {
                return;
            }
            latest.setLastRunCompletedAt(endTime);
            latest.setLastRunSummary(summary != null ? summary.summaryMessage() : "Scheduled batch completed.");

            boolean completelyFailed = isCompleteFailure(summary);
            if (completelyFailed) {
                latest.setStatus(ScheduleStatus.FAILED);
                if (latest.getScheduleType() == ScheduleType.ONE_TIME || !latest.isEnabled()) {
                    latest.setEnabled(false);
                    latest.setNextRunAt(null);
                } else {
                    recomputeNextRun(latest, endTime, false);
                }
            } else if (latest.getScheduleType() == ScheduleType.ONE_TIME) {
                latest.setEnabled(false);
                latest.setStatus(ScheduleStatus.COMPLETED);
                latest.setNextRunAt(null);
            } else if (latest.isEnabled()) {
                latest.setStatus(ScheduleStatus.ACTIVE);
                recomputeNextRun(latest, endTime, false);
            } else {
                latest.setStatus(ScheduleStatus.PAUSED);
                latest.setNextRunAt(null);
            }
            scheduleRepo.save(latest);

            long durationSec = Math.max(0, Duration.between(startTime, endTime).toSeconds());
            log.info("[Scheduler] COMPLETE | schedule='{}' (id={}) | user='{}' (id={}) | status={} | startTime={} | endTime={} | duration={}s | summary={}",
                    latest.getScheduleName(), latest.getId(), owner.getUsername(), owner.getId(),
                    latest.getStatus(), formatLogTime(startTime, latest), formatLogTime(endTime, latest),
                    durationSec, latest.getLastRunSummary());
        } catch (Exception ex) {
            ScheduledCampaign latest = scheduleRepo.findById(scheduleId).orElse(schedule);
            handleScheduleFailure(latest, owner, startTime, false, null, ex);
        }
    }

    private void runManualScheduleAsync(
            Long scheduleId,
            AppUser owner,
            List<RecruiterContact> targets,
            Instant startTime,
            ScheduleStatus previousStatus,
            Integer delayMs,
            Boolean dryRunOverride) {
        try {
            EmailDispatchService.BatchRunSummary summary = dispatchService.executeBatchSync(
                    owner, targets, delayMs, dryRunOverride);
            Instant endTime = Instant.now();
            ScheduledCampaign latest = scheduleRepo.findById(scheduleId).orElse(null);
            if (latest == null) {
                return;
            }
            boolean completelyFailed = isCompleteFailure(summary);
            if (completelyFailed) {
                latest.setStatus(ScheduleStatus.FAILED);
            } else if (latest.isEnabled()) {
                latest.setStatus(ScheduleStatus.ACTIVE);
            } else if (previousStatus == ScheduleStatus.COMPLETED) {
                latest.setStatus(ScheduleStatus.COMPLETED);
            } else {
                latest.setStatus(ScheduleStatus.PAUSED);
            }
            latest.setLastRunCompletedAt(endTime);
            latest.setLastRunSummary(summary != null ? summary.summaryMessage() : "Manual run completed.");
            scheduleRepo.save(latest);

            long durationSec = Math.max(0, Duration.between(startTime, endTime).toSeconds());
            log.info("[Scheduler] COMPLETE (Manual) | schedule='{}' (id={}) | user='{}' (id={}) | status={} | startTime={} | endTime={} | duration={}s | summary={}",
                    latest.getScheduleName(), latest.getId(), owner.getUsername(), owner.getId(),
                    latest.getStatus(), formatLogTime(startTime, latest), formatLogTime(endTime, latest),
                    durationSec, latest.getLastRunSummary());
        } catch (Exception ex) {
            dispatchService.releaseBatchLock(owner.getId());
            ScheduledCampaign latest = scheduleRepo.findById(scheduleId).orElse(null);
            if (latest != null) {
                handleScheduleFailure(latest, owner, startTime, true, previousStatus, ex);
            }
        }
    }

    private boolean isCompleteFailure(EmailDispatchService.BatchRunSummary summary) {
        if (summary == null) {
            return false;
        }
        String msg = summary.summaryMessage() != null ? summary.summaryMessage() : "";
        return msg.startsWith("Aborted:") || (summary.sent() == 0 && summary.failed() > 0);
    }

    private void handleScheduleFailure(
            ScheduledCampaign schedule,
            AppUser owner,
            Instant startTime,
            boolean manual,
            ScheduleStatus previousStatus,
            Exception ex) {
        dispatchService.releaseBatchLock(owner.getId());
        Instant endTime = Instant.now();
        schedule.setStatus(ScheduleStatus.FAILED);
        schedule.setLastRunCompletedAt(endTime);
        schedule.setLastRunSummary((manual ? "Manual run failed: " : "Failed: ") + ex.getMessage());
        if (!manual) {
            if (schedule.getScheduleType() == ScheduleType.ONE_TIME) {
                schedule.setEnabled(false);
                schedule.setNextRunAt(null);
            } else {
                recomputeNextRun(schedule, endTime, false);
            }
        }
        scheduleRepo.save(schedule);
        log.error("[Scheduler] FAILED{} | schedule='{}' (id={}) | user='{}' (id={}) | startTime={} | endTime={} | error={}",
                manual ? " (Manual)" : "", schedule.getScheduleName(), schedule.getId(),
                owner.getUsername(), owner.getId(),
                formatLogTime(startTime, schedule), formatLogTime(endTime, schedule), ex.getMessage(), ex);
    }

    private String formatLogTime(Instant instant, ScheduledCampaign schedule) {
        ZoneId zone = resolveZoneLenient(schedule != null ? schedule.getZoneId() : DEFAULT_ZONE);
        return ZonedDateTime.ofInstant(instant, zone).format(LOG_TIME_FORMAT);
    }

    private List<RecruiterContact> resolveTargets(AppUser user, ScheduledCampaign schedule) {
        List<RecruiterContact> candidates;
        if (schedule.getTargetMode() == ScheduleTargetMode.SELECTED_IDS
                && schedule.getSelectedRecruiterIds() != null
                && !schedule.getSelectedRecruiterIds().isBlank()) {
            List<Long> ids = Arrays.stream(schedule.getSelectedRecruiterIds().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(MailSchedulerService::parseIdSafely)
                    .filter(Objects::nonNull)
                    .toList();
            candidates = ids.isEmpty()
                    ? List.of()
                    : contactRepo.findByUserIdAndIdIn(user.getId(), ids).stream()
                            .filter(c -> c.getStatus() == ContactStatus.PENDING)
                            .sorted(Comparator.comparing(RecruiterContact::getId, Comparator.nullsLast(Long::compareTo)))
                            .toList();
        } else {
            candidates = contactRepo.findByUserIdAndStatusOrderByIdAsc(user.getId(), ContactStatus.PENDING);
        }

        String locFilter = schedule.getLocationFilter() != null ? schedule.getLocationFilter().trim().toLowerCase(Locale.ROOT) : "";
        String catFilter = schedule.getJobCategoryFilter() != null ? schedule.getJobCategoryFilter().trim().toLowerCase(Locale.ROOT) : "";
        LocalDate dateFilter = schedule.getDatewiseimportFilter();

        List<RecruiterContact> filtered = candidates.stream()
                .filter(c -> dateFilter == null || dateFilter.equals(c.getDatewiseimport()))
                .filter(c -> schedule.getTargetMode() != ScheduleTargetMode.FILTERED_PENDING
                        || ((locFilter.isEmpty() || (c.getLocation() != null && c.getLocation().toLowerCase(Locale.ROOT).contains(locFilter)))
                        && (catFilter.isEmpty() || (c.getJobCategory() != null && c.getJobCategory().toLowerCase(Locale.ROOT).contains(catFilter)))))
                .toList();

        Integer maxCount = schedule.getMaxCount();
        if (maxCount != null && maxCount > 0 && filtered.size() > maxCount) {
            return filtered.subList(0, maxCount);
        }
        return filtered;
    }

    private void applyRequest(ScheduledCampaign s, ScheduleRequest req) {
        s.setScheduleName(req.scheduleName().trim());
        s.setTargetMode(req.targetMode() != null ? req.targetMode() : ScheduleTargetMode.ALL_PENDING);
        s.setLocationFilter(req.locationFilter() != null ? req.locationFilter().trim() : "");
        s.setJobCategoryFilter(req.jobCategoryFilter() != null ? req.jobCategoryFilter().trim() : "");
        s.setDatewiseimportFilter(req.datewiseimportFilter());
        if (req.selectedRecruiterIds() != null && !req.selectedRecruiterIds().isEmpty()) {
            s.setSelectedRecruiterIds(req.selectedRecruiterIds().stream()
                    .filter(Objects::nonNull)
                    .distinct()
                    .map(String::valueOf)
                    .reduce((a, b) -> a + "," + b)
                    .orElse(""));
        } else {
            s.setSelectedRecruiterIds("");
        }
        int maxCount = req.maxCount() != null && req.maxCount() > 0 ? req.maxCount() : 50;
        s.setMaxCount(Math.max(MIN_MAX_COUNT, Math.min(maxCount, MAX_MAX_COUNT)));
        int delay = req.delayMs() != null ? req.delayMs() : 3000;
        s.setDelayMs(Math.max(500, Math.min(delay, 60000)));
        s.setScheduleType(req.scheduleType() != null ? req.scheduleType() : ScheduleType.DAILY);
        s.setScheduledAt(req.scheduledAt());
        s.setTimeOfDay(req.timeOfDay() != null && !req.timeOfDay().isBlank() ? req.timeOfDay().trim() : "09:30");
        s.setDaysOfWeek(req.daysOfWeek() != null && !req.daysOfWeek().isBlank()
                ? req.daysOfWeek().trim().toUpperCase(Locale.ROOT)
                : "MON,TUE,WED,THU,FRI");
        s.setCronExpression(req.cronExpression() != null ? req.cronExpression().trim() : "");
        s.setZoneId(resolveZoneStrict(req.zoneId()).getId());
        s.setDryRunOverride(req.dryRunOverride());
        boolean enabled = req.enabled() == null || req.enabled();
        s.setEnabled(enabled);
        s.setStatus(enabled ? ScheduleStatus.ACTIVE : ScheduleStatus.PAUSED);
    }

    public void recomputeNextRun(ScheduledCampaign s, Instant referenceNow) {
        recomputeNextRun(s, referenceNow, false);
    }

    private void recomputeNextRun(ScheduledCampaign s, Instant referenceNow, boolean rejectPastOneTime) {
        if (!s.isEnabled()) {
            s.setNextRunAt(null);
            return;
        }
        ZoneId zone = resolveZoneLenient(s.getZoneId());
        ZonedDateTime nowZoned = ZonedDateTime.ofInstant(referenceNow, zone);

        switch (s.getScheduleType()) {
            case ONE_TIME -> {
                if (s.getScheduledAt() == null) {
                    throw new IllegalArgumentException("Scheduled date & time is required for ONE_TIME schedule.");
                }
                if (rejectPastOneTime && s.getScheduledAt().isBefore(referenceNow.minusSeconds(ONE_TIME_PAST_GRACE_SECONDS))) {
                    throw new IllegalArgumentException("Scheduled date & time is in the past. Please choose a future time.");
                }
                s.setNextRunAt(s.getScheduledAt());
            }
            case DAILY -> {
                LocalTime time = parseTimeOfDay(s.getTimeOfDay());
                ZonedDateTime candidate = nowZoned.toLocalDate().atTime(time).atZone(zone);
                if (!candidate.toInstant().isAfter(referenceNow)) {
                    candidate = candidate.plusDays(1);
                }
                s.setNextRunAt(candidate.toInstant());
            }
            case WEEKLY -> {
                LocalTime time = parseTimeOfDay(s.getTimeOfDay());
                Set<DayOfWeek> targetDays = parseDaysOfWeek(s.getDaysOfWeek());
                Instant found = null;
                for (int i = 0; i <= 14; i++) {
                    LocalDate date = nowZoned.toLocalDate().plusDays(i);
                    if (!targetDays.contains(date.getDayOfWeek())) continue;
                    ZonedDateTime candidate = date.atTime(time).atZone(zone);
                    if (candidate.toInstant().isAfter(referenceNow)) {
                        found = candidate.toInstant();
                        break;
                    }
                }
                if (found == null) {
                    throw new IllegalArgumentException("Select at least one valid day of week.");
                }
                s.setNextRunAt(found);
            }
            case CRON -> {
                if (s.getCronExpression() == null || s.getCronExpression().isBlank()) {
                    throw new IllegalArgumentException("Cron expression is required (e.g. 0 30 9 * * MON-FRI).");
                }
                CronExpression cron = CronExpression.parse(s.getCronExpression());
                ZonedDateTime next = cron.next(nowZoned);
                if (next == null) {
                    throw new IllegalArgumentException("Cron expression does not produce a future trigger time.");
                }
                s.setNextRunAt(next.toInstant());
            }
        }
    }

    private ZoneId resolveZoneStrict(String rawZone) {
        if (rawZone == null || rawZone.isBlank()) {
            return ZoneId.of(DEFAULT_ZONE);
        }
        try {
            return ZoneId.of(rawZone.trim());
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid timezone '" + rawZone.trim() + "'. Use an IANA timezone like Asia/Kolkata or UTC.");
        }
    }

    private ZoneId resolveZoneLenient(String rawZone) {
        if (rawZone != null && !rawZone.isBlank()) {
            try {
                return ZoneId.of(rawZone.trim());
            } catch (Exception ignored) {
            }
        }
        return ZoneId.of(DEFAULT_ZONE);
    }

    private static Long parseIdSafely(String raw) {
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private LocalTime parseTimeOfDay(String raw) {
        try {
            return LocalTime.parse(raw != null && !raw.isBlank() ? raw.trim() : "09:30");
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid timeOfDay format (use HH:mm, e.g. 09:30).");
        }
    }

    private Set<DayOfWeek> parseDaysOfWeek(String raw) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (raw != null) {
            for (String token : raw.split("[,\\s]+")) {
                switch (token.trim().toUpperCase(Locale.ROOT)) {
                    case "MON", "MONDAY" -> days.add(DayOfWeek.MONDAY);
                    case "TUE", "TUESDAY" -> days.add(DayOfWeek.TUESDAY);
                    case "WED", "WEDNESDAY" -> days.add(DayOfWeek.WEDNESDAY);
                    case "THU", "THURSDAY" -> days.add(DayOfWeek.THURSDAY);
                    case "FRI", "FRIDAY" -> days.add(DayOfWeek.FRIDAY);
                    case "SAT", "SATURDAY" -> days.add(DayOfWeek.SATURDAY);
                    case "SUN", "SUNDAY" -> days.add(DayOfWeek.SUNDAY);
                }
            }
        }
        if (days.isEmpty()) {
            throw new IllegalArgumentException("Please select at least one day of the week.");
        }
        return days;
    }
}
