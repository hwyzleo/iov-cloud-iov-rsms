package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ServerPlatformRepository {
    PageSlice<ServerPlatform> page(ServerPlatformQuery query);
    List<ServerPlatform> list(ServerPlatformQuery query);
    List<ServerPlatform> listOptions();
    Optional<ServerPlatform> findById(Long id);
    Optional<ServerPlatform> findByCode(String code);
    void insert(ServerPlatform platform);
    int update(ServerPlatform platform, int expectedRowVersion);
    int softDelete(Long id, Instant now, String operator);
    Optional<PlatformCredential> findCredentialByRef(String credentialRef);
    void saveCredential(PlatformCredential credential);
}
