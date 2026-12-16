package com.rajesh.emailsystem.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.model.AccountStatus;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.repository.AppUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final TokenService tokenService;
    private final AppUserRepository userRepo;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(TokenService tokenService, AppUserRepository userRepo, ObjectMapper objectMapper) {
        this.tokenService = tokenService;
        this.userRepo = userRepo;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String token = resolveToken(request);
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            Optional<TokenService.TokenClaims> claimsOpt = tokenService.verifyToken(token);
            if (claimsOpt.isEmpty()) {
                writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid or expired session. Please log in again.");
                return;
            }
            AppUser user = userRepo.findById(claimsOpt.get().userId()).orElse(null);
            if (user == null) {
                writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "User account no longer exists.");
                return;
            }
            if (user.getStatus() == AccountStatus.SUSPENDED) {
                writeJsonError(response, HttpServletResponse.SC_FORBIDDEN, "Your account is suspended. Contact administrator.");
                return;
            }
            if (!tokenService.matchesPasswordVersion(claimsOpt.get(), user)) {
                writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "Session expired after password change. Please sign in again.");
                return;
            }

            AuthenticatedUserPrincipal principal = new AuthenticatedUserPrincipal(
                    user.getId(), user.getUsername(), user.getRole());
            var auth = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
        }

        filterChain.doFilter(request, response);
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        return null;
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), new ActionStatusResponse(false, message));
    }
}
