package com.byteurl.workspace.application;

import com.byteurl.identity.IdentityUserLookup;
import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailService;
import com.byteurl.notification.EmailTemplate;
import com.byteurl.shared.ConflictException;
import com.byteurl.shared.ForbiddenException;
import com.byteurl.shared.NotFoundException;
import com.byteurl.shared.ValidationException;
import com.byteurl.workspace.Invitation;
import com.byteurl.workspace.Membership;
import com.byteurl.workspace.Workspace;
import com.byteurl.workspace.WorkspaceProperties;
import com.byteurl.workspace.WorkspaceRole;
import com.byteurl.workspace.WorkspaceService;
import com.byteurl.workspace.persistence.InvitationEntity;
import com.byteurl.workspace.persistence.InvitationRepository;
import com.byteurl.workspace.persistence.MembershipEntity;
import com.byteurl.workspace.persistence.MembershipRepository;
import com.byteurl.workspace.persistence.WorkspaceEntity;
import com.byteurl.workspace.persistence.WorkspaceRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class WorkspaceServiceImpl implements WorkspaceService {

    private static final Duration INVITATION_LIFETIME = Duration.ofDays(7);
    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@\\r\\n]+@[^\\s@\\r\\n]+\\.[^\\s@\\r\\n]+$");

    private final WorkspaceRepository workspaces;
    private final MembershipRepository memberships;
    private final InvitationRepository invitations;
    private final IdentityUserLookup users;
    private final EmailService emailService;
    private final WorkspaceProperties properties;
    private final Clock clock;

    @Override
    public Workspace createPersonalWorkspace(UUID userId, String displayName) {
        if (userId == null || displayName == null || displayName.isBlank()) {
            throw new ValidationException("INVALID_WORKSPACE", "A workspace name is required");
        }
        Instant now = clock.instant();
        WorkspaceEntity workspace =
                workspaces.save(
                        new WorkspaceEntity(UUID.randomUUID(), displayName.trim(), userId, now));
        memberships.save(new MembershipEntity(workspace.id(), userId, WorkspaceRole.OWNER, now));
        return toWorkspace(workspace);
    }

    @PreAuthorize("isAuthenticated()")
    public Invitation createInvitation(
            UUID workspaceId, UUID actorId, String email, WorkspaceRole role) {
        requireRole(workspaceId, actorId, WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        validateEmail(email);
        if (role == WorkspaceRole.OWNER) {
            throw new ValidationException(
                    "INVALID_INVITATION_ROLE", "Invitations cannot grant Owner");
        }
        String token = UUID.randomUUID().toString() + UUID.randomUUID();
        Instant expiresAt = clock.instant().plus(INVITATION_LIFETIME);
        InvitationEntity invitation =
                invitations.save(
                        new InvitationEntity(
                                UUID.randomUUID(),
                                workspaceId,
                                email.trim().toLowerCase(Locale.ROOT),
                                role,
                                hash(token),
                                expiresAt));
        emailService.send(
                new EmailMessage(
                        invitation.email(),
                        EmailTemplate.INVITATION,
                        Map.of(
                                "actionLink",
                                properties.frontendBaseUrl() + "/invitations/accept?token=" + token,
                                "workspaceName",
                                workspaceName(workspaceId))));
        return toInvitation(invitation);
    }

    @PreAuthorize("isAuthenticated()")
    public void acceptInvitation(String token, UUID userId) {
        InvitationEntity invitation =
                invitations
                        .findByTokenHash(hash(token))
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "INVITATION_NOT_FOUND", "Invitation not found"));
        if (invitation.revoked() || invitation.accepted()) {
            throw new ConflictException(
                    "INVITATION_UNAVAILABLE", "Invitation is no longer available");
        }
        if (!clock.instant().isBefore(invitation.expiresAt())) {
            throw new ConflictException("INVITATION_EXPIRED", "Invitation has expired");
        }
        String acceptingEmail =
                users.findEmailByUserId(userId)
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "ACCOUNT_NOT_FOUND", "Account was not found."));
        if (!invitation.email().equalsIgnoreCase(acceptingEmail)) {
            throw new ForbiddenException(
                    "INVITATION_EMAIL_MISMATCH",
                    "This invitation cannot be accepted by this account.");
        }
        memberships.save(
                new MembershipEntity(
                        invitation.workspaceId(), userId, invitation.role(), clock.instant()));
        invitation.accept();
    }

    @PreAuthorize("isAuthenticated()")
    public void revokeInvitation(UUID workspaceId, UUID actorId, UUID invitationId) {
        requireRole(workspaceId, actorId, WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        InvitationEntity invitation =
                invitations
                        .findById(invitationId)
                        .filter(candidate -> candidate.workspaceId().equals(workspaceId))
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "INVITATION_NOT_FOUND", "Invitation not found"));
        invitation.revoke();
    }

    @Override
    @PreAuthorize("isAuthenticated()")
    public Membership changeRole(
            UUID workspaceId, UUID actorId, UUID memberId, WorkspaceRole role) {
        MembershipEntity actor =
                requireRole(workspaceId, actorId, WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        MembershipEntity member = requireMember(workspaceId, memberId);
        if (role == WorkspaceRole.OWNER && actor.role() != WorkspaceRole.OWNER) {
            throw new ForbiddenException(
                    "WORKSPACE_ROLE_FORBIDDEN", "Only the Owner can transfer ownership");
        }
        if (member.role() == WorkspaceRole.OWNER
                && role != WorkspaceRole.OWNER
                && memberships.countByWorkspaceIdAndRole(workspaceId, WorkspaceRole.OWNER) == 1) {
            throw new ConflictException("LAST_OWNER", "The last Owner cannot be demoted");
        }
        member.changeRole(role);
        return toMembership(member);
    }

    @Override
    @PreAuthorize("isAuthenticated()")
    public void removeMember(UUID workspaceId, UUID actorId, UUID memberId) {
        MembershipEntity actor =
                requireRole(workspaceId, actorId, WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        MembershipEntity member = requireMember(workspaceId, memberId);
        if (member.role() == WorkspaceRole.OWNER) {
            throw new ConflictException("OWNER_REQUIRED", "An Owner cannot be removed");
        }
        if (actor.role() == WorkspaceRole.ADMIN && member.role() == WorkspaceRole.ADMIN) {
            throw new ForbiddenException(
                    "WORKSPACE_ROLE_FORBIDDEN", "Admins cannot remove another Admin");
        }
        memberships.delete(member);
    }

    @Override
    @PreAuthorize("isAuthenticated()")
    public void leave(UUID workspaceId, UUID userId) {
        MembershipEntity member = requireMember(workspaceId, userId);
        if (member.role() == WorkspaceRole.OWNER
                && memberships.countByWorkspaceIdAndRole(workspaceId, WorkspaceRole.OWNER) == 1) {
            throw new ConflictException("LAST_OWNER", "The last Owner cannot leave");
        }
        memberships.delete(member);
    }

    private MembershipEntity requireRole(UUID workspaceId, UUID userId, WorkspaceRole... allowed) {
        MembershipEntity member = requireMember(workspaceId, userId);
        for (WorkspaceRole role : allowed) {
            if (member.role() == role) {
                return member;
            }
        }
        throw new ForbiddenException("WORKSPACE_ROLE_FORBIDDEN", "Insufficient workspace role");
    }

    private MembershipEntity requireMember(UUID workspaceId, UUID userId) {
        return memberships
                .findByWorkspaceIdAndUserId(workspaceId, userId)
                .orElseThrow(
                        () -> new NotFoundException("WORKSPACE_NOT_FOUND", "Workspace not found"));
    }

    private String workspaceName(UUID workspaceId) {
        return workspaces
                .findById(workspaceId)
                .map(WorkspaceEntity::name)
                .orElseThrow(
                        () -> new NotFoundException("WORKSPACE_NOT_FOUND", "Workspace not found"));
    }

    private static void validateEmail(String email) {
        if (email == null || email.length() > 254 || !EMAIL.matcher(email.trim()).matches()) {
            throw new ValidationException("INVALID_INVITATION_EMAIL", "A valid email is required");
        }
    }

    private static String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }

    private static Workspace toWorkspace(WorkspaceEntity entity) {
        return new Workspace(entity.id(), entity.name(), entity.ownerId(), entity.createdAt());
    }

    private static Membership toMembership(MembershipEntity entity) {
        return new Membership(
                entity.workspaceId(), entity.userId(), entity.role(), entity.createdAt());
    }

    private static Invitation toInvitation(InvitationEntity entity) {
        return new Invitation(
                entity.id(),
                entity.workspaceId(),
                entity.email(),
                entity.role(),
                entity.expiresAt(),
                entity.revoked(),
                entity.accepted());
    }
}
