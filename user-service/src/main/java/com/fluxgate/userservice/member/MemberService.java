package com.fluxgate.userservice.member;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.auth.RefreshTokenRepository;
import com.fluxgate.userservice.security.Caller;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberService {

    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;

    MemberService(UserRepository users, OrganizationRepository organizations,
            RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.organizations = organizations;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
    }

    public MemberDtos.Me me(Caller caller) {
        var user = users.findByIdAndOrgIdAndRemovedAtIsNull(caller.userId(), caller.orgId())
                .orElseThrow(() -> ApiException.notFound("User"));
        var organization = organizations.findById(caller.orgId())
                .orElseThrow(() -> ApiException.notFound("Organization"));
        return new MemberDtos.Me(user.getId(), user.getEmail(), user.getRole(), organization.getId(),
                organization.getName());
    }

    public boolean isActive(UUID orgId, UUID userId) {
        return users.findByIdAndOrgIdAndRemovedAtIsNull(userId, orgId).isPresent();
    }

    public List<MemberDtos.Member> list(UUID orgId) {
        return users.findByOrgIdAndRemovedAtIsNullOrderByCreatedAt(orgId).stream()
                .map(MemberDtos.Member::from)
                .toList();
    }

    public MemberDtos.Member create(UUID orgId, MemberDtos.CreateMember request) {
        String email = Emails.normalize(request.email());
        if (users.existsByEmailAndRemovedAtIsNull(email)) {
            throw ApiException.conflict("Email is already registered");
        }
        var role = request.role() == null ? Role.MEMBER : request.role();
        var user = new User(orgId, email, passwordEncoder.encode(request.password()), role);
        return MemberDtos.Member.from(users.save(user));
    }

    @Transactional
    public void remove(Caller caller, UUID memberId) {
        organizations.lockById(caller.orgId()).orElseThrow(() -> ApiException.notFound("Organization"));
        // Checked again under the lock: two owners may be removing each other
        var actor = users.findByIdAndOrgIdAndRemovedAtIsNull(caller.userId(), caller.orgId());
        if (actor.isEmpty() || actor.get().getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You are not allowed to do this");
        }
        var member = users.lockActive(memberId, caller.orgId())
                .orElseThrow(() -> ApiException.notFound("Member"));
        if (member.getRole() == Role.OWNER
                && users.countByOrgIdAndRoleAndRemovedAtIsNull(caller.orgId(), Role.OWNER) <= 1) {
            throw ApiException.conflict("The last owner cannot be removed");
        }
        member.remove();
        refreshTokens.revokeByUser(member.getId());
    }
}
