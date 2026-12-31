package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.ValidationIssue;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ValidationOutcome {
    private List<ValidationIssue> issues = new ArrayList<>();
    private ValidationStatus status = ValidationStatus.VALID;
    private String errorCode;
    private String errorMessage;
}
