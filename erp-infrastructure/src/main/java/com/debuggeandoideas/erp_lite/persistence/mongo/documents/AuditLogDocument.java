package com.debuggeandoideas.erp_lite.persistence.mongo.documents;

import lombok.*;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "audit_logs")
public class AuditLogDocument {

    @Id
    private ObjectId id;

    private String className;

    private String endpoint;

    private String errorMessage;

    private Long executionTimeMs;

    private String ipAddress;

    private String methodName;

    private Boolean success;

    private Instant timestamp;

    private String userId;
}
