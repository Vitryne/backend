package com.vitryne.api.store.controller;

import com.vitryne.api.shared.security.AuthenticatedUser;
import com.vitryne.api.store.dto.StoreProfileResponseDTO;
import com.vitryne.api.store.dto.UpdateStoreImagesRequestDTO;
import com.vitryne.api.store.service.StoreProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@PreAuthorize("hasRole('STORE')")
@Tag(name = "Perfil da loja", description = "Dados da loja do lojista autenticado")
@SecurityRequirement(name = "bearerAuth")
public class StoreProfileController {

    private final StoreProfileService storeProfileService;

    @GetMapping("/store/me")
    @Operation(
            operationId = "getMyStore",
            summary = "Consultar minha loja",
            description = """
                    Retorna a loja do lojista do token: id, nome, e-mail de login do lojista, logo, banner, endereço, categoria
                    principal, raio de entrega e tempo de preparo. Não recebe id, então só
                    alcança a loja do próprio lojista. Não retorna CNPJ, razão social nem
                    dados bancários.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Loja do lojista", useReturnTypeSchema = true),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado",
                    content = @Content),
            @ApiResponse(responseCode = "403", description = "O usuário autenticado não possui o papel STORE",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Lojista do token sem loja cadastrada",
                    content = @Content)
    })
    public ResponseEntity<StoreProfileResponseDTO> me(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(storeProfileService.me(AuthenticatedUser.id(jwt)));
    }

    @PatchMapping("/store/me/images")
    @Operation(
            operationId = "updateMyStoreImages",
            summary = "Alterar logo e banner da minha loja",
            description = """
                    Define a logo (photoUrl) e/ou o banner (bannerUrl) da loja do token.
                    Usada logo após o cadastro e nos modais de logo e capa do Perfil da loja.

                    Fluxo: envie as imagens por POST /uploads/images e mande aqui as URLs devolvidas.
                    Só são aceitas imagens enviadas pela própria loja que não estejam em um produto.
                    Campo ausente ou null mantém a imagem atual; envie ao menos um.

                    A imagem substituída é apagada pela limpeza das imagens sem uso (após 24h).
                    Logo e banner em uso nunca são apagados.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Loja com as imagens atualizadas",
                    useReturnTypeSchema = true),
            @ApiResponse(
                    responseCode = "400",
                    description = """
                            Nenhum campo enviado, URL vazia, mesma imagem para logo e banner, imagem que não
                            foi enviada por esta loja ou que já está em uso em produto ou no outro lugar
                            """,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)
                    )
            ),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado",
                    content = @Content),
            @ApiResponse(responseCode = "403", description = "O usuário autenticado não possui o papel STORE",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Lojista do token sem loja cadastrada",
                    content = @Content)
    })
    public ResponseEntity<StoreProfileResponseDTO> updateImages(
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateStoreImagesRequestDTO request
    ) {
        return ResponseEntity.ok(storeProfileService.updateImages(AuthenticatedUser.id(jwt), request));
    }
}
