package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.CommandQuery;

import java.util.List;
import java.util.Optional;

public interface ClientPlatformCmdRepository {
    void insert(ClientPlatformCmd cmd);
    void update(ClientPlatformCmd cmd);
    Optional<ClientPlatformCmd> findById(Long id);
    Optional<ClientPlatformCmd> findByCommandId(String commandId);
    PageSlice<ClientPlatformCmd> page(CommandQuery query);
    List<ClientPlatformCmd> listRecentByClientPlatformId(Long clientPlatformId, int limit);
    List<ClientPlatformCmd> listByStatusAndTypes(String status, List<String> cmdTypes);
    long countByClientPlatformId(Long clientPlatformId);
}
