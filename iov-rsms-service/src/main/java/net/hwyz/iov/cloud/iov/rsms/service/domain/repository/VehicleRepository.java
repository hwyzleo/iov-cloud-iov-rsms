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

    /**
     * 仅更新车辆运行状态列（不更新配置列，不推进/校验 row_version）。
     * 用于高频报文接入，避免运行状态上报与配置乐观锁互相影响或覆盖配置。
     */
    int updateRuntimeStatus(VehicleAccess vehicle);

    /**
     * 仅更新会话相关运行状态列（上报状态/异常原因/最近接收时间/更新时间），
     * 不更新配置列、不推进 row_version、不覆盖采样/报文/转发/应答等其它运行字段。
     * lastReceiveTime 为 null 时不更新该列。
     */
    int updateVehicleSessionStatus(String vin, String reportStatus, String abnormalReason,
                                   Instant lastReceiveTime, Instant updateTime);

    List<VehicleTarget> listTargetsByVin(String vin);

    List<VehicleTarget> listAllActiveVehicleTargets();

    void upsertTarget(VehicleTarget target);

    void deactivateTargetsNotIn(String vin, List<String> keepTargetIds, Instant now);

    void insertHistory(VehicleHistory history);

    List<VehicleHistory> listHistory(String vin);
}
