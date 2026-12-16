package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.dto.BulkImportRequest;
import com.rajesh.emailsystem.dto.BulkImportResponse;
import com.rajesh.emailsystem.dto.RecruiterUpdateRequest;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.ContactStatus;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.DataInitializer;
import com.rajesh.emailsystem.service.EmailParserService;
import com.rajesh.emailsystem.service.SmtpSettingsService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/recruiters")
public class RecruiterController {

    private final RecruiterContactRepository contactRepo;
    private final EmailParserService emailParserService;
    private final DataInitializer dataInitializer;
    private final SmtpSettingsService smtpSettingsService;
    private final CurrentUserService currentUserService;

    public RecruiterController(
            RecruiterContactRepository contactRepo,
            EmailParserService emailParserService,
            DataInitializer dataInitializer,
            SmtpSettingsService smtpSettingsService,
            CurrentUserService currentUserService) {
        this.contactRepo = contactRepo;
        this.emailParserService = emailParserService;
        this.dataInitializer = dataInitializer;
        this.smtpSettingsService = smtpSettingsService;
        this.currentUserService = currentUserService;
    }

    @GetMapping
    public List<RecruiterContact> listRecruiters(
            @RequestParam(required = false) ContactStatus status,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String experience,
            @RequestParam(required = false) String datewiseimport,
            @RequestParam(required = false) Boolean followUpDue,
            @RequestParam(required = false) String query) {

        AppUser user = currentUserService.requireCurrentUser();
        List<RecruiterContact> all = contactRepo.findByUserIdOrderByIdDesc(user.getId());
        String q = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        String loc = location != null ? location.trim().toLowerCase(Locale.ROOT) : "";
        String exp = experience != null ? experience.trim().toLowerCase(Locale.ROOT) : "";
        String dateFilter = datewiseimport != null ? datewiseimport.trim() : "";
        java.time.Instant followUpCutoff = java.time.Instant.now().minus(java.time.Duration.ofDays(5));
        boolean onlyFollowUpDue = Boolean.TRUE.equals(followUpDue);

        return all.stream()
                .filter(c -> status == null || c.getStatus() == status)
                .filter(c -> !onlyFollowUpDue || (c.getStatus() == ContactStatus.SENT
                        && c.getLastSentAt() != null
                        && !c.getLastSentAt().isAfter(followUpCutoff)))
                .filter(c -> loc.isEmpty()
                        || (c.getLocation() != null && c.getLocation().toLowerCase(Locale.ROOT).contains(loc)))
                .filter(c -> exp.isEmpty() || matchesExperienceFilter(c.getExperience(), exp))
                .filter(c -> dateFilter.isEmpty()
                        || (c.getDatewiseimport() != null && c.getDatewiseimport().toString().equals(dateFilter)))
                .filter(c -> q.isEmpty()
                        || (c.getEmail() != null && c.getEmail().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getFirstName() != null && c.getFirstName().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getCompanyName() != null && c.getCompanyName().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getLocation() != null && c.getLocation().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getJobCategory() != null && c.getJobCategory().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getExperience() != null && c.getExperience().toLowerCase(Locale.ROOT).contains(q))
                        || (c.getDatewiseimport() != null && c.getDatewiseimport().toString().contains(q)))
                .toList();
    }

