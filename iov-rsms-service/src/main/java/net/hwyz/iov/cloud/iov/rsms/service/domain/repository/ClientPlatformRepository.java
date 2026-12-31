package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClientPlatformRepository {
    PageSlice<ClientPlatform> page(ClientPlatformQuery query);
    List<ClientPlatform> list(ClientPlatformQuery query);
    List<ClientPlatform> listAll();
    List<ClientPlatform> listByIds(Collection<Long> ids);
    Optional<ClientPlatform> findById(Long id);
    Optional<ClientPlatform> findByServerAndUniqueCode(String serverPlatformCode, String uniqueCode);
    List<ClientPlatform> listByServerPlatformCode(String serverPlatformCode);
    void insert(ClientPlatform platform);
    int update(ClientPlatform platform, int expectedRowVersion);
    int softDelete(Long id, Instant now, String operator);
}
