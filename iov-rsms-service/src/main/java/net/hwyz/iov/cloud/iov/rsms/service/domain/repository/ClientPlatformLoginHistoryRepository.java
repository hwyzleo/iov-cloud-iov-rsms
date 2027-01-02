package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.LoginHistoryQuery;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ClientPlatformLoginHistoryRepository {
    void insert(ClientPlatformLoginHistory history);
    PageSlice<ClientPlatformLoginHistory> page(LoginHistoryQuery query);
    List<ClientPlatformLoginHistory> listByClientPlatformId(Long clientPlatformId);
    /** 按登录时间范围（含端点）查询有效登录历史，用于报告聚合。 */
    List<ClientPlatformLoginHistory> listByLoginTimeRange(Instant from, Instant to);
    Optional<ClientPlatformLoginHistory> findLatestByClientPlatformId(Long clientPlatformId);
    void update(ClientPlatformLoginHistory history);
}
