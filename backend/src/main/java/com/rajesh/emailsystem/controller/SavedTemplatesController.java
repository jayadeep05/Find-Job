package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.EmailTemplateConfig;
import com.rajesh.emailsystem.model.SavedEmailTemplate;
import com.rajesh.emailsystem.repository.SavedEmailTemplateRepository;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.TemplateService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/templates")
public class SavedTemplatesController {

    private static final String FOLLOW_UP_SUBJECT =
            "Following up: {{role}} application - {{senderName}}";

    private static final String FOLLOW_UP_BODY = """
            Hi {{name}},

            I hope your week is going well. I wanted to briefly follow up on my previous note regarding {{role}} opportunities {{companyPhrase}}.

            I've re-attached my resume for convenience. Please let me know if there are any current or upcoming openings that fit my background ({{experience}} experience).

            Thank you for your time!

            Best regards,
            {{senderName}}
            {{senderPhone}} | {{senderEmail}}
            """;

    private final SavedEmailTemplateRepository savedRepo;
    private final TemplateService templateService;
    private final CurrentUserService currentUserService;

    public SavedTemplatesController(
            SavedEmailTemplateRepository savedRepo,
            TemplateService templateService,
            CurrentUserService currentUserService) {
        this.savedRepo = savedRepo;
        this.templateService = templateService;
        this.currentUserService = currentUserService;
    }

    @GetMapping
    @Transactional
    public List<SavedEmailTemplate> listTemplates() {
        AppUser user = currentUserService.requireCurrentUser();
        List<SavedEmailTemplate> existing = savedRepo.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user.getId());
        if (!existing.isEmpty()) {
            return existing;
        }
        // Seed user's template library from their active EmailTemplateConfig + a Follow-Up starter
        EmailTemplateConfig base = templateService.getOrCreateTemplate(user);
        SavedEmailTemplate primary = new SavedEmailTemplate();
        primary.setUser(user);
        primary.setTemplateName("Primary Outreach");
        primary.setSubjectTemplate(base.getSubjectTemplate());
        primary.setBodyTemplate(base.getBodyTemplate());
        primary.setTargetRole(base.getTargetRole());
        primary.setYearsExperience(base.getYearsExperience());
        primary.setSenderName(base.getSenderName());
        primary.setSenderPhone(base.getSenderPhone());
        primary.setSenderEmail(base.getSenderEmail());
        primary.setAttachResume(base.isAttachResume());
        primary.setAutoRoleFromContact(base.isAutoRoleFromContact());
        primary.setDefault(true);
        savedRepo.save(primary);

        SavedEmailTemplate followUp = new SavedEmailTemplate();
        followUp.setUser(user);
        followUp.setTemplateName("Gentle Follow-Up");
        followUp.setSubjectTemplate(FOLLOW_UP_SUBJECT);
        followUp.setBodyTemplate(FOLLOW_UP_BODY);
        followUp.setTargetRole(base.getTargetRole());
        followUp.setYearsExperience(base.getYearsExperience());
        followUp.setSenderName(base.getSenderName());
        followUp.setSenderPhone(base.getSenderPhone());
        followUp.setSenderEmail(base.getSenderEmail());
        followUp.setAttachResume(base.isAttachResume());
        followUp.setAutoRoleFromContact(base.isAutoRoleFromContact());
        followUp.setDefault(false);
        savedRepo.save(followUp);

        return savedRepo.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user.getId());
    }

    @PostMapping
    @Transactional
    public SavedEmailTemplate createTemplate(@Valid @RequestBody SavedEmailTemplate incoming) {
        AppUser user = currentUserService.requireCurrentUser();
        SavedEmailTemplate tpl = new SavedEmailTemplate();
        tpl.setUser(user);
        applyFields(tpl, incoming);
        tpl.setDefault(false);
        return savedRepo.save(tpl);
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<SavedEmailTemplate> updateTemplate(
            @PathVariable Long id,
            @Valid @RequestBody SavedEmailTemplate incoming) {
        AppUser user = currentUserService.requireCurrentUser();
        return savedRepo.findByIdAndUserId(id, user.getId())
                .map(existing -> {
                    applyFields(existing, incoming);
                    SavedEmailTemplate saved = savedRepo.save(existing);
                    if (saved.isDefault()) {
                        templateService.saveTemplate(user, saved.toTemplateConfig());
                    }
                    return ResponseEntity.ok(saved);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/default")
    @Transactional
    public ResponseEntity<SavedEmailTemplate> markDefault(@PathVariable Long id) {
        AppUser user = currentUserService.requireCurrentUser();
        return savedRepo.findByIdAndUserId(id, user.getId())
                .map(target -> {
                    List<SavedEmailTemplate> all = savedRepo.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user.getId());
                    for (SavedEmailTemplate t : all) {
                        t.setDefault(t.getId().equals(target.getId()));
                    }
                    savedRepo.saveAll(all);
                    templateService.saveTemplate(user, target.toTemplateConfig());
                    return ResponseEntity.ok(target);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<?> deleteTemplate(@PathVariable Long id) {
        AppUser user = currentUserService.requireCurrentUser();
        List<SavedEmailTemplate> all = savedRepo.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user.getId());
        if (all.size() <= 1) {
            return ResponseEntity.badRequest()
                    .body(new ActionStatusResponse(false, "Cannot delete your only saved template."));
        }
        return savedRepo.findByIdAndUserId(id, user.getId())
                .map(target -> {
                    boolean wasDefault = target.isDefault();
                    savedRepo.delete(target);
                    if (wasDefault) {
                        List<SavedEmailTemplate> remaining = savedRepo.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user.getId());
                        if (!remaining.isEmpty()) {
                            SavedEmailTemplate next = remaining.get(0);
                            next.setDefault(true);
                            savedRepo.save(next);
                            templateService.saveTemplate(user, next.toTemplateConfig());
                        }
                    }
                    return ResponseEntity.ok(new ActionStatusResponse(true, "Deleted template: " + target.getTemplateName()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    private void applyFields(SavedEmailTemplate target, SavedEmailTemplate src) {
        target.setTemplateName(src.getTemplateName().trim());
        target.setSubjectTemplate(src.getSubjectTemplate());
        target.setBodyTemplate(src.getBodyTemplate());
        target.setTargetRole(src.getTargetRole() != null ? src.getTargetRole() : "");
        target.setYearsExperience(src.getYearsExperience() != null ? src.getYearsExperience() : "");
        target.setSenderName(src.getSenderName() != null ? src.getSenderName() : "");
        target.setSenderPhone(src.getSenderPhone() != null ? src.getSenderPhone() : "");
        target.setSenderEmail(src.getSenderEmail() != null ? src.getSenderEmail() : "");
        target.setAttachResume(src.isAttachResume());
        target.setAutoRoleFromContact(src.isAutoRoleFromContact());
    }
}
