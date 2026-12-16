package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.LoginRequest;
import com.rajesh.emailsystem.dto.LoginResponse;
import com.rajesh.emailsystem.dto.RegisterRequest;
import com.rajesh.emailsystem.dto.UserProfileDto;
import com.rajesh.emailsystem.dto.UserSelfProfileUpdateRequest;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final CurrentUserService currentUserService;

    public AuthController(AuthService authService, CurrentUserService currentUserService) {
        this.authService = authService;
        this.currentUserService = currentUserService;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/register")
    public LoginResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @GetMapping("/me")
    public UserProfileDto getMe() {
        AppUser user = currentUserService.requireCurrentUser();
        return authService.getProfile(user);
    }

    @PutMapping("/me")
    public UserProfileDto updateOwnProfile(@RequestBody UserSelfProfileUpdateRequest request) {
        AppUser user = currentUserService.requireCurrentUser();
        return authService.updateOwnProfile(user, request);
    }
}
