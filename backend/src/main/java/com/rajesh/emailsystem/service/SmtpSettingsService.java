package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.dto.SmtpSettingsDto;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.SmtpSettings;
import com.rajesh.emailsystem.repository.SmtpSettingsRepository;
import jakarta.mail.MessagingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

@Service
public class SmtpSettingsService {

    private final SmtpSettingsRepository settingsRepo;
    private final DynamicMailSenderFactory senderFactory;

    @Value("${app.mail.default-host:smtp.gmail.com}")
    private String defaultHost;

    @Value("${app.mail.default-port:587}")
    private int defaultPort;

    @Value("${app.mail.default-username:}")
    private String defaultUsername;

    @Value("${app.mail.default-password:}")
    private String defaultPassword;

    @Value("${app.mail.default-sender-name:}")
    private String defaultSenderName;

    @Value("${app.mail.always-blocked-domains:}")
    private String alwaysBlockedDomains;

    public SmtpSettingsService(SmtpSettingsRepository settingsRepo, DynamicMailSenderFactory senderFactory) {
        this.settingsRepo = settingsRepo;
        this.senderFactory = senderFactory;
    }

    public SmtpSettings getOrCreateEntity(AppUser user) {
        if (user == null || user.getId() == null) {
            return getOrCreateLegacyDefault();
        }
        SmtpSettings settings = settingsRepo.findByUserId(user.getId())
                .or(() -> user.getId() == 1L ? settingsRepo.findById(1L).map(s -> {
                    s.setUser(user);
                    return settingsRepo.save(s);
                }) : java.util.Optional.empty())
                .orElseGet(() -> createDefaultForUser(user));

        String defaultBlocked = buildInitialBlockedDomains(user.getCurrentCompanyDomain());
        if ((settings.getBlockedDomains() == null || settings.getBlockedDomains().isBlank()) && !defaultBlocked.isBlank()) {
            settings.setBlockedDomains(defaultBlocked);
            settings = settingsRepo.save(settings);
        }
        return settings;
    }

    public SmtpSettings getOrCreateEntity() {
        return getOrCreateLegacyDefault();
    }

    private SmtpSettings getOrCreateLegacyDefault() {
        return settingsRepo.findById(1L).orElseGet(() -> {
            SmtpSettings s = new SmtpSettings();
            s.setId(1L);
            s.setHost(defaultHost);
            s.setPort(defaultPort);
            s.setUsername(defaultUsername != null ? defaultUsername : "");
            s.setPassword(defaultPassword != null ? defaultPassword.trim() : "");
            s.setSenderDisplayName(defaultSenderName != null ? defaultSenderName : "");
            s.setStartTlsEnabled(true);
            s.setSslEnabled(false);
            s.setDryRunMode(true);
            s.setDelayBetweenEmailsMs(3000);
            s.setBlockedDomains(buildInitialBlockedDomains(null));
            return settingsRepo.save(s);
        });
    }

    private SmtpSettings createDefaultForUser(AppUser user) {
        SmtpSettings s = new SmtpSettings();
        s.setId(user.getId());
        s.setUser(user);
        s.setHost(defaultHost);
        s.setPort(defaultPort);
        boolean isPrimaryAdmin = user.getId() == 1L;
        s.setUsername(isPrimaryAdmin && defaultUsername != null ? defaultUsername : "");
        s.setPassword(isPrimaryAdmin && defaultPassword != null ? defaultPassword.trim() : "");
        s.setSenderDisplayName(
                user.getFullName() != null && !user.getFullName().isBlank()
                        ? user.getFullName().trim()
                        : (isPrimaryAdmin && defaultSenderName != null && !defaultSenderName.isBlank()
                                ? defaultSenderName : user.getUsername()));
        s.setStartTlsEnabled(true);
        s.setSslEnabled(false);
        s.setDryRunMode(true);
        s.setDelayBetweenEmailsMs(3000);
        s.setBlockedDomains(buildInitialBlockedDomains(user.getCurrentCompanyDomain()));
        return settingsRepo.save(s);
    }

    private String buildInitialBlockedDomains(String userCompanyDomain) {
        Set<String> tokens = new LinkedHashSet<>();
        addTokens(tokens, userCompanyDomain);
        addTokens(tokens, alwaysBlockedDomains);
        return String.join(", ", tokens);
    }

    private void addTokens(Set<String> target, String csv) {
        if (csv == null || csv.isBlank()) {
            return;
        }
        for (String part : csv.split("[,;\\s]+")) {
            String clean = part.trim().toLowerCase(Locale.ROOT);
            if (!clean.isEmpty()) {
                target.add(clean);
            }
        }
    }

    public SmtpSettingsDto getSettingsDto(AppUser user) {
        return toDto(getOrCreateEntity(user));
    }

    public SmtpSettingsDto saveSettings(AppUser user, SmtpSettingsDto dto) {
        if (dto.port() < 0 || dto.port() > 65535) {
            throw new IllegalArgumentException("SMTP port must be between 1 and 65535.");
        }
        if (dto.startTlsEnabled() && dto.sslEnabled()) {
            throw new IllegalArgumentException("Enable either STARTTLS (port 587) or SSL (port 465), not both.");
        }
        SmtpSettings entity = getOrCreateEntity(user);
        entity.setHost(dto.host() != null && !dto.host().isBlank() ? dto.host().trim() : defaultHost);
        entity.setPort(dto.port() > 0 ? dto.port() : defaultPort);
        entity.setUsername(dto.username() != null ? dto.username().trim() : "");
        if (dto.password() != null && !dto.password().isBlank() && !dto.password().equals("********")) {
            entity.setPassword(dto.password().trim());
        }
        String fallbackName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : (defaultSenderName != null ? defaultSenderName : "");
        entity.setSenderDisplayName(dto.senderDisplayName() != null ? dto.senderDisplayName().trim() : fallbackName);
        entity.setStartTlsEnabled(dto.startTlsEnabled());
        entity.setSslEnabled(dto.sslEnabled());
        entity.setDryRunMode(dto.dryRunMode());
        entity.setDelayBetweenEmailsMs(Math.max(500, Math.min(dto.delayBetweenEmailsMs(), 60000)));
        if (dto.blockedDomains() != null) {
            entity.setBlockedDomains(dto.blockedDomains().trim());
        }
        return toDto(settingsRepo.save(entity));
    }

    public ActionStatusResponse testConnection(AppUser user) {
        SmtpSettings settings = getOrCreateEntity(user);
        if (settings.getUsername() == null || settings.getUsername().isBlank()
                || settings.getPassword() == null || settings.getPassword().isBlank()) {
            return new ActionStatusResponse(false, "SMTP username or App Password is missing.");
        }
        try {
            JavaMailSenderImpl sender = senderFactory.createMailSender(settings);
            sender.testConnection();
            return new ActionStatusResponse(true, "Connected successfully to " + settings.getHost() + ":" + settings.getPort());
        } catch (MessagingException ex) {
            return new ActionStatusResponse(false, "SMTP connection failed: " + ex.getMessage());
        }
    }

    private SmtpSettingsDto toDto(SmtpSettings s) {
        boolean hasPassword = s.getPassword() != null && !s.getPassword().isBlank();
        return new SmtpSettingsDto(
                s.getHost(),
                s.getPort(),
                s.getUsername(),
                hasPassword ? "********" : "",
                hasPassword,
                s.getSenderDisplayName(),
                s.isStartTlsEnabled(),
                s.isSslEnabled(),
                s.isDryRunMode(),
                s.getDelayBetweenEmailsMs(),
                s.getBlockedDomains() != null ? s.getBlockedDomains() : ""
        );
    }
}