    private boolean matchesExperienceFilter(String rawExp, String filter) {
        if ("none".equals(filter)) {
            return rawExp == null || rawExp.isBlank();
        }
        if (rawExp == null || rawExp.isBlank()) {
            return false;
        }
        String lower = rawExp.toLowerCase(Locale.ROOT);
        if (filter.matches("^\\d{1,2}$")) {
            int target = Integer.parseInt(filter);
            return yearsRangeMatches(lower, target, target, true);
        }
        if (filter.matches("^\\d{1,2}-\\d{1,2}$")) {
            String[] parts = filter.split("-");
            return yearsRangeMatches(lower, Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), false);
        }
        if (filter.equals("12+")) {
            return yearsRangeMatches(lower, 12, 40, false);
        }
        return lower.contains(filter);
    }

    private boolean yearsRangeMatches(String expText, int qMin, int qMax, boolean exactYear) {
        if (expText.contains("fresher")) {
            return qMin <= 1 && qMax >= 0;
        }
        List<int[]> segments = new ArrayList<>();
        java.util.regex.Matcher range = java.util.regex.Pattern.compile("(\\d{1,2})\\s*[-–—]\\s*(\\d{1,2})").matcher(expText);
        while (range.find()) {
            int a = Integer.parseInt(range.group(1));
            int b = Integer.parseInt(range.group(2));
            segments.add(new int[]{Math.min(a, b), Math.max(a, b)});
        }
        String withoutRanges = expText.replaceAll("\\d{1,2}\\s*[-–—]\\s*\\d{1,2}", " ");
        java.util.regex.Matcher plus = java.util.regex.Pattern.compile("(\\d{1,2})\\s*\\+").matcher(withoutRanges);
        while (plus.find()) {
            int lo = Integer.parseInt(plus.group(1));
            segments.add(new int[]{lo, 40});
        }
        String withoutPlus = withoutRanges.replaceAll("\\d{1,2}\\s*\\+", " ");
        java.util.regex.Matcher single = java.util.regex.Pattern.compile("\\b(\\d{1,2})\\b").matcher(withoutPlus);
        while (single.find()) {
            int val = Integer.parseInt(single.group(1));
            segments.add(new int[]{val, val});
        }
        if (segments.isEmpty()) {
            return false;
        }
        if (exactYear) {
            for (int[] s : segments) {
                if (s[0] <= qMax && s[1] >= qMin) return true;
            }
            return false;
        }
        int overallMin = Integer.MAX_VALUE;
        int overallMax = Integer.MIN_VALUE;
        for (int[] s : segments) {
            overallMin = Math.min(overallMin, s[0]);
            overallMax = Math.max(overallMax, s[1]);
        }
        return overallMin >= qMin && overallMax <= qMax;
    }

    @PostMapping("/bulk-import")
    public BulkImportResponse bulkImport(@Valid @RequestBody BulkImportRequest request) {
        AppUser user = currentUserService.requireCurrentUser();
        List<String> extracted = emailParserService.extractUniqueEmails(request.rawText());
        List<RecruiterContact> added = new ArrayList<>();
        int duplicates = 0;
        int blocked = 0;
        String blockedDomains = smtpSettingsService.getOrCreateEntity(user).getBlockedDomains();

        for (String email : extracted) {
            if (emailParserService.isBlockedEmail(email, blockedDomains, user)) {
                blocked++;
                continue;
            }
            if (contactRepo.existsByUserIdAndEmailIgnoreCase(user.getId(), email)) {
                duplicates++;
                continue;
            }
            RecruiterContact contact = emailParserService.buildContactFromEmail(email);
            contact.setUser(user);
            contact.setLocation("Manual");
            contact.setDatewiseimport(LocalDate.now(ZoneId.of("Asia/Kolkata")));
            try {
                RecruiterContact saved = contactRepo.save(contact);
                added.add(saved);
            } catch (DataIntegrityViolationException ex) {
                duplicates++;
            }
        }
        return new BulkImportResponse(extracted.size(), added.size(), duplicates, blocked, added);
    }

    @PostMapping("/refresh-companies")
    public ActionStatusResponse refreshCompaniesAndApplyBlocklist() {
        AppUser user = currentUserService.requireCurrentUser();
        List<RecruiterContact> all = contactRepo.findByUserId(user.getId());
        String blockedDomains = smtpSettingsService.getOrCreateEntity(user).getBlockedDomains();
        int updated = 0;
        int skippedBlocked = 0;
        for (RecruiterContact c : all) {
            if (emailParserService.isBlockedEmail(c.getEmail(), blockedDomains, user)) {
                if (c.getStatus() != ContactStatus.SKIPPED) {
                    c.setStatus(ContactStatus.SKIPPED);
                    c.setErrorMessage("Blocked: excluded/current company domain");
                    skippedBlocked++;
                }
            }
            String cleanCompany = emailParserService.inferCompanyName(c.getEmail());
            if (!cleanCompany.equals(c.getCompanyName())) {
                c.setCompanyName(cleanCompany);
                updated++;
            }
        }
        contactRepo.saveAll(all);
        return new ActionStatusResponse(true,
                "Updated company names for " + updated + " contacts; marked " + skippedBlocked + " blocked contacts as SKIPPED.");
    }

    @PostMapping("/import-sample")
    public BulkImportResponse importSampleSheet() {
        AppUser user = currentUserService.requireCurrentUser();
        return dataInitializer.importSeedRecruiters(user);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateRecruiter(
            @PathVariable Long id,
            @Valid @RequestBody RecruiterUpdateRequest request) {

        AppUser user = currentUserService.requireCurrentUser();
        return contactRepo.findByIdAndUserId(id, user.getId())
                .<ResponseEntity<?>>map(existing -> {
                    if (request.email() != null && !request.email().isBlank()) {
                        String nextEmail = request.email().trim();
                        if (!nextEmail.equalsIgnoreCase(existing.getEmail())
                                && contactRepo.existsByUserIdAndEmailIgnoreCase(user.getId(), nextEmail)) {
                            return ResponseEntity.badRequest()
                                    .body(new ActionStatusResponse(false, "A contact with email '" + nextEmail + "' already exists."));
                        }
                        existing.setEmail(nextEmail);
                    }
                    if (request.firstName() != null) {
                        existing.setFirstName(request.firstName().trim());
                    }
                    if (request.companyName() != null) {
                        existing.setCompanyName(request.companyName().trim());
                    }
                    if (request.location() != null) {
                        existing.setLocation(request.location().trim());
                    }
                    if (request.jobCategory() != null) {
                        existing.setJobCategory(request.jobCategory().trim());
                    }
                    if (request.experience() != null) {
                        existing.setExperience(request.experience().trim());
                    }
                    if (request.datewiseimport() != null) {
                        existing.setDatewiseimport(request.datewiseimport());
                    }
                    if (request.status() != null) {
                        existing.setStatus(request.status());
                    }
                    try {
                        return ResponseEntity.ok(contactRepo.save(existing));
                    } catch (DataIntegrityViolationException ex) {
                        return ResponseEntity.badRequest()
                                .body(new ActionStatusResponse(false, "A contact with this email already exists."));
                    }
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/reset-status")
    public ActionStatusResponse resetStatuses(@RequestParam(defaultValue = "FAILED") ContactStatus fromStatus) {
        AppUser user = currentUserService.requireCurrentUser();
        List<RecruiterContact> contacts = contactRepo.findByUserIdAndStatusOrderByIdAsc(user.getId(), fromStatus);
        for (RecruiterContact c : contacts) {
            c.setStatus(ContactStatus.PENDING);
            c.setErrorMessage(null);
        }
        contactRepo.saveAll(contacts);
        return new ActionStatusResponse(true, "Reset " + contacts.size() + " contacts to PENDING.");
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteRecruiter(@PathVariable Long id) {
        AppUser user = currentUserService.requireCurrentUser();
        return contactRepo.findByIdAndUserId(id, user.getId())
                .map(existing -> {
                    contactRepo.delete(existing);
                    return ResponseEntity.noContent().<Void>build();
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/delete-selected")
    public ActionStatusResponse deleteSelected(@RequestBody List<Long> ids) {
        AppUser user = currentUserService.requireCurrentUser();
        if (ids == null || ids.isEmpty()) {
            return new ActionStatusResponse(false, "No recruiter IDs provided.");
        }
        List<RecruiterContact> owned = contactRepo.findByUserIdAndIdIn(user.getId(), ids);
        contactRepo.deleteAll(owned);
        return new ActionStatusResponse(true, "Deleted " + owned.size() + " recruiter contacts.");
    }
}
