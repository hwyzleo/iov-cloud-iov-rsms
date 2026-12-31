package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RequestParseSupport;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleDownlinkCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleAppService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleDownlinkService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbDownlinkEncoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 上报车辆准入与监管数据查询 API（/api/mpt/rsms/v1/vehicles）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/vehicles")
public class VehicleController {

    private final VehicleAppService vehicleAppService;
    private final VehicleDownlinkService vehicleDownlinkService;

    @RequiresPermissions("iov:rsms:vehicle:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "terminalId", required = false) String terminalId,
            @RequestParam(value = "regionCode", required = false) String regionCode,
            @RequestParam(value = "accessStatus", required = false) String accessStatus,
            @RequestParam(value = "reportStatus", required = false) String reportStatus) {
        VehicleQuery query = new VehicleQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setVin(vin);
        query.setModelCode(modelCode);
        query.setTerminalId(terminalId);
        query.setRegionCode(regionCode);
        query.setAccessStatus(accessStatus);
        query.setReportStatus(reportStatus);
        return ApiResponse.ok(RsmsWebSupport.pageView(vehicleAppService.list(query), pageNum, pageSize,
                RsmsWebAssembler::vehicleView));
    }

    @RequiresPermissions("iov:rsms:vehicle:export")
    @GetMapping("/export")
    public ApiResponse<List<Map<String, Object>>> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "terminalId", required = false) String terminalId,
            @RequestParam(value = "regionCode", required = false) String regionCode,
            @RequestParam(value = "accessStatus", required = false) String accessStatus,
            @RequestParam(value = "reportStatus", required = false) String reportStatus) {
        VehicleQuery query = new VehicleQuery();
        query.setVin(vin);
        query.setModelCode(modelCode);
        query.setTerminalId(terminalId);
        query.setRegionCode(regionCode);
        query.setAccessStatus(accessStatus);
        query.setReportStatus(reportStatus);
        return ApiResponse.ok(vehicleAppService.export(query, OperatorResolver.currentOperator()).stream()
                .map(RsmsWebAssembler::vehicleView).toList());
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("vin") String vin) {
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(vehicleAppService.detail(vin)));
    }

    @RequiresPermissions("iov:rsms:vehicle:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid VehicleCommand command) {
        VehicleDetail detail = vehicleAppService.create(command, OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(detail));
    }

    @RequiresPermissions("iov:rsms:vehicle:edit")
    @PutMapping("/{vin}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("vin") String vin,
                                                   @RequestBody VehicleCommand command) {
        VehicleDetail detail = vehicleAppService.update(vin, command, OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(detail));
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}/history")
    public ApiResponse<List<Map<String, Object>>> history(@PathVariable("vin") String vin) {
        List<VehicleHistory> history = vehicleAppService.history(vin);
        return ApiResponse.ok(history.stream().map(RsmsWebAssembler::historyView).toList());
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}/latest-state")
    public ApiResponse<Map<String, Object>> latestState(@PathVariable("vin") String vin) {
        return ApiResponse.ok(RsmsWebAssembler.idMap(vehicleAppService.latestState(vin)));
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}/trajectory")
    public ApiResponse<List<Map<String, Object>>> trajectory(
            @PathVariable("vin") String vin,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        return ApiResponse.ok(RsmsWebAssembler.idMapList(vehicleAppService.trajectory(vin,
                RequestParseSupport.parseInstant(startTime, "startTime"),
                RequestParseSupport.parseInstant(endTime, "endTime"))));
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}/energy")
    public ApiResponse<List<Map<String, Object>>> energy(
            @PathVariable("vin") String vin,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        return ApiResponse.ok(RsmsWebAssembler.idMapList(vehicleAppService.energy(vin,
                RequestParseSupport.parseInstant(startTime, "startTime"),
                RequestParseSupport.parseInstant(endTime, "endTime"))));
    }

    /** P0 车辆下行命令：按 GB/T 32960 附录B/7.6 生成真实下行帧并经 Kafka iov.rsms.downlink 下发。 */
    @RequiresPermissions("iov:rsms:vehicle:edit")
    @PostMapping("/{vin}/commands")
    public ApiResponse<Map<String, Object>> createDownlinkCommand(@PathVariable("vin") String vin,
                                                                  @RequestBody VehicleDownlinkCommand command) {
        if (command == null || command.getCmdType() == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "cmdType 不能为空");
        }
        ProtocolVersion version = command.getProtocolVersion() == null ? ProtocolVersion.V2025
                : ProtocolVersion.fromCode(command.getProtocolVersion())
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                        "协议版本不支持: " + command.getProtocolVersion()));
        String cmdType = command.getCmdType().trim().toUpperCase();
        int commandFlag;
        byte[] dataUnit;
        switch (cmdType) {
            case "QUERY" -> {
                commandFlag = 0x80;
                dataUnit = GbDownlinkEncoder.queryData(java.time.Instant.now(),
                        command.getParameterIds() == null ? new ArrayList<>() : command.getParameterIds());
            }
            case "SETTING" -> {
                commandFlag = 0x81;
                List<GbDownlinkEncoder.ParamSetting> settings = new ArrayList<>();
                if (command.getSettings() != null) {
                    for (VehicleDownlinkCommand.ParamSetting s : command.getSettings()) {
                        settings.add(new GbDownlinkEncoder.ParamSetting(s.getParameterId(),
                                HexUtils.fromHex(s.getValueHex() == null ? "" : s.getValueHex())));
                    }
                }
                dataUnit = GbDownlinkEncoder.settingData(java.time.Instant.now(), settings);
            }
            case "CONTROL" -> {
                commandFlag = 0x82;
                if (command.getControlCommandId() == null) {
                    throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "controlCommandId 不能为空");
                }
                dataUnit = GbDownlinkEncoder.controlData(java.time.Instant.now(), command.getControlCommandId(),
                        HexUtils.fromHex(command.getControlParametersHex() == null ? ""
                                : command.getControlParametersHex()));
            }
            case "ACTIVATION_ACK" -> {
                commandFlag = 0x0A;
                dataUnit = GbDownlinkEncoder.activationAckData(
                        command.getActivationStatus() == null ? 0x01 : command.getActivationStatus(),
                        command.getActivationInfo() == null ? 0x00 : command.getActivationInfo());
            }
            case "KEY_EXCHANGE" -> {
                commandFlag = 0x0B;
                if (command.getKeyType() == null || command.getKeyEnableTime() == null
                        || command.getKeyExpireTime() == null) {
                    throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                            "keyType/keyEnableTime/keyExpireTime 不能为空");
                }
                dataUnit = GbDownlinkEncoder.keyExchangeData(command.getKeyType(),
                        HexUtils.fromHex(command.getKeyHex() == null ? "" : command.getKeyHex()),
                        command.getKeyEnableTime(), command.getKeyExpireTime());
            }
            default -> throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "cmdType 非法: " + command.getCmdType());
        }
        var cmd = vehicleDownlinkService.createAndSendVehicleCommand(vin, cmdType, version, commandFlag, dataUnit,
                command.getTraceId(), OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.commandView(cmd));
    }
}
