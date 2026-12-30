package com.byteurl.workspace.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.byteurl.identity.IdentityUserLookup;
import com.byteurl.notification.EmailService;
import com.byteurl.shared.ForbiddenException;
import com.byteurl.workspace.WorkspaceProperties;
import com.byteurl.workspace.WorkspaceRole;
import com.byteurl.workspace.persistence.InvitationEntity;
import com.byteurl.workspace.persistence.InvitationRepository;
import com.byteurl.workspace.persistence.MembershipEntity;
import com.byteurl.workspace.persistence.MembershipRepository;
import com.byteurl.workspace.persistence.WorkspaceRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkspaceServiceImplTests {

    private static final Instant NOW = Instant.parse("2026-12-24T00:00:00Z");

    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final InvitationRepository invitations = mock(InvitationRepository.class);
    private final IdentityUserLookup users = mock(IdentityUserLookup.class);
    private final WorkspaceServiceImpl service =
            new WorkspaceServiceImpl(
                    mock(WorkspaceRepository.class),
                    memberships,
                    invitations,
                    users,
                    mock(EmailService.class),
                    new WorkspaceProperties("https://byteurl.example"),
                    Clock.fixed(NOW, ZoneOffset.UTC));

    private InvitationEntity invitation;
    private UUID userId;

    @BeforeEach
    void setUp() {
        invitation =
                new InvitationEntity(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "invitee@example.com",
                        WorkspaceRole.MEMBER,
                        "token-hash",
                        NOW.plusSeconds(60));
        userId = UUID.randomUUID();

        when(invitations.findByTokenHash(anyString())).thenReturn(Optional.of(invitation));
    }

    @Test
    void rejectsAcceptanceByAccountWithDifferentEmail() {
        when(users.findEmailByUserId(userId)).thenReturn(Optional.of("someone-else@example.com"));

        assertThatThrownBy(() -> service.acceptInvitation("raw-token", userId))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("This invitation cannot be accepted by this account.");

        verify(memberships, never()).save(any(MembershipEntity.class));
        assertThat(invitation.accepted()).isFalse();
    }

    @Test
    void acceptsInvitationForMatchingEmailRegardlessOfCase() {
        when(users.findEmailByUserId(userId)).thenReturn(Optional.of("INVITEE@EXAMPLE.COM"));

        service.acceptInvitation("raw-token", userId);

        verify(memberships)
                .save(
                        org.mockito.ArgumentMatchers.argThat(
                                membership ->
                                        membership.userId().equals(userId)
                                                && membership
                                                        .workspaceId()
                                                        .equals(invitation.workspaceId())
                                                && membership.role() == WorkspaceRole.MEMBER));
        assertThat(invitation.accepted()).isTrue();
    }
}
