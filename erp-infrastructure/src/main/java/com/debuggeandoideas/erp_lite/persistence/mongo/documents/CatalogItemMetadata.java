package com.debuggeandoideas.erp_lite.persistence.mongo.documents;

import java.math.BigDecimal;
import java.util.List;

public record CatalogItemMetadata(
        String icon,
        String color,
        BigDecimal fee,
        List<String> nextStatuses,
        BigDecimal cost,
        Integer estimatedDays,
        String flag,
        String currency,
        String phonePrefix,
        String symbol,
        Integer decimalPlaces
) {
}
