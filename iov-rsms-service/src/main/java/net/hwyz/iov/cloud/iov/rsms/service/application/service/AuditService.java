package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AuditRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * 审计服务：记录操作者/时间/对象/前后值（脱敏）/结果。
 */
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditRepository auditRepository;

    public void record(String operator, String action, String objectType, String objectId,
                       Object before, Object after, String result, String errorMessage, String traceId) {
        AuditLog log = AuditLog.builder()
                .auditId(IdGenerator.next("AUD"))
                .operator(operator == null || operator.isBlank() ? "system" : operator)
                .action(action)
                .objectType(objectType)
                .objectId(objectId)
                .beforeValue(SensitiveDataMasker.toMaskedJson(before))
                .afterValue(SensitiveDataMasker.toMaskedJson(after))
                .result(result == null ? "SUCCESS" : result)
                .errorMessage(errorMessage)
                .traceId(traceId)
                .operateTime(Instant.now())
                .createTime(Instant.now())
                .build();
        auditRepository.insert(log);
    }

    public void success(String operator, String action, String objectType, String objectId,
                        Object before, Object after) {
        record(operator, action, objectType, objectId, before, after, "SUCCESS", null, null);
    }

    public void failure(String operator, String action, String objectType, String objectId,
                        Object before, Object after, String errorMessage) {
        record(operator, action, objectType, objectId, before, after, "FAILURE", errorMessage, null);
    }
}
