package com.utm.backofficebff.service;

import com.utm.backofficebff.viewmodel.AuthenticatedUser;
import com.utm.contracts.security.UtmRole;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

@Component
public class BffAuthenticatedUserExtractor {

    private static final String REALM_ACCESS_CLAIM = "realm_access";
    private static final String ROLES_CLAIM = "roles";

    public AuthenticatedUser extractUser(OAuth2User principal) {
        if (principal == null) {
            return AuthenticatedUser.anonymous();
        }

        String username = principal.getAttribute("preferred_username");
        if (username == null || username.isBlank()) {
            username = principal.getName();
        }

        String email = principal.getAttribute("email");
        String fullName = principal.getAttribute("name");
        if (fullName == null || fullName.isBlank()) {
            String givenName = principal.getAttribute("given_name");
            String familyName = principal.getAttribute("family_name");
            fullName = ((givenName != null ? givenName : "") + " " + (familyName != null ? familyName : "")).trim();
        }

        List<String> rawRoles = extractRawRoles(principal);
        String orgId = principal.getAttribute("orgId");
        if (orgId == null || orgId.isBlank()) {
            orgId = principal.getAttribute("organizationId");
        }

        return new AuthenticatedUser(username, email, fullName, rawRoles, orgId);
    }

    public Set<UtmRole> extractCanonicalRoles(OAuth2User principal) {
        EnumSet<UtmRole> canonical = EnumSet.noneOf(UtmRole.class);
        if (principal == null) {
            return canonical;
        }
        for (String rawRole : extractRawRoles(principal)) {
            if (UtmRole.isValid(rawRole)) {
                canonical.add(UtmRole.fromValue(rawRole));
            }
        }
        return canonical;
    }

    public List<String> toCanonicalRoleNames(Set<UtmRole> roles) {
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        return roles.stream().map(UtmRole::roleName).toList();
    }

    private List<String> extractRawRoles(OAuth2User principal) {
        Set<String> collected = new LinkedHashSet<>();
        if (principal.getAuthorities() != null) {
            for (GrantedAuthority authority : principal.getAuthorities()) {
                String value = authority != null ? authority.getAuthority() : null;
                if (value != null && value.startsWith("ROLE_") && value.length() > 5) {
                    collected.add(value.substring(5));
                }
            }
        }
        if (collected.isEmpty()
                && principal.getAttribute(REALM_ACCESS_CLAIM) instanceof Map<?, ?> realmAccess
                && realmAccess.get(ROLES_CLAIM) instanceof Collection<?> roleList) {
            for (Object entry : roleList) {
                if (entry instanceof String role && !role.isBlank()) {
                    collected.add(role.trim());
                }
            }
        }
        return List.copyOf(collected);
    }
}
