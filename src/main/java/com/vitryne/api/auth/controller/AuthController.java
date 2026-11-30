package com.vitryne.api.auth.controller;

import com.vitryne.api.auth.dto.LoginRequestDTO;
import com.vitryne.api.auth.dto.LoginResponseDTO;
import com.vitryne.api.auth.dto.RefreshRequestDTO;
import com.vitryne.api.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/auth")
@Tag(name = "Autenticação", description = "Login e emissão de token")
public class AuthController {

    private final AuthService authService;

    @Operation(
            operationId = "login",
            summary = "Autenticar usuário",
            description = """
            Valida e-mail e senha e retorna um JWT (accessToken, curto) e um
            refreshToken (longo, uso único). Envie o accessToken nas demais
            requisições no header Authorization: Bearer <token>.
            """
    )
    @ApiResponse(responseCode = "200", description = "Autenticado")
    @ApiResponse(responseCode = "401", description = "Credenciais inválidas")
    @PostMapping(
            value = "/login",
            consumes = "application/json",
            produces = "application/json"
    )
    public ResponseEntity<LoginResponseDTO> login(
            @Valid @RequestBody LoginRequestDTO request
    ) {
        return ResponseEntity.ok(authService.login(request));
    }

    @Operation(
            operationId = "refresh",
            summary = "Renovar access token",
            description = """
            Troca o refresh token por um novo par (accessToken e refreshToken).
            O refresh token enviado é invalidado; guarde o novo. Reutilizar um
            token já trocado revoga a sessão inteira.
            """
    )
    @ApiResponse(responseCode = "200", description = "Novo par de tokens")
    @ApiResponse(responseCode = "401", description = "Refresh token inválido, expirado ou revogado")
    @PostMapping(
            value = "/refresh",
            consumes = "application/json",
            produces = "application/json"
    )
    public ResponseEntity<LoginResponseDTO> refresh(
            @Valid @RequestBody RefreshRequestDTO request
    ) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @Operation(
            operationId = "logout",
            summary = "Encerrar sessão",
            description = "Revoga o refresh token e os tokens da mesma sessão. Idempotente."
    )
    @ApiResponse(responseCode = "204", description = "Sessão encerrada")
    @PostMapping(value = "/logout", consumes = "application/json")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequestDTO request) {
        authService.logout(request);
        return ResponseEntity.noContent().build();
    }
}
