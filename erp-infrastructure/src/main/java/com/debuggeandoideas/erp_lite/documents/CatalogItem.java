package com.debuggeandoideas.erp_lite.documents;

public record CatalogItem(
        String id,
        String code,
        String value,
        String description,
        int displayOrder,
        CatalogItemMetadata metadata
) {
}
