package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.LoginHistoryQuery;

import java.util.List;
import java.util.Optional;

public interface ClientPlatformLoginHistoryRepository {
    void insert(ClientPlatformLoginHistory history);
    PageSlice<ClientPlatformLoginHistory> page(LoginHistoryQuery query);
    List<ClientPlatformLoginHistory> listByClientPlatformId(Long clientPlatformId);
    Optional<ClientPlatformLoginHistory> findLatestByClientPlatformId(Long clientPlatformId);
    void update(ClientPlatformLoginHistory history);
}
