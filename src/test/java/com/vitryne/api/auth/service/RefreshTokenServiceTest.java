package com.vitryne.api.auth.service;

import com.vitryne.api.auth.entity.RefreshToken;
import com.vitryne.api.auth.repository.RefreshTokenRepository;
import com.vitryne.api.shared.entity.User;
import com.vitryne.api.shared.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock
    private RefreshTokenRepository repository;

    private RefreshTokenService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new RefreshTokenService(repository, Duration.ofDays(30));
        user = new User("loja@email.com", "hash", UserRole.STORE);
    }

    private RefreshToken issueAndCapture() {
        String raw = service.issue(user);
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getTokenHash()).hasSize(64).isNotEqualTo(raw);
        return captor.getValue();
    }

    @Test
    void issueStoresOnlyTheHashAndSetsThirtyDayExpiry() {
        RefreshToken saved = issueAndCapture();

        assertThat(saved.getExpiresAt())
                .isBetween(Instant.now().plus(Duration.ofDays(30)).minusSeconds(5),
                        Instant.now().plus(Duration.ofDays(30)).plusSeconds(5));
    }

    @Test
    void rotateRevokesCurrentAndIssuesNewTokenInSameFamily() {
        RefreshToken current = new RefreshToken(user, "hash", "family-1", Instant.now().plusSeconds(60));
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(current));

        RefreshTokenService.Rotation rotation = service.rotate("raw");

        assertThat(current.isRevoked()).isTrue();
        assertThat(rotation.refreshToken()).isNotBlank().isNotEqualTo("raw");
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getFamilyId()).isEqualTo("family-1");
    }

    @Test
    void rotateRejectsUnknownToken() {
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rotate("raw"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void rotateRejectsExpiredToken() {
        RefreshToken expired = new RefreshToken(user, "hash", "family-1", Instant.now().minusSeconds(1));
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.rotate("raw")).isInstanceOf(ResponseStatusException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void reusedTokenRevokesWholeFamily() {
        RefreshToken used = new RefreshToken(user, "hash", "family-1", Instant.now().plusSeconds(60));
        used.revoke(Instant.now());
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(used));

        assertThatThrownBy(() -> service.rotate("raw")).isInstanceOf(ResponseStatusException.class);

        verify(repository).revokeFamily(org.mockito.ArgumentMatchers.eq("family-1"), any());
        verify(repository, never()).save(any());
    }

    @Test
    void rotateRejectsInactiveUserAndRevokesFamily() {
        user.setActive(false);
        RefreshToken current = new RefreshToken(user, "hash", "family-1", Instant.now().plusSeconds(60));
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.rotate("raw")).isInstanceOf(ResponseStatusException.class);

        verify(repository).revokeFamily(org.mockito.ArgumentMatchers.eq("family-1"), any());
    }

    @Test
    void revokeOfUnknownTokenIsSilent() {
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        service.revoke("raw");

        verify(repository, never()).revokeFamily(anyString(), any());
    }
}
