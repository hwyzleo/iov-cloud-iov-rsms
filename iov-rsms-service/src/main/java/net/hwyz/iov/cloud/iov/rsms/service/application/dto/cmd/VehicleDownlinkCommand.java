package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import lombok.Data;

import java.time.Instant;
import java.util.List;

/** P0 车辆下行命令请求（真实 GB/T 下行帧编码：0x80/0x81/0x82/0x0A/0x0B）。 */
@Data
public class VehicleDownlinkCommand {
    private String cmdType;
    private String protocolVersion;
    private List<Integer> parameterIds;
    private List<ParamSetting> settings;
    private Integer controlCommandId;
    private String controlParametersHex;
    private Integer activationStatus;
    private Integer activationInfo;
    private Integer keyType;
    private String keyHex;
    private Instant keyEnableTime;
    private Instant keyExpireTime;
    private String traceId;

    @Data
    public static class ParamSetting {
        private Integer parameterId;
        private String valueHex;
    }
}
