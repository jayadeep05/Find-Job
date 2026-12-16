package com.rajesh.emailsystem.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

@Entity
@Table(name = "saved_email_templates", indexes = {
        @Index(name = "idx_saved_tpl_user", columnList = "user_id")
})
public class SavedEmailTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;

    @NotBlank
    @Column(nullable = false, length = 120)
    private String templateName;

    @NotBlank
    @Column(nullable = false, length = 300)
    private String subjectTemplate;

    @NotBlank
    @Lob
    @Column(nullable = false, columnDefinition = "TEXT")
    private String bodyTemplate;

    @Column(length = 120)
    private String targetRole = "";

    @Column(length = 60)
    private String yearsExperience = "";

    @Column(length = 150)
    private String senderName = "";

    @Column(length = 50)
    private String senderPhone = "";

    @Column(length = 200)
    private String senderEmail = "";

    private boolean attachResume = true;

    private Boolean autoRoleFromContact = true;

    private boolean isDefault = false;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public EmailTemplateConfig toTemplateConfig() {
        EmailTemplateConfig cfg = new EmailTemplateConfig();
        cfg.setSubjectTemplate(subjectTemplate);
        cfg.setBodyTemplate(bodyTemplate);
        cfg.setTargetRole(targetRole != null ? targetRole : "");
        cfg.setYearsExperience(yearsExperience != null ? yearsExperience : "");
        cfg.setSenderName(senderName != null ? senderName : "");
        cfg.setSenderPhone(senderPhone != null ? senderPhone : "");
        cfg.setSenderEmail(senderEmail != null ? senderEmail : "");
        cfg.setAttachResume(attachResume);
        cfg.setAutoRoleFromContact(isAutoRoleFromContact());
        return cfg;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public AppUser getUser() { return user; }
    public void setUser(AppUser user) { this.user = user; }
    public String getTemplateName() { return templateName; }
    public void setTemplateName(String templateName) { this.templateName = templateName; }
    public String getSubjectTemplate() { return subjectTemplate; }
    public void setSubjectTemplate(String subjectTemplate) { this.subjectTemplate = subjectTemplate; }
    public String getBodyTemplate() { return bodyTemplate; }
    public void setBodyTemplate(String bodyTemplate) { this.bodyTemplate = bodyTemplate; }
    public String getTargetRole() { return targetRole; }
    public void setTargetRole(String targetRole) { this.targetRole = targetRole; }
    public String getYearsExperience() { return yearsExperience; }
    public void setYearsExperience(String yearsExperience) { this.yearsExperience = yearsExperience; }
    public String getSenderName() { return senderName; }
    public void setSenderName(String senderName) { this.senderName = senderName; }
    public String getSenderPhone() { return senderPhone; }
    public void setSenderPhone(String senderPhone) { this.senderPhone = senderPhone; }
    public String getSenderEmail() { return senderEmail; }
    public void setSenderEmail(String senderEmail) { this.senderEmail = senderEmail; }
    public boolean isAttachResume() { return attachResume; }
    public void setAttachResume(boolean attachResume) { this.attachResume = attachResume; }
    public boolean isAutoRoleFromContact() { return !Boolean.FALSE.equals(autoRoleFromContact); }
    public void setAutoRoleFromContact(Boolean autoRoleFromContact) {
        this.autoRoleFromContact = autoRoleFromContact == null ? Boolean.TRUE : autoRoleFromContact;
    }
    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean aDefault) { isDefault = aDefault; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
