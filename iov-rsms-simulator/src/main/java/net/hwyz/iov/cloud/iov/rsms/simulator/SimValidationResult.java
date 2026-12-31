package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.ValidationIssue;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SimValidationResult {
    private String status = "VALID";
    private List<ValidationIssue> issues = new ArrayList<>();

    public void add(String type, String severity, String errorCode, String field, String rawValue, String detail) {
        issues.add(new ValidationIssue(type, severity, errorCode, field, rawValue, detail));
    }

    public boolean hasError() {
        return issues.stream().anyMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity()));
    }
}
