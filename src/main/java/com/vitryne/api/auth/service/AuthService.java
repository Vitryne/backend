package com.vitryne.api.auth.service;

import com.vitryne.api.auth.dto.LoginRequestDTO;
import com.vitryne.api.auth.dto.LoginResponseDTO;
import com.vitryne.api.auth.dto.RefreshRequestDTO;
import com.vitryne.api.shared.entity.User;
import com.vitryne.api.shared.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Credenciais inválidas";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final String dummyHash;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService,
            RefreshTokenService refreshTokenService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.dummyHash = passwordEncoder.encode("dummy-password");
    }

    public LoginResponseDTO login(LoginRequestDTO request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);

        if (user == null || !passwordMatches || !user.isActive()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    INVALID_CREDENTIALS
            );
        }

        return response(user, refreshTokenService.issue(user));
    }

    public LoginResponseDTO refresh(RefreshRequestDTO request) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(request.refreshToken());
        return response(rotation.user(), rotation.refreshToken());
    }

    public void logout(RefreshRequestDTO request) {
        refreshTokenService.revoke(request.refreshToken());
    }

    private LoginResponseDTO response(User user, String refreshToken) {
        return new LoginResponseDTO(
                tokenService.generate(user),
                "Bearer",
                tokenService.getExpirationSeconds(),
                refreshToken
        );
    }
}
