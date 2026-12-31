package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface VehicleRepository {
    PageSlice<VehicleAccess> pageVehicles(VehicleQuery query);

    List<VehicleAccess> listVehicles(VehicleQuery query);

    Optional<VehicleAccess> findByVin(String vin);

    void insertVehicle(VehicleAccess vehicle);

    int updateVehicle(VehicleAccess vehicle, int expectedRowVersion);

    List<VehicleTarget> listTargetsByVin(String vin);

    List<VehicleTarget> listAllActiveVehicleTargets();

    void upsertTarget(VehicleTarget target);

    void deactivateTargetsNotIn(String vin, List<String> keepTargetIds, Instant now);

    void insertHistory(VehicleHistory history);

    List<VehicleHistory> listHistory(String vin);
}
