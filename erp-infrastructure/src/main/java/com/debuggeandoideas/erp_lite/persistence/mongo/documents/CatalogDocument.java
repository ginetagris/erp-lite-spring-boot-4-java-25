package com.debuggeandoideas.erp_lite.persistence.mongo.documents;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "catalogs")
public class CatalogDocument {

    @Id
    private String id;

    private Boolean active;

    private CatalogType catalogType;

    private Instant createdAt;

    private String description;

    private List<CatalogItem> items;

    private String name;

    private Instant updatedAt;
}
