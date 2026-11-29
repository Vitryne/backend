-- Logo e banner da loja também vêm do upload. store_slot marca a imagem em uso
-- pela loja (LOGO ou BANNER); em uso, ela não entra na limpeza das órfãs.
ALTER TABLE uploaded_image ADD COLUMN store_slot VARCHAR(10);

-- Uma imagem serve a um produto ou à loja, nunca aos dois.
ALTER TABLE uploaded_image
    ADD CONSTRAINT ck_uploaded_image_single_use CHECK (product_id IS NULL OR store_slot IS NULL);

-- Uma logo e um banner por loja.
CREATE UNIQUE INDEX uq_uploaded_image_store_slot
    ON uploaded_image (store_id, store_slot) WHERE store_slot IS NOT NULL;

DROP INDEX idx_uploaded_image_orphan;
CREATE INDEX idx_uploaded_image_orphan
    ON uploaded_image (orphaned_since) WHERE product_id IS NULL AND store_slot IS NULL;
