package com.debuggeandoideas.erp_lite.persistence.mongo.documents;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "product_documents")
public class ProductInCatalogDocument {

    @Id
    private String id;

    @Field(name = "active")
    private Boolean active;

    private String categoryId;

    private String categoryName;

    private Instant createdAt;

    private String currency;

    private String description;

    private String imageUrl;

    private String name;

    private BigDecimal price;

    private String sku;

    private ProductSpecifications specifications;

    private Integer stock;

    private List<String> tags;

    private Instant updatedAt;
}
