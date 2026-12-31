package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.PlatformQuery;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PlatformRepository {
    PageSlice<PlatformTarget> pagePlatforms(PlatformQuery query);

    List<PlatformTarget> listPlatforms(PlatformQuery query);

    Optional<PlatformTarget> findPlatformById(String targetId);

    Optional<PlatformTarget> findPlatformByCode(String role, String code);

    List<PlatformTarget> findPlatformsByIds(Collection<String> targetIds);

    List<PlatformTarget> listAllPlatforms();

    void insertPlatform(PlatformTarget target);

    int updatePlatform(PlatformTarget target, int expectedRowVersion);

    int softDeletePlatform(String targetId, Instant now, String operator);

    Optional<PlatformCredential> findCredentialByRef(String credentialRef);

    void saveCredential(PlatformCredential credential);
}
