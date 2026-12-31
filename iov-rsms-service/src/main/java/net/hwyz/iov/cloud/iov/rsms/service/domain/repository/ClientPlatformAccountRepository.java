package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformAccount;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ClientPlatformAccountRepository {
    List<ClientPlatformAccount> listByClientPlatformId(Long clientPlatformId);
    List<ClientPlatformAccount> listEnabledByClientPlatformId(Long clientPlatformId);
    Optional<ClientPlatformAccount> findById(Long id);
    Optional<ClientPlatformAccount> findByUsername(Long clientPlatformId, String username);
    long countByClientPlatformId(Long clientPlatformId);
    void insert(ClientPlatformAccount account);
    int update(ClientPlatformAccount account, int expectedRowVersion);
    int softDelete(Long id, Instant now, String operator);
}
