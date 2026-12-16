package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.BulkImportResponse;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final AppUserRepository userRepo;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final TemplateService templateService;
    private final SmtpSettingsService smtpSettingsService;
    private final ResumeStorageService resumeStorageService;
    private final RecruiterContactRepository contactRepo;
    private final SmtpSettingsRepository smtpRepo;
    private final EmailTemplateConfigRepository templateRepo;
    private final EmailSendLogRepository logRepo;
    private final EmailParserService emailParserService;

    @Value("${app.admin.seed-username:}")
    private String adminSeedUsername;

    @Value("${app.admin.seed-password:}")
    private String adminSeedPassword;

    public DataInitializer(
            AppUserRepository userRepo,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate,
            TemplateService templateService,
            SmtpSettingsService smtpSettingsService,
            ResumeStorageService resumeStorageService,
            RecruiterContactRepository contactRepo,
            SmtpSettingsRepository smtpRepo,
            EmailTemplateConfigRepository templateRepo,
            EmailSendLogRepository logRepo,
            EmailParserService emailParserService) {
        this.userRepo = userRepo;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.templateService = templateService;
        this.smtpSettingsService = smtpSettingsService;
        this.resumeStorageService = resumeStorageService;
        this.contactRepo = contactRepo;
        this.smtpRepo = smtpRepo;
        this.templateRepo = templateRepo;
        this.logRepo = logRepo;
        this.emailParserService = emailParserService;
    }

    @Override
    public void run(String... args) {
        dropLegacyGlobalEmailUniqueIndex();
        backfillMissingDatewiseImports();
        resumeStorageService.initDefaultResumeIfMissing();

        Optional<AppUser> adminOpt = ensureSeededAdminUser();
        if (adminOpt.isEmpty()) {
            log.info("No ADMIN_SEED_USERNAME/ADMIN_SEED_PASSWORD configured; skipping admin seeding. Register via /api/auth/register or the Sign Up page.");
            return;
        }
        AppUser admin = adminOpt.get();
        claimLegacyUnownedRecords(admin);
        templateService.getOrCreateTemplate(admin);
        smtpSettingsService.getOrCreateEntity(admin);

        if (contactRepo.count() == 0) {
            importSeedRecruiters(admin);
        }
    }

    private Optional<AppUser> ensureSeededAdminUser() {
        String seedUser = adminSeedUsername != null ? adminSeedUsername.trim() : "";
        String seedPass = adminSeedPassword != null ? adminSeedPassword : "";
        if (seedUser.isEmpty() || seedPass.isEmpty()) {
            return Optional.empty();
        }
        if (seedUser.contains(":")) {
            log.warn("ADMIN_SEED_USERNAME cannot contain ':' — skipping admin seed.");
            return Optional.empty();
        }
        AppUser admin = userRepo.findByUsernameIgnoreCase(seedUser)
                .map(existing -> {
                    boolean dirty = false;
                    if (existing.getRole() != UserRole.ADMIN) {
                        existing.setRole(UserRole.ADMIN);
                        dirty = true;
                    }
                    if (existing.getStatus() != AccountStatus.ACTIVE) {
                        existing.setStatus(AccountStatus.ACTIVE);
                        dirty = true;
                    }
                    return dirty ? userRepo.save(existing) : existing;
                })
                .orElseGet(() -> {
                    AppUser created = new AppUser();
                    created.setUsername(seedUser);
                    created.setPasswordHash(passwordEncoder.encode(seedPass));
                    created.setFullName("Workspace Admin");
                    created.setRole(UserRole.ADMIN);
                    created.setStatus(AccountStatus.ACTIVE);
                    return userRepo.save(created);
                });
        return Optional.of(admin);
    }

    private void claimLegacyUnownedRecords(AppUser owner) {
        List<SmtpSettings> unownedSmtp = smtpRepo.findByUserIsNull();
        if (!unownedSmtp.isEmpty()) {
            unownedSmtp.forEach(s -> s.setUser(owner));
            smtpRepo.saveAll(unownedSmtp);
        }

        List<EmailTemplateConfig> unownedTemplates = templateRepo.findByUserIsNull();
        if (!unownedTemplates.isEmpty()) {
            unownedTemplates.forEach(t -> t.setUser(owner));
            templateRepo.saveAll(unownedTemplates);
        }

        List<RecruiterContact> unownedContacts = contactRepo.findByUserIsNull();
        if (!unownedContacts.isEmpty()) {
            unownedContacts.forEach(c -> c.setUser(owner));
            contactRepo.saveAll(unownedContacts);
        }

        List<EmailSendLog> unownedLogs = logRepo.findByUserIsNull();
        if (!unownedLogs.isEmpty()) {
            unownedLogs.forEach(l -> l.setUser(owner));
            logRepo.saveAll(unownedLogs);
        }
    }

    private void backfillMissingDatewiseImports() {
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        LocalDate fallbackToday = LocalDate.now(ist);
        List<RecruiterContact> all = contactRepo.findAll();
        List<RecruiterContact> dirty = new ArrayList<>();
        for (RecruiterContact c : all) {
            if (c.getDatewiseimport() == null) {
                LocalDate derived = c.getCreatedAt() != null
                        ? c.getCreatedAt().atZone(ist).toLocalDate()
                        : fallbackToday;
                c.setDatewiseimport(derived);
                dirty.add(c);
            }
        }
        if (!dirty.isEmpty()) {
            contactRepo.saveAll(dirty);
        }
    }

    /**
     * Drops legacy single-column unique constraints/indexes on recruiter_contacts(email)
     * so each user maintains an independent contact list.
     */
    public void dropLegacyGlobalEmailUniqueIndex() {
        try {
            List<String> constraintNames = jdbcTemplate.queryForList(
                    "SELECT tc.CONSTRAINT_NAME FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS tc "
                            + "WHERE UPPER(tc.TABLE_NAME) = 'RECRUITER_CONTACTS' "
                            + "AND UPPER(tc.CONSTRAINT_TYPE) = 'UNIQUE' "
                            + "AND NOT EXISTS ("
                            + "  SELECT 1 FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE kcu "
                            + "  WHERE kcu.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
                            + "    AND UPPER(kcu.TABLE_NAME) = 'RECRUITER_CONTACTS' "
                            + "    AND UPPER(kcu.COLUMN_NAME) = 'USER_ID'"
                            + ")",
                    String.class);
            for (String name : constraintNames) {
                try {
                    jdbcTemplate.execute("ALTER TABLE recruiter_contacts DROP CONSTRAINT IF EXISTS \"" + name + "\"");
                } catch (Exception ignored) {
                }
                try {
                    jdbcTemplate.execute("ALTER TABLE recruiter_contacts DROP INDEX `" + name + "`");
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }

        try {
            List<String> indexNames = jdbcTemplate.queryForList(
                    "SELECT i.INDEX_NAME FROM INFORMATION_SCHEMA.INDEXES i "
                            + "WHERE UPPER(i.TABLE_NAME) = 'RECRUITER_CONTACTS' "
                            + "AND UPPER(i.INDEX_TYPE_NAME) LIKE '%UNIQUE%' "
                            + "AND UPPER(i.INDEX_TYPE_NAME) NOT LIKE '%PRIMARY%' "
                            + "AND NOT EXISTS ("
                            + "  SELECT 1 FROM INFORMATION_SCHEMA.INDEX_COLUMNS ic "
                            + "  WHERE ic.INDEX_NAME = i.INDEX_NAME "
                            + "    AND UPPER(ic.TABLE_NAME) = 'RECRUITER_CONTACTS' "
                            + "    AND UPPER(ic.COLUMN_NAME) = 'USER_ID'"
                            + ")",
                    String.class);
            for (String indexName : indexNames) {
                try {
                    jdbcTemplate.execute("DROP INDEX IF EXISTS \"" + indexName + "\"");
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    public BulkImportResponse importSeedRecruiters(AppUser user) {
        try {
            ClassPathResource resource = new ClassPathResource("seed-recruiters.txt");
            if (!resource.exists()) {
                return new BulkImportResponse(0, 0, 0, 0, List.of());
            }
            String raw = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            List<String> extracted = emailParserService.extractUniqueEmails(raw);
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
                contact.setLocation("Sample Sheet");
                contact.setDatewiseimport(LocalDate.now(ZoneId.of("Asia/Kolkata")));
                RecruiterContact saved = contactRepo.save(contact);
                added.add(saved);
            }
            return new BulkImportResponse(extracted.size(), added.size(), duplicates, blocked, added);
        } catch (IOException e) {
            return new BulkImportResponse(0, 0, 0, 0, List.of());
        }
    }
}
