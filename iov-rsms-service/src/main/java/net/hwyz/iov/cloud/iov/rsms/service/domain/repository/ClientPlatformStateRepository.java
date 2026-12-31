package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;

import java.util.List;
import java.util.Optional;

public interface ClientPlatformStateRepository {
    Optional<ClientPlatformState> findByClientPlatformId(Long clientPlatformId);
    List<ClientPlatformState> listAll();
    void save(ClientPlatformState state);
}
