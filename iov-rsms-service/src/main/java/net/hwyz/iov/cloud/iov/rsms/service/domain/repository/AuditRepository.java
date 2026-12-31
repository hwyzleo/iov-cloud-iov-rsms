package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;

import java.util.List;

public interface AuditRepository {
    void insert(AuditLog log);

    List<AuditLog> listRecent(int limit);

    List<AuditLog> listByObject(String objectType, String objectId);
}
