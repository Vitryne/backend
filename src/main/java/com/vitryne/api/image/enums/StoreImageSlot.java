package com.vitryne.api.image.enums;

/** Lugar da imagem na loja: a logo (photoUrl) ou o banner (bannerUrl). */
public enum StoreImageSlot {
    LOGO("logo"),
    BANNER("banner");

    private final String label;

    StoreImageSlot(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
