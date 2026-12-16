package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.*;
import com.rajesh.emailsystem.model.*;
import com.rajesh.emailsystem.repository.*;
import com.rajesh.emailsystem.security.TokenService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class AuthService {

    private final AppUserRepository userRepo;
    private final SmtpSettingsRepository smtpRepo;
    private final EmailTemplateConfigRepository templateRepo;
    private final RecruiterContactRepository contactRepo;
    private final EmailSendLogRepository logRepo;
    private final ScheduledCampaignRepository scheduleRepo;
    private final SmtpSettingsService smtpSettingsService;
    private final TemplateService templateService;
    private final ResumeStorageService resumeStorageService;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private SavedEmailTemplateRepository savedTemplateRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSavedTemplateRepo(SavedEmailTemplateRepository savedTemplateRepo) {
        this.savedTemplateRepo = savedTemplateRepo;
    }

    public AuthService(
            AppUserRepository userRepo,
            SmtpSettingsRepository smtpRepo,
            EmailTemplateConfigRepository templateRepo,
            RecruiterContactRepository contactRepo,
            EmailSendLogRepository logRepo,
            ScheduledCampaignRepository scheduleRepo,
            SmtpSettingsService smtpSettingsService,
            TemplateService templateService,
            ResumeStorageService resumeStorageService,
            PasswordEncoder passwordEncoder,
            TokenService tokenService) {
        this.userRepo = userRepo;
        this.smtpRepo = smtpRepo;
        this.templateRepo = templateRepo;
        this.contactRepo = contactRepo;
        this.logRepo = logRepo;
        this.scheduleRepo = scheduleRepo;
        this.smtpSettingsService = smtpSettingsService;
        this.templateService = templateService;
        this.resumeStorageService = resumeStorageService;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    public LoginResponse login(LoginRequest request) {
        String username = request.username() != null ? request.username().trim() : "";
        AppUser user = userRepo.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new IllegalArgumentException("Invalid username or password."));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid username or password.");
        }
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new IllegalStateException("Your account is suspended. Please contact administrator.");
        }

        smtpSettingsService.getOrCreateEntity(user);
        templateService.getOrCreateTemplate(user);

        String token = tokenService.issueToken(user);
        return new LoginResponse(token, toProfileDto(user));
    }

    @Transactional
    public LoginResponse register(RegisterRequest request) {
        String username = request.username() != null ? request.username().trim() : "";
        if (username.length() < 3) {
            throw new IllegalArgumentException("Username must be at least 3 characters.");
        }
        if (username.contains(":")) {
            throw new IllegalArgumentException("Username cannot contain ':'.");
        }
        if (userRepo.existsByUsernameIgnoreCase(username)) {
            throw new IllegalArgumentException("Username '" + username + "' is already taken. Please sign in or pick another.");
        }
        String rawPassword = request.password() != null ? request.password().trim() : "";
        if (rawPassword.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        }

        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFullName(request.fullName() != null && !request.fullName().isBlank()
                ? request.fullName().trim() : username);
        // Self-registered accounts always receive standard USER role and ACTIVE status
        user.setRole(UserRole.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setCurrentCompany(request.currentCompany() != null ? request.currentCompany().trim() : "");
        user.setCurrentCompanyDomain(request.currentCompanyDomain() != null ? request.currentCompanyDomain().trim() : "");

        AppUser saved = userRepo.save(user);
        smtpSettingsService.getOrCreateEntity(saved);
        templateService.getOrCreateTemplate(saved);
        syncBlockedDomainWithCompany(saved);

        String token = tokenService.issueToken(saved);
        return new LoginResponse(token, toProfileDto(saved));
    }

    public UserProfileDto getProfile(AppUser user) {
        return toProfileDto(user);
    }

    public UserProfileDto updateOwnProfile(AppUser user, UserSelfProfileUpdateRequest req) {
        if (req.fullName() != null) {
            user.setFullName(req.fullName().trim());
        }
        if (req.currentCompany() != null) {
            user.setCurrentCompany(req.currentCompany().trim());
        }
        if (req.currentCompanyDomain() != null) {
            user.setCurrentCompanyDomain(req.currentCompanyDomain().trim());
        }
        if (req.targetRoles() != null) {
            user.setTargetRoles(req.targetRoles().trim());
        }
        if (req.preferredLocations() != null) {
            user.setPreferredLocations(req.preferredLocations().trim());
        }
        if (req.yearsExperience() != null) {
            int yrs = req.yearsExperience();
            user.setYearsExperience(yrs < 0 ? null : Math.min(yrs, 40));
        }
        if (req.newPassword() != null && !req.newPassword().isBlank()) {
            if (req.newPassword().trim().length() < 6) {
                throw new IllegalArgumentException("Password must be at least 6 characters.");
            }
            user.setPasswordHash(passwordEncoder.encode(req.newPassword().trim()));
        }
        AppUser saved = userRepo.save(user);
        syncBlockedDomainWithCompany(saved);
        return toProfileDto(saved);
    }

    public List<UserProfileDto> listAllUsers() {
        return userRepo.findAllByOrderByIdAsc().stream()
                .map(this::toProfileDto)
                .toList();
    }

    @Transactional
    public UserProfileDto createUser(AdminUserCreateRequest req) {
        String username = req.username() != null ? req.username().trim() : "";
        if (username.isEmpty()) {
            throw new IllegalArgumentException("Username is required.");
        }
        if (username.contains(":")) {
            throw new IllegalArgumentException("Username cannot contain ':'.");
        }
        if (userRepo.existsByUsernameIgnoreCase(username)) {
            throw new IllegalArgumentException("Username '" + username + "' already exists.");
        }
        if (req.password() == null || req.password().trim().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        }

        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.password().trim()));
        user.setFullName(req.fullName() != null && !req.fullName().isBlank() ? req.fullName().trim() : username);
        user.setRole(req.role() != null ? req.role() : UserRole.USER);
        user.setStatus(req.status() != null ? req.status() : AccountStatus.ACTIVE);
        user.setCurrentCompany(req.currentCompany() != null ? req.currentCompany().trim() : "");
        user.setCurrentCompanyDomain(req.currentCompanyDomain() != null ? req.currentCompanyDomain().trim() : "");

        AppUser saved = userRepo.save(user);
        smtpSettingsService.getOrCreateEntity(saved);
        templateService.getOrCreateTemplate(saved);
        return toProfileDto(saved);
    }

    @Transactional
    public UserProfileDto updateUser(Long targetId, AdminUserUpdateRequest req, AppUser actingAdmin) {
        AppUser target = userRepo.findById(targetId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));

        if (req.username() != null && !req.username().isBlank()) {
            String nextUsername = req.username().trim();
            if (nextUsername.contains(":")) {
                throw new IllegalArgumentException("Username cannot contain ':'.");
            }
            if (!nextUsername.equalsIgnoreCase(target.getUsername())
                    && userRepo.existsByUsernameIgnoreCase(nextUsername)) {
                throw new IllegalArgumentException("Username '" + nextUsername + "' already exists.");
            }
            target.setUsername(nextUsername);
        }
        if (req.fullName() != null) {
            target.setFullName(req.fullName().trim());
        }
        if (req.role() != null) {
            if (target.getId().equals(actingAdmin.getId()) && req.role() != UserRole.ADMIN) {
                throw new IllegalArgumentException("You cannot remove your own ADMIN role.");
            }
            target.setRole(req.role());
        }
        if (req.status() != null) {
            if (target.getId().equals(actingAdmin.getId()) && req.status() == AccountStatus.SUSPENDED) {
                throw new IllegalArgumentException("You cannot suspend your own logged-in admin account.");
            }
            target.setStatus(req.status());
        }
        if (req.currentCompany() != null) {
            target.setCurrentCompany(req.currentCompany().trim());
        }
        if (req.currentCompanyDomain() != null) {
            target.setCurrentCompanyDomain(req.currentCompanyDomain().trim());
        }
        if (req.password() != null && !req.password().isBlank()) {
            if (req.password().trim().length() < 6) {
                throw new IllegalArgumentException("Password must be at least 6 characters.");
            }
            target.setPasswordHash(passwordEncoder.encode(req.password().trim()));
        }

        AppUser saved = userRepo.save(target);
        syncBlockedDomainWithCompany(saved);
        return toProfileDto(saved);
    }

    @Transactional
    public UserProfileDto setUserStatus(Long targetId, AccountStatus nextStatus, AppUser actingAdmin) {
        AppUser target = userRepo.findById(targetId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));
        if (target.getId().equals(actingAdmin.getId()) && nextStatus == AccountStatus.SUSPENDED) {
            throw new IllegalArgumentException("You cannot suspend your own logged-in admin account.");
        }
        target.setStatus(nextStatus);
        return toProfileDto(userRepo.save(target));
    }

    @Transactional
    public ActionStatusResponse deleteUser(Long targetId, AppUser actingAdmin) {
        AppUser target = userRepo.findById(targetId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));
        if (target.getId().equals(actingAdmin.getId())) {
            throw new IllegalArgumentException("You cannot delete your own logged-in admin account.");
        }
        if (target.getRole() == UserRole.ADMIN && userRepo.countByRole(UserRole.ADMIN) <= 1) {
            throw new IllegalArgumentException("Cannot delete the last ADMIN account.");
        }

        scheduleRepo.deleteByUserId(targetId);
        logRepo.deleteByUserId(targetId);
        contactRepo.deleteByUserId(targetId);
        if (savedTemplateRepo != null) {
            savedTemplateRepo.deleteByUserId(targetId);
        }
        templateRepo.deleteByUserId(targetId);
        smtpRepo.deleteByUserId(targetId);
        resumeStorageService.deleteUserResumeFolder(targetId);
        userRepo.delete(target);

        return new ActionStatusResponse(true, "Deleted user '" + target.getUsername() + "' and their data.");
    }

    private void syncBlockedDomainWithCompany(AppUser user) {
        String companyDomain = user.getCurrentCompanyDomain();
        if (companyDomain == null || companyDomain.isBlank()) {
            return;
        }
        SmtpSettings settings = smtpSettingsService.getOrCreateEntity(user);
        String existing = settings.getBlockedDomains() != null ? settings.getBlockedDomains().trim() : "";
        java.util.LinkedHashSet<String> tokens = new java.util.LinkedHashSet<>();
        java.util.Set<String> lowerTokens = new java.util.HashSet<>();
        for (String part : existing.split("[,;\\s]+")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && lowerTokens.add(trimmed.toLowerCase(java.util.Locale.ROOT))) {
                tokens.add(trimmed);
            }
        }
        for (String part : companyDomain.split("[,;\\s]+")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && lowerTokens.add(trimmed.toLowerCase(java.util.Locale.ROOT))) {
                tokens.add(trimmed);
            }
        }
        settings.setBlockedDomains(String.join(", ", tokens));
        smtpRepo.save(settings);
    }

    public UserProfileDto toProfileDto(AppUser user) {
        Optional<SmtpSettings> smtpOpt = smtpRepo.findByUserId(user.getId());
        String smtpUser = smtpOpt.map(SmtpSettings::getUsername).orElse("");
        boolean smtpReady = smtpOpt
                .map(s -> s.getUsername() != null && !s.getUsername().isBlank()
                        && s.getPassword() != null && !s.getPassword().isBlank())
                .orElse(false);

        return new UserProfileDto(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getRole(),
                user.getStatus(),
                user.getCurrentCompany(),
                user.getCurrentCompanyDomain(),
                user.getTargetRoles(),
                user.getPreferredLocations(),
                user.getYearsExperience(),
                smtpReady,
                smtpUser,
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
