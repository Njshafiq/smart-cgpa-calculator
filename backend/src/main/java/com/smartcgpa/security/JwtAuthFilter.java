package com.smartcgpa.security;

import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;

    public JwtAuthFilter(JwtUtils jwtUtils, UserRepository userRepository) {
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String jwt = parseJwt(request);
            if (jwt != null) {
                if (jwtUtils.validateToken(jwt) && tokenVersionMatchesUser(jwt)) {
                    UUID userId = jwtUtils.getUserIdFromToken(jwt);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(userId.toString(), null, Collections.emptyList());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    SecurityContextHolder.clearContext();
                }
            }
        } catch (Exception ex) {
            SecurityContextHolder.clearContext();
            logger.debug("Cannot set user authentication in security context", ex);
        }

        filterChain.doFilter(request, response);
    }

    /**
     * A token is only honoured while its "tv" claim still equals the
     * user's stored token version. A password reset increments the stored
     * version, so every token issued before the reset (including one an
     * attacker may hold) is rejected here; signing in again with the new
     * password issues a token at the new version. Legacy tokens without a
     * "tv" claim count as version 0, matching the database default, so
     * existing sessions are not cut off by the upgrade itself.
     *
     * This costs one indexed user lookup per authenticated request --
     * the price of being able to revoke stateless tokens at all.
     */
    private boolean tokenVersionMatchesUser(String jwt) {
        UUID userId = jwtUtils.getUserIdFromToken(jwt);
        Optional<UserEntity> user = userRepository.findById(userId);
        return user.isPresent()
                && user.get().getTokenVersion() == jwtUtils.getTokenVersionFromToken(jwt);
    }

    private String parseJwt(HttpServletRequest request) {
        String headerAuth = request.getHeader("Authorization");
        if (StringUtils.hasText(headerAuth) && headerAuth.startsWith("Bearer ")) {
            return headerAuth.substring(7);
        }
        return null;
    }
}
