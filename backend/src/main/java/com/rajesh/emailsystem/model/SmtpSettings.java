package com.rajesh.emailsystem.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.rajesh.emailsystem.security.SmtpPasswordEncryptor;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "smtp_settings")
public class SmtpSettings {

    @Id
    private Long id = 1L;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(nullable = false, length = 200)
    private String host = "smtp.gmail.com";

    @Column(nullable = false)
    private int port = 587;

    @Column(length = 320)
    private String username = "";

    @Convert(converter = SmtpPasswordEncryptor.class)
    @Column(length = 1024)
    private String password = "";

    @Column(length = 150)
    private String senderDisplayName = "";

    private boolean startTlsEnabled = true;

    private boolean sslEnabled = false;

    /**
     * When true, emails are rendered and logged without actually connecting to SMTP.
     */
    private boolean dryRunMode = true;

    private int delayBetweenEmailsMs = 3000;

    @Column(length = 1000)
    private String blockedDomains = "";

    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void onSave() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public AppUser getUser() {
        return user;
    }

    public void setUser(AppUser user) {
        this.user = user;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getSenderDisplayName() {
        return senderDisplayName;
    }

    public void setSenderDisplayName(String senderDisplayName) {
        this.senderDisplayName = senderDisplayName;
    }

    public boolean isStartTlsEnabled() {
        return startTlsEnabled;
    }

    public void setStartTlsEnabled(boolean startTlsEnabled) {
        this.startTlsEnabled = startTlsEnabled;
    }

    public boolean isSslEnabled() {
        return sslEnabled;
    }

    public void setSslEnabled(boolean sslEnabled) {
        this.sslEnabled = sslEnabled;
    }

    public boolean isDryRunMode() {
        return dryRunMode;
    }

    public void setDryRunMode(boolean dryRunMode) {
        this.dryRunMode = dryRunMode;
    }

    public int getDelayBetweenEmailsMs() {
        return delayBetweenEmailsMs;
    }

    public void setDelayBetweenEmailsMs(int delayBetweenEmailsMs) {
        this.delayBetweenEmailsMs = delayBetweenEmailsMs;
    }

    public String getBlockedDomains() {
        return blockedDomains;
    }

    public void setBlockedDomains(String blockedDomains) {
        this.blockedDomains = blockedDomains;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
