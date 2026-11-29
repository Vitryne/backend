package com.vitryne.api.store.service;

import com.vitryne.api.image.enums.StoreImageSlot;
import com.vitryne.api.image.service.ImageService;
import com.vitryne.api.shared.dto.AddressResponseDTO;
import com.vitryne.api.shared.exception.InvalidInputException;
import com.vitryne.api.store.dto.StoreProfileResponseDTO;
import com.vitryne.api.store.dto.UpdateStoreImagesRequestDTO;
import com.vitryne.api.store.entity.Store;
import com.vitryne.api.store.repository.StoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@RequiredArgsConstructor
@Service
public class StoreProfileService {

    private final StoreRepository storeRepository;
    private final ImageService imageService;

    /** Loja do lojista do token; não há parâmetro de id, então não alcança loja de outro lojista. */
    @Transactional(readOnly = true)
    public StoreProfileResponseDTO me(Long ownerId) {
        Store store = storeRepository.findProfileByOwnerId(ownerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Loja não encontrada para o usuário autenticado"
                ));

        return toProfile(store);
    }

    /**
     * Troca a logo e/ou o banner da loja do token por imagens que ela mesma enviou.
     * A imagem substituída fica livre e é apagada pela limpeza das órfãs.
     */
    @Transactional
    public StoreProfileResponseDTO updateImages(Long ownerId, UpdateStoreImagesRequestDTO request) {
        String photoUrl = normalize(request.photoUrl(), "photoUrl");
        String bannerUrl = normalize(request.bannerUrl(), "bannerUrl");

        if (photoUrl == null && bannerUrl == null) {
            throw new InvalidInputException("Envie photoUrl, bannerUrl ou os dois");
        }
        if (photoUrl != null && photoUrl.equals(bannerUrl)) {
            throw new InvalidInputException("A logo e o banner precisam ser imagens diferentes");
        }

        Store store = storeRepository.findProfileByOwnerId(ownerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Loja não encontrada para o usuário autenticado"
                ));

        if (photoUrl != null) {
            imageService.useAsStoreImage(store, StoreImageSlot.LOGO, photoUrl);
            store.changePhoto(photoUrl);
        }
        if (bannerUrl != null) {
            imageService.useAsStoreImage(store, StoreImageSlot.BANNER, bannerUrl);
            store.changeBanner(bannerUrl);
        }

        return toProfile(store);
    }

    private static String normalize(String url, String field) {
        if (url == null) {
            return null;
        }
        if (url.isBlank()) {
            throw new InvalidInputException(field + " não pode ser vazio");
        }
        return url.trim();
    }

    private static StoreProfileResponseDTO toProfile(Store store) {
        return new StoreProfileResponseDTO(
                store.getId(),
                store.getName(),
                store.getOwner().getEmail(),
                store.getPhotoUrl(),
                store.getBannerUrl(),
                AddressResponseDTO.from(store.getAddress()),
                store.getMainCategory(),
                store.getDeliveryRadiusKm(),
                store.getPreparationTimeMinutes()
        );
    }
}
