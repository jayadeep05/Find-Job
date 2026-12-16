package com.rajesh.emailsystem;

import com.rajesh.emailsystem.dto.PreviewResponse;
import com.rajesh.emailsystem.model.EmailTemplateConfig;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.EmailTemplateConfigRepository;
import com.rajesh.emailsystem.service.TemplateService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;

class TemplateServiceTest {

    @Test
    void rendersPersonalizedAndFallbackCompanyPhrases() {
        EmailTemplateConfigRepository repo = Mockito.mock(EmailTemplateConfigRepository.class);
        TemplateService service = new TemplateService(repo);

        EmailTemplateConfig config = new EmailTemplateConfig();
        config.setSubjectTemplate(TemplateService.DEFAULT_SUBJECT);
        config.setBodyTemplate(TemplateService.DEFAULT_BODY);
        config.setTargetRole("Java Developer");
        config.setYearsExperience("4+ years");
        config.setSenderName("Alex Rivera");
        config.setSenderPhone("+1-555-0100");
        config.setSenderEmail("alex@example.com");

        RecruiterContact c1 = new RecruiterContact();
        c1.setEmail("jordan@i-qode.com");
        c1.setFirstName("Jordan");
        c1.setCompanyName("I-Qode");

        PreviewResponse r1 = service.renderForContact(c1, config);
        assertTrue(r1.body().contains("Hi Jordan,"));
        assertTrue(r1.body().contains("Java Developer opportunities at I-Qode."));
        assertTrue(r1.body().contains("With 4+ years of hands-on experience"));
        assertTrue(r1.body().contains("My key strengths include:"));

        RecruiterContact c2 = new RecruiterContact();
        c2.setEmail("hr@gmail.com");
        c2.setFirstName("Hiring Team");
        c2.setCompanyName("");

        PreviewResponse r2 = service.renderForContact(c2, config);
        assertTrue(r2.body().contains("Hi Hiring Team,"));
        assertTrue(r2.body().contains("Java Developer opportunities with your organization."));
    }

    @Test
    void doesNotDoubleReplacePlaceholderSyntaxInsideValues() {
        EmailTemplateConfigRepository repo = Mockito.mock(EmailTemplateConfigRepository.class);
        TemplateService service = new TemplateService(repo);

        EmailTemplateConfig config = new EmailTemplateConfig();
        config.setSubjectTemplate("Hello {{name}}");
        config.setBodyTemplate("Hi {{name}} at {{company}} ({{senderEmail}})");
        config.setTargetRole("Java Developer");
        config.setYearsExperience("4 years");
        config.setSenderName("Sender");
        config.setSenderPhone("12345");
        config.setSenderEmail("secret@example.com");

        RecruiterContact contact = new RecruiterContact();
        contact.setEmail("hr@example.org");
        contact.setFirstName("{{senderEmail}}");
        contact.setCompanyName("Acme");

        PreviewResponse res = service.renderForContact(contact, config);
        assertEquals("Hello {{senderEmail}}", res.subject());
        assertEquals("Hi {{senderEmail}} at Acme (secret@example.com)", res.body());
    }

    @Test
    void autoDetectsContactRoleWithFallbackAndUserPreference() {
        EmailTemplateConfigRepository repo = Mockito.mock(EmailTemplateConfigRepository.class);
        TemplateService service = new TemplateService(repo);

        com.rajesh.emailsystem.model.AppUser user = new com.rajesh.emailsystem.model.AppUser();
        user.setTargetRoles("Python, Java Backend");

        EmailTemplateConfig config = new EmailTemplateConfig();
        config.setSubjectTemplate("Application for {{role}} Position");
        config.setBodyTemplate("Exploring {{role}} opportunities.");
        config.setTargetRole("Software Engineer");
        config.setAutoRoleFromContact(true);

        // Single detected role (e.g. Company X AI Engineer) overrides default fallback
        RecruiterContact aiContact = new RecruiterContact();
        aiContact.setEmail("hr@companyx.com");
        aiContact.setCompanyName("Company X");
        aiContact.setJobCategory("AI Engineer");
        aiContact.setUser(user);
        PreviewResponse aiRes = service.renderForContact(aiContact, config);
        assertEquals("Application for AI Engineer Position", aiRes.subject());

        // Multi-role contact prefers the user's saved target role
        RecruiterContact multiContact = new RecruiterContact();
        multiContact.setEmail("hr@multi.com");
        multiContact.setJobCategory("Power BI, Data Engineer, Python");
        multiContact.setUser(user);
        PreviewResponse multiRes = service.renderForContact(multiContact, config);
        assertEquals("Application for Python Position", multiRes.subject());

        // Missing or generic "Others" falls back cleanly to Default / Fallback Role
        RecruiterContact generalContact = new RecruiterContact();
        generalContact.setEmail("hr@general.com");
        generalContact.setJobCategory("Others");
        PreviewResponse fallbackRes = service.renderForContact(generalContact, config);
        assertEquals("Application for Software Engineer Position", fallbackRes.subject());

        // Turning auto-role OFF forces the fixed template role
        config.setAutoRoleFromContact(false);
        config.setTargetRole("Java Developer");
        PreviewResponse fixedRes = service.renderForContact(aiContact, config);
        assertEquals("Application for Java Developer Position", fixedRes.subject());
    }
}
