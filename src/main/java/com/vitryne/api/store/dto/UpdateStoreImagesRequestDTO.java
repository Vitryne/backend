package com.vitryne.api.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = """
        Logo e banner da loja. Envie as imagens antes por POST /uploads/images e use as
        URLs devolvidas. Campo ausente ou null mantém a imagem atual; envie ao menos um.
        """)
public record UpdateStoreImagesRequestDTO(
        @Schema(description = "URL da logo, devolvida por POST /uploads/images",
                example = "https://res.cloudinary.com/demo/image/upload/v1/vitryne/stores/3/products/logo.png")
        @Size(max = 2048)
        String photoUrl,

        @Schema(description = "URL do banner, devolvida por POST /uploads/images",
                example = "https://res.cloudinary.com/demo/image/upload/v1/vitryne/stores/3/products/banner.jpg")
        @Size(max = 2048)
        String bannerUrl
) {
}
