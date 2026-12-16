package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.PreviewRequest;
import com.rajesh.emailsystem.dto.PreviewResponse;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.EmailTemplateConfig;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.EmailTemplateConfigRepository;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TemplateService {

    public static final String DEFAULT_SUBJECT =
            "Application for {{role}} Position - {{senderName}} ({{experience}} Exp)";

    public static final String DEFAULT_BODY = """
            Hi {{name}},

            I hope you are doing well. I am writing to explore any suitable {{role}} opportunities {{companyPhrase}}. With {{experience}} of hands-on experience building reliable software and collaborating across teams, I would love to be considered for relevant openings with your team.

            My key strengths include:

              - Core Skills: [Replace with your primary languages, frameworks, and tools]
              - Projects & Impact: [Add 1-2 highlights or measurable outcomes]
              - Tools & Workflow: [Cloud, databases, testing, Git, etc.]

            I have attached my resume for your review. Please let me know if my profile aligns with any current requirements, and I would be happy to connect at your convenience.

            Thank you for your time and consideration.

            Best regards,
            {{senderName}}
            {{senderPhone}} | {{senderEmail}}
            """;

    private final EmailTemplateConfigRepository templateRepo;

    public TemplateService(EmailTemplateConfigRepository templateRepo) {
        this.templateRepo = templateRepo;
    }

    public EmailTemplateConfig getOrCreateTemplate(AppUser user) {
        if (user == null || user.getId() == null) {
            return getOrCreateTemplate();
        }
        return templateRepo.findByUserId(user.getId())
                .or(() -> user.getId() == 1L ? templateRepo.findById(1L).map(t -> {
                    t.setUser(user);
                    return templateRepo.save(t);
                }) : Optional.empty())
                .orElseGet(() -> templateRepo.save(createDefaultConfigForUser(user)));
    }

    public EmailTemplateConfig getOrCreateTemplate() {
        return templateRepo.findById(1L).orElseGet(() -> templateRepo.save(createDefaultConfig()));
    }

    private static final Set<String> IGNORED_ROLE_LABELS = Set.of(
            "others", "other", "general", "all emails", "pdf import", "manual", "sample sheet", "n/a", "none"
    );

    public EmailTemplateConfig saveTemplate(AppUser user, EmailTemplateConfig updated) {
        EmailTemplateConfig existing = getOrCreateTemplate(user);
        existing.setSubjectTemplate(updated.getSubjectTemplate());
        existing.setBodyTemplate(updated.getBodyTemplate());
        existing.setTargetRole(updated.getTargetRole());
        existing.setYearsExperience(updated.getYearsExperience());
        existing.setSenderName(updated.getSenderName());
        existing.setSenderPhone(updated.getSenderPhone());
        existing.setSenderEmail(updated.getSenderEmail());
        existing.setAttachResume(updated.isAttachResume());
        existing.setAutoRoleFromContact(updated.isAutoRoleFromContact());
        return templateRepo.save(existing);
    }

    public EmailTemplateConfig saveTemplate(EmailTemplateConfig updated) {
        return saveTemplate(null, updated);
    }

    public EmailTemplateConfig resetToDefault(AppUser user) {
        EmailTemplateConfig defaults = user != null ? createDefaultConfigForUser(user) : createDefaultConfig();
        return templateRepo.save(defaults);
    }

    public EmailTemplateConfig resetToDefault() {
        return templateRepo.save(createDefaultConfig());
    }

    public PreviewResponse renderForContact(RecruiterContact contact, EmailTemplateConfig config) {
        String resolvedName = (contact.getFirstName() != null && !contact.getFirstName().isBlank())
                ? contact.getFirstName().trim()
                : "Hiring Team";
        String resolvedCompany = (contact.getCompanyName() != null && !contact.getCompanyName().isBlank())
                ? contact.getCompanyName().trim()
                : "";

        AppUser contactUser = null;
        if (contact.getUser() != null && jakarta.persistence.Persistence.getPersistenceUtil().isLoaded(contact.getUser())) {
            contactUser = contact.getUser();
        }
        String resolvedRole = resolveEffectiveRole(contact.getJobCategory(), config, contactUser);
        String subject = applyPlaceholders(config.getSubjectTemplate(), resolvedName, resolvedCompany, resolvedRole, config);
        String body = applyPlaceholders(config.getBodyTemplate(), resolvedName, resolvedCompany, resolvedRole, config);

        return new PreviewResponse(
                contact.getEmail(),
                resolvedName,
                resolvedCompany.isEmpty() ? "your organization" : resolvedCompany,
                subject,
                body
        );
    }

    public PreviewResponse renderPreview(AppUser user, PreviewRequest request, RecruiterContact contactOpt) {
        EmailTemplateConfig saved = getOrCreateTemplate(user);

        EmailTemplateConfig effective = new EmailTemplateConfig();
        effective.setSubjectTemplate(nonBlankOr(request.subjectTemplate(), saved.getSubjectTemplate()));
        effective.setBodyTemplate(nonBlankOr(request.bodyTemplate(), saved.getBodyTemplate()));
        effective.setTargetRole(nonBlankOr(request.targetRole(), saved.getTargetRole()));
        effective.setYearsExperience(nonBlankOr(request.yearsExperience(), saved.getYearsExperience()));
        effective.setSenderName(nonBlankOr(request.senderName(), saved.getSenderName()));
        effective.setSenderPhone(nonBlankOr(request.senderPhone(), saved.getSenderPhone()));
        effective.setSenderEmail(nonBlankOr(request.senderEmail(), saved.getSenderEmail()));
        effective.setAutoRoleFromContact(request.autoRoleFromContact() != null
                ? request.autoRoleFromContact()
                : saved.isAutoRoleFromContact());

        String name = nonBlankOr(request.firstName(),
                contactOpt != null ? contactOpt.getFirstName() : "Alex");
        String company = request.companyName() != null
                ? request.companyName().trim()
                : (contactOpt != null && contactOpt.getCompanyName() != null ? contactOpt.getCompanyName() : "Example Corp");
        String email = nonBlankOr(request.email(),
                contactOpt != null ? contactOpt.getEmail() : "recruiter@example.com");
        String jobCategory = request.sampleJobCategory() != null
                ? request.sampleJobCategory().trim()
                : (contactOpt != null ? contactOpt.getJobCategory() : "");

        String resolvedRole = resolveEffectiveRole(jobCategory, effective, user);
        String subject = applyPlaceholders(effective.getSubjectTemplate(), name, company, resolvedRole, effective);
        String body = applyPlaceholders(effective.getBodyTemplate(), name, company, resolvedRole, effective);

        return new PreviewResponse(
                email,
                name,
                company.isEmpty() ? "your organization" : company,
                subject,
                body
        );
    }

    public PreviewResponse renderPreview(PreviewRequest request, RecruiterContact contactOpt) {
        return renderPreview(null, request, contactOpt);
    }

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{(\\w+)}}");

    public String resolveEffectiveRole(String jobCategory, EmailTemplateConfig config, AppUser user) {
        String fallback = (config.getTargetRole() != null && !config.getTargetRole().isBlank())
                ? config.getTargetRole().trim()
                : "Software Engineer";
        if (!config.isAutoRoleFromContact() || jobCategory == null || jobCategory.isBlank()) {
            return fallback;
        }
        List<String> detected = Arrays.stream(jobCategory.split("[,;|]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !IGNORED_ROLE_LABELS.contains(s.toLowerCase(Locale.ROOT)))
                .toList();
        if (detected.isEmpty()) {
            return fallback;
        }
        // Prefer a role matching the user's saved Target Roles (Settings) for multi-role recruiters
        if (user != null && user.getTargetRoles() != null && !user.getTargetRoles().isBlank()) {
            List<String> userTerms = Arrays.stream(user.getTargetRoles().split("[,;|]+"))
                    .map(s -> s.trim().toLowerCase(Locale.ROOT))
                    .filter(s -> !s.isEmpty())
                    .toList();
            for (String role : detected) {
                String lowerRole = role.toLowerCase(Locale.ROOT);
                if (userTerms.stream().anyMatch(term -> lowerRole.contains(term) || term.contains(lowerRole))) {
                    return role;
                }
            }
        }
        return detected.get(0);
    }

    private String applyPlaceholders(String template, String name, String company, String resolvedRole, EmailTemplateConfig config) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String companyDisplay = (company == null || company.isBlank()) ? "your organization" : company.trim();
        String companyPhrase = (company == null || company.isBlank())
                ? "with your organization"
                : "at " + company.trim();

        Map<String, String> values = Map.of(
                "name", safe(name),
                "company", companyDisplay,
                "companyPhrase", companyPhrase,
                "role", safe(resolvedRole),
                "experience", safe(config.getYearsExperience()),
                "senderName", safe(config.getSenderName()),
                "senderPhone", safe(config.getSenderPhone()),
                "senderEmail", safe(config.getSenderEmail())
        );

        Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            String replacement = values.get(key);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement != null ? replacement : matcher.group(0)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private EmailTemplateConfig createDefaultConfigForUser(AppUser user) {
        EmailTemplateConfig config = createDefaultConfig();
        config.setId(user.getId());
        config.setUser(user);
        config.setSenderName(user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName().trim()
                : user.getUsername());
        config.setSenderEmail(user.getUsername() != null && user.getUsername().contains("@")
                ? user.getUsername().trim()
                : "");
        config.setSenderPhone("");
        return config;
    }

    private EmailTemplateConfig createDefaultConfig() {
        EmailTemplateConfig config = new EmailTemplateConfig();
        config.setId(1L);
        config.setSubjectTemplate(DEFAULT_SUBJECT);
        config.setBodyTemplate(DEFAULT_BODY);
        config.setTargetRole("Software Engineer");
        config.setYearsExperience("3+ years");
        config.setSenderName("");
        config.setSenderPhone("");
        config.setSenderEmail("");
        config.setAttachResume(true);
        config.setAutoRoleFromContact(true);
        return config;
    }

    private String nonBlankOr(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private String safe(String value) {
        return value != null ? value : "";
    }
}
