package com.debuggeandoideas.erp_lite.documents;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "product_documents")
public class ProductDocument {

    @Id
    private String id;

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
