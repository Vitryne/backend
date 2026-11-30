package com.vitryne.api.auth.service;

import com.vitryne.api.auth.entity.RefreshToken;
import com.vitryne.api.auth.repository.RefreshTokenRepository;
import com.vitryne.api.shared.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final String INVALID_REFRESH = "Refresh token inválido ou expirado";

    private final RefreshTokenRepository repository;
    private final Duration lifetime;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(
            RefreshTokenRepository repository,
            @Value("${jwt.refresh-expiration:30d}") Duration lifetime
    ) {
        this.repository = repository;
        this.lifetime = lifetime;
    }

    @Transactional
    public String issue(User user) {
        return create(user, UUID.randomUUID().toString());
    }


    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Rotation rotate(String rawToken) {
        Instant now = Instant.now();
        RefreshToken current = repository.findByTokenHash(hash(rawToken))
                .orElseThrow(RefreshTokenService::invalid);

        if (current.isRevoked()) {
            repository.revokeFamily(current.getFamilyId(), now);
            throw invalid();
        }
        if (current.isExpired(now)) {
            throw invalid();
        }

        User user = current.getUser();
        if (!user.isActive()) {
            repository.revokeFamily(current.getFamilyId(), now);
            throw invalid();
        }

        current.revoke(now);
        return new Rotation(user, create(user, current.getFamilyId()));
    }

    @Transactional
    public void revoke(String rawToken) {
        repository.findByTokenHash(hash(rawToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    @Transactional
    public int purgeExpired() {
        return repository.deleteExpiredBefore(Instant.now().minus(Duration.ofDays(1)));
    }

    private String create(User user, String familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        repository.save(new RefreshToken(user, hash(raw), familyId, Instant.now().plus(lifetime)));
        return raw;
    }

    private static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
    }

    public record Rotation(User user, String refreshToken) {}
}
